package com.example.p2p

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.diagnostics.AppDiagnosticsLogger
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.auth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.database
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

sealed class UsernameClaimResult {
    data object Claimed : UsernameClaimResult()
    data object AlreadyTaken : UsernameClaimResult()
    data class AuthUnavailable(val message: String) : UsernameClaimResult()
    data class Error(val message: String) : UsernameClaimResult()
}

data class DirectoryPeerRecord(
    val deviceId: String,
    val username: String,
    val publicKeyBase64: String,
    val online: Boolean,
    val lastSeen: Long,
    val pairCode: String = "",
    val presenceState: PeerPresenceState = if (online) PeerPresenceState.ONLINE else PeerPresenceState.OFFLINE
)

data class RemoteUpdateSource(
    val url: String = "",
    val repoSlug: String = "",
    val updatedBy: String = "",
    val updatedAt: Long = 0L
)

data class RtdbPresenceStatus(
    val isConnected: Boolean = false,
    val isUsernameSynced: Boolean = false,
    val isPairCodeSynced: Boolean = false,
    val activeUsername: String = "",
    val activePairCode: String = "",
    val errorMessage: String? = null,
    val needsRulesPublish: Boolean = false,
    val lastSyncedAtMs: Long = 0L
)

/**
 * Zero-Login, End-to-End Encrypted Firebase Realtime Database Handshake Relay & Presence Directory.
 *
 * - Same Wi-Fi / hotspot WITHOUT internet continues to use direct LAN TCP + UDP (< 10ms).
 * - Whenever devices are on different networks (Wi-Fi ↔ 5G, NAT traversal, etc.), this relay
 *   uses silent background Anonymous Auth (`Firebase.auth.signInAnonymously()`) with ZERO login
 *   screens to:
 *   1. Reserve permanent unique `@usernames` with live `online` / `lastSeen` presence & public key.
 *   2. Publish active 5-digit `/pair_codes` so 5-digit pairing works across any network.
 *   3. Exchange ECDSA-signed & ECDH/AES-256-GCM encrypted handshake envelopes via `/inbox` & `/rooms`.
 * - INSTANT AUTO-DELETE: Every delivered handshake envelope is deleted from `/inbox` the
 *   millisecond it arrives (`snapshot.ref.removeValue()`).
 * - Live voice, video, screen share, and local chat history never touch Firebase.
 */
class InternetSignalingRelay(
    context: Context,
    private val scope: CoroutineScope,
    private val onEnvelopeReceived: suspend (rawEnvelopeJson: String) -> Unit
) {
    private val appContext: Context = context.applicationContext

    companion object {
        private const val TAG = "RtdbRelay"
        private const val NODE_INBOX = "inbox"
        private const val NODE_ROOMS = "rooms"
        private const val NODE_USERNAMES = "usernames"
        private const val NODE_ADMINS = "admins"
        private const val NODE_UPDATE_SOURCE = "update_source"
        private const val NODE_PAIR_CODES = "pair_codes"
        private const val COMPRESSED_PREFIX = "OCZ1:"
        private const val MAX_PAYLOAD_CHARS = 250_000
        private const val OP_TIMEOUT_SEC = 8L
        private const val CLAIM_TIMEOUT_MS = 10_000L
        private const val LOOKUP_TIMEOUT_MS = 8_000L
        private const val ROOM_SIGNAL_TTL_MS = 12_000L
        private const val HANDSHAKE_SIGNAL_TTL_MS = 15_000L
        private const val INBOX_STALE_DROP_MS = 60_000L
        private const val FALLBACK_RTDB_URL =
            "https://ourcall20-default-rtdb.asia-southeast1.firebasedatabase.app"
        private val USERNAME_KEY_REGEX = Regex("^[a-z0-9_]{3,24}$")
        private val PAIR_CODE_REGEX = Regex("^[0-9]{5}$")
        private val SHORT_CALL_CODE_REGEX = Regex("^[0-9]{6}$")
        private const val SHORT_CALL_CODE_TTL_MS = 30 * 60_000L

        const val ADMIN_USERNAME_KEY = "cozmo"

        fun normalizeUsername(raw: String): String =
            raw.trim().removePrefix("@").lowercase(Locale.ROOT)

        fun isAdminUsername(raw: String): Boolean =
            normalizeUsername(raw) == ADMIN_USERNAME_KEY

        fun isValidUsernameKey(raw: String): Boolean =
            USERNAME_KEY_REGEX.matches(normalizeUsername(raw))

        fun isValidPairCode(raw: String): Boolean =
            PAIR_CODE_REGEX.matches(raw.trim())

        fun isValidShortCallCode(raw: String): Boolean =
            SHORT_CALL_CODE_REGEX.matches(raw.trim())

        fun topicForDevice(deviceId: String): String {
            return "oc_v1_" + sha256Hex("ourcall:inbox:v1:$deviceId").take(32)
        }

        fun topicForRoom(roomCode: String): String {
            return "oc_r1_" + sha256Hex("ourcall:room:v1:${roomCode.trim()}").take(28)
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format("%02x", b))
            }
            return sb.toString()
        }

        fun encodeWirePayload(rawJson: String): String {
            if (rawJson.length <= 3200) return rawJson
            return try {
                val baos = ByteArrayOutputStream()
                GZIPOutputStream(baos).use { it.write(rawJson.toByteArray(Charsets.UTF_8)) }
                COMPRESSED_PREFIX + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            } catch (_: Exception) {
                rawJson
            }
        }

        fun decodeWirePayload(wire: String): String {
            if (!wire.startsWith(COMPRESSED_PREFIX)) return wire
            return try {
                val compressed = Base64.decode(wire.removePrefix(COMPRESSED_PREFIX), Base64.NO_WRAP)
                GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).use {
                    it.readText()
                }
            } catch (_: Exception) {
                wire
            }
        }
    }

    private val authMutex = Mutex()
    private val presenceMutex = Mutex()

    private val _isAdmin = MutableStateFlow(false)
    val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

    private val _remoteUpdateSource = MutableStateFlow<RemoteUpdateSource?>(null)
    val remoteUpdateSource: StateFlow<RemoteUpdateSource?> = _remoteUpdateSource.asStateFlow()

    private val _rtdbStatus = MutableStateFlow(RtdbPresenceStatus())
    val rtdbStatus: StateFlow<RtdbPresenceStatus> = _rtdbStatus.asStateFlow()

    @Volatile
    var onPairCodeCollisionRotated: ((newCode: String) -> Unit)? = null

    @Volatile
    private var lastInboxErrorLogAtMs: Long = 0L

    @Volatile
    private var lastPresenceErrorLogAtMs: Long = 0L

    private var inboxAttachJob: Job? = null
    private var roomAttachJob: Job? = null
    private var identitySyncJob: Job? = null
    private var pairCodePublishJob: Job? = null
    private var presenceHeartbeatJob: Job? = null
    private var friendsPresenceAttachJob: Job? = null

    @Volatile
    private var lastObservedFriends: List<Pair<String, String>> = emptyList()
    @Volatile
    private var lastFriendPresenceCallback: (suspend (DirectoryPeerRecord) -> Unit)? = null

    @Volatile
    private var activeDeviceId: String? = null
    @Volatile
    private var activeRoomCode: String? = null
    @Volatile
    private var activeIdentityKey: String? = null
    @Volatile
    private var activeDisplayName: String = ""
    @Volatile
    private var activePublicKeyBase64: String = ""
    @Volatile
    private var activePairCode: String = ""
    @Volatile
    private var activeFcmToken: String = ""
    @Volatile
    private var lastPublishedPairCode: String? = null
    @Volatile
    private var isVerifiedUsernameOwner: Boolean = false
    @Volatile
    private var isListedInAdmins: Boolean = false
    @Volatile
    private var isExplicitlyRevokedInAdmins: Boolean = false
    @Volatile
    private var hasRemoteOwnershipConflict: Boolean = false
    @Volatile
    private var isRtdbConnected: Boolean = false
    @Volatile
    private var isForegroundPresence: Boolean = false
    @Volatile
    private var lastDisconnectedAtMs: Long = 0L
    @Volatile
    private var lastEnsureOnlineCycleAtMs: Long = 0L
    @Volatile
    private var presenceSyncInFlight: Boolean = false
    @Volatile
    private var pendingPresenceResync: Boolean = false

    private fun currentPresenceWireValue(): String =
        if (isForegroundPresence) "online" else "away"

    @Volatile
    private var inboxRef: DatabaseReference? = null
    @Volatile
    private var inboxListener: ChildEventListener? = null

    @Volatile
    private var roomRef: DatabaseReference? = null
    @Volatile
    private var roomListener: ChildEventListener? = null

    @Volatile
    private var adminRef: DatabaseReference? = null
    @Volatile
    private var adminListener: ValueEventListener? = null

    @Volatile
    private var usernameOwnerRef: DatabaseReference? = null
    @Volatile
    private var usernameOwnerListener: ValueEventListener? = null

    @Volatile
    private var updateSourceRef: DatabaseReference? = null
    @Volatile
    private var updateSourceListener: ValueEventListener? = null

    @Volatile
    private var connectedRef: DatabaseReference? = null
    @Volatile
    private var connectedListener: ValueEventListener? = null

    private val friendPresenceListeners =
        ConcurrentHashMap<String, Pair<DatabaseReference, ValueEventListener>>()

    private val processedKeys = ConcurrentHashMap<String, Long>()

    private fun resolveDatabaseUrl(): String {
        return try {
            val resId = appContext.resources.getIdentifier(
                "firebase_database_url",
                "string",
                appContext.packageName
            )
            if (resId != 0) {
                appContext.getString(resId).trim().ifBlank { FALLBACK_RTDB_URL }
            } else {
                FALLBACK_RTDB_URL
            }
        } catch (_: Throwable) {
            FALLBACK_RTDB_URL
        }
    }

    @Volatile
    private var lastAuthError: String? = null

    private fun ensureFirebaseInitialized(): Boolean {
        return try {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                val init = FirebaseApp.initializeApp(appContext)
                if (init == null) {
                    lastAuthError = "Firebase configuration missing (google-services.json not loaded)"
                    return false
                }
            }
            true
        } catch (t: Throwable) {
            lastAuthError = "${t.javaClass.simpleName}: ${t.message ?: "Firebase init failed"}"
            Log.w(TAG, "FirebaseApp init failed: $lastAuthError")
            false
        }
    }

    private fun getAuthOrNull(): FirebaseAuth? {
        if (!ensureFirebaseInitialized()) return null
        return try {
            Firebase.auth
        } catch (t: Throwable) {
            lastAuthError = "${t.javaClass.simpleName}: ${t.message ?: "FirebaseAuth unavailable"}"
            Log.w(TAG, "FirebaseAuth unavailable: ${t.message}")
            null
        }
    }

    private fun getDatabaseOrNull(): FirebaseDatabase? {
        if (!ensureFirebaseInitialized()) return null
        val url = resolveDatabaseUrl()
        val db = try {
            Firebase.database(url)
        } catch (t: Throwable) {
            try {
                Firebase.database
            } catch (t2: Throwable) {
                Log.w(TAG, "FirebaseDatabase unavailable ($url): ${t.message} / ${t2.message}")
                null
            }
        }
        if (db != null) {
            runCatching { db.goOnline() }
        }
        return db
    }

    private suspend fun readSnapshotOnce(ref: DatabaseReference, timeoutMs: Long): DataSnapshot {
        return withTimeout(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val listener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        if (cont.isActive) cont.resume(snapshot)
                    }

                    override fun onCancelled(error: DatabaseError) {
                        if (cont.isActive) cont.resumeWithException(error.toException())
                    }
                }
                ref.addListenerForSingleValueEvent(listener)
                cont.invokeOnCancellation {
                    runCatching { ref.removeEventListener(listener) }
                }
            }
        }
    }

    private suspend fun ensureCozmoAdminNode(db: FirebaseDatabase) {
        try {
            withTimeout(5_000L) {
                db.reference.child(NODE_ADMINS).child(ADMIN_USERNAME_KEY).setValue(true).await()
            }
            isListedInAdmins = true
            isExplicitlyRevokedInAdmins = false
            recomputeAdminState()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Auto-creating /admins/$ADMIN_USERNAME_KEY skipped or pending: ${t.message}")
        }
    }

    fun prewarmAuth() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val uid = ensureAnonymousUid()
                val db = getDatabaseOrNull()
                if (uid != null && db != null) {
                    attachUpdateSourceListener(db)
                }
            }
        }
    }

    private fun parseUpdateSourceSnapshot(snapshot: DataSnapshot): RemoteUpdateSource? {
        if (!snapshot.exists()) return null
        val rawDirect = snapshot.value as? String
        if (!rawDirect.isNullOrBlank()) {
            val cleaned = normalizeUpdateSourcePair(rawDirect) ?: return null
            return RemoteUpdateSource(
                url = cleaned.first,
                repoSlug = cleaned.second
            )
        }
        val rawUrl = snapshot.child("url").getValue(String::class.java).orEmpty().trim()
        val rawSlug = snapshot.child("repoSlug").getValue(String::class.java).orEmpty().trim()
        val cleaned = normalizeUpdateSourcePair(rawUrl.ifBlank { rawSlug }) ?: return null
        return RemoteUpdateSource(
            url = cleaned.first,
            repoSlug = cleaned.second,
            updatedBy = snapshot.child("updatedBy").getValue(String::class.java).orEmpty().trim(),
            updatedAt = snapshot.child("updatedAt").getValue(Long::class.java) ?: 0L
        )
    }

    private fun normalizeUpdateSourcePair(rawInput: String): Pair<String, String>? {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return null
        val slug = com.example.update.GitHubUpdateManager.normalizeRepoSlug(trimmed)
        if (com.example.update.GitHubUpdateManager.isValidRepoSlug(slug)) {
            return "https://github.com/$slug" to slug
        }
        return null
    }

    private fun attachUpdateSourceListener(db: FirebaseDatabase) {
        if (updateSourceListener != null) return
        runCatching {
            val ref = db.reference.child(NODE_UPDATE_SOURCE)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val parsed = parseUpdateSourceSnapshot(snapshot)
                    if (parsed != null) {
                        _remoteUpdateSource.value = parsed
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "update_source listener cancelled: ${error.message}")
                }
            }
            updateSourceRef = ref
            updateSourceListener = listener
            ref.addValueEventListener(listener)
        }
    }

    suspend fun fetchRemoteUpdateSourceOnce(): RemoteUpdateSource? {
        val uid = ensureAnonymousUid() ?: return _remoteUpdateSource.value
        val db = getDatabaseOrNull() ?: return _remoteUpdateSource.value
        if (uid.isNotBlank()) {
            attachUpdateSourceListener(db)
        }
        return try {
            val snap = readSnapshotOnce(db.reference.child(NODE_UPDATE_SOURCE), LOOKUP_TIMEOUT_MS)
            val parsed = parseUpdateSourceSnapshot(snap)
            if (parsed != null) {
                _remoteUpdateSource.value = parsed
            }
            parsed ?: _remoteUpdateSource.value
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "fetchRemoteUpdateSourceOnce failed: ${t.message}")
            _remoteUpdateSource.value
        }
    }

    suspend fun seedUpdateSourceIfMissing(rawUrlOrSlug: String) {
        if (!_isAdmin.value) return
        val adminKey = activeIdentityKey?.takeIf { isValidUsernameKey(it) } ?: return
        val normalized = normalizeUpdateSourcePair(rawUrlOrSlug) ?: return
        val uid = ensureAnonymousUid() ?: return
        val db = getDatabaseOrNull() ?: return
        if (uid.isBlank()) return
        try {
            val existing = readSnapshotOnce(db.reference.child(NODE_UPDATE_SOURCE), LOOKUP_TIMEOUT_MS)
            if (existing.exists() && parseUpdateSourceSnapshot(existing) != null) {
                parseUpdateSourceSnapshot(existing)?.let { _remoteUpdateSource.value = it }
                return
            }
            val now = System.currentTimeMillis()
            val payload = mapOf(
                "url" to normalized.first,
                "repoSlug" to normalized.second,
                "updatedBy" to adminKey,
                "updatedAt" to now
            )
            withTimeout(LOOKUP_TIMEOUT_MS) {
                db.reference.child(NODE_UPDATE_SOURCE).setValue(payload).await()
            }
            _remoteUpdateSource.value = RemoteUpdateSource(
                url = normalized.first,
                repoSlug = normalized.second,
                updatedBy = adminKey,
                updatedAt = now
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "seedUpdateSourceIfMissing skipped: ${t.message}")
        }
    }

    suspend fun updateGlobalUpdateSource(rawUrlOrSlug: String): Result<RemoteUpdateSource> {
        if (!_isAdmin.value) {
            return Result.failure(IllegalStateException("Only admins can update the global update source"))
        }
        val adminKey = activeIdentityKey?.takeIf { isValidUsernameKey(it) }
            ?: return Result.failure(IllegalStateException("Admin identity not ready yet — please retry"))
        val normalized = normalizeUpdateSourcePair(rawUrlOrSlug)
            ?: return Result.failure(IllegalArgumentException("Enter a valid GitHub link (e.g. https://github.com/owner/repo)"))
        val uid = ensureAnonymousUid()
            ?: return Result.failure(IllegalStateException("Firebase connection unavailable — check internet"))
        val db = getDatabaseOrNull()
            ?: return Result.failure(IllegalStateException("Firebase Realtime Database unavailable"))
        if (uid.isBlank()) {
            return Result.failure(IllegalStateException("Firebase session unavailable"))
        }
        return try {
            val now = System.currentTimeMillis()
            val payload = mapOf(
                "url" to normalized.first,
                "repoSlug" to normalized.second,
                "updatedBy" to adminKey,
                "updatedAt" to now
            )
            withTimeout(CLAIM_TIMEOUT_MS) {
                db.reference.child(NODE_UPDATE_SOURCE).setValue(payload).await()
            }
            val record = RemoteUpdateSource(
                url = normalized.first,
                repoSlug = normalized.second,
                updatedBy = adminKey,
                updatedAt = now
            )
            _remoteUpdateSource.value = record
            Result.success(record)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "updateGlobalUpdateSource failed: ${t.message}")
            Result.failure(IllegalStateException(t.message ?: "Failed to save update source to Firebase"))
        }
    }

    private suspend fun ensureAnonymousUid(forceTokenRefresh: Boolean = false): String? {
        val firebaseAuth = getAuthOrNull() ?: return null
        if (!forceTokenRefresh) {
            try {
                firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let {
                    lastAuthError = null
                    return it
                }
            } catch (t: Throwable) {
                lastAuthError = "${t.javaClass.simpleName}: ${t.message ?: "Cannot read session"}"
                Log.w(TAG, "Failed reading currentUser: ${t.message}")
                return null
            }
        }
        return authMutex.withLock {
            val existingUser = runCatching { firebaseAuth.currentUser }.getOrNull()
            if (existingUser != null && !existingUser.uid.isNullOrBlank()) {
                if (!forceTokenRefresh) {
                    lastAuthError = null
                    return@withLock existingUser.uid
                }
                val refreshed = try {
                    withTimeout(6_000L) {
                        existingUser.getIdToken(true).await()
                    }
                    true
                } catch (t: Throwable) {
                    if (t is CancellationException && t !is TimeoutCancellationException) throw t
                    Log.w(TAG, "Token refresh failed (${t.message}); re-signing in anonymously")
                    false
                }
                if (refreshed) {
                    lastAuthError = null
                    return@withLock existingUser.uid
                }
                runCatching { firebaseAuth.signOut() }
            }
            var resultUid: String? = null
            var lastErrorText: String? = null
            for (attempt in 1..3) {
                try {
                    val uid = withTimeout(10_000L) {
                        firebaseAuth.signInAnonymously().await().user?.uid?.takeIf { it.isNotBlank() }
                    }
                    if (!uid.isNullOrBlank()) {
                        resultUid = uid
                        lastAuthError = null
                        break
                    }
                    lastErrorText = "Anonymous auth returned empty session"
                } catch (e: CancellationException) {
                    if (e !is TimeoutCancellationException) throw e
                    lastErrorText = "Timeout signing in anonymously"
                    Log.w(TAG, "Anonymous auth attempt $attempt timed out")
                } catch (fae: FirebaseAuthException) {
                    lastErrorText = "${fae.errorCode}: ${fae.message ?: "Auth rejected"}"
                    Log.w(TAG, "Anonymous auth attempt $attempt failed ($lastErrorText)")
                    // Don't burn retries on non-transient configuration errors
                    if (fae.errorCode in setOf("ERROR_OPERATION_NOT_ALLOWED", "ERROR_INVALID_API_KEY", "ERROR_APP_NOT_AUTHORIZED")) {
                        break
                    }
                } catch (t: Throwable) {
                    lastErrorText = "${t.javaClass.simpleName}: ${t.message ?: "Network timeout"}"
                    Log.w(TAG, "Anonymous auth attempt $attempt failed: $lastErrorText")
                }
                if (attempt < 3) {
                    delay(800L * attempt)
                }
            }
            if (resultUid == null && !lastErrorText.isNullOrBlank()) {
                lastAuthError = lastErrorText
                AppDiagnosticsLogger.logError("FirebaseAuth", "Anonymous sign-in failed", details = lastErrorText)
            }
            resultUid
        }
    }

    private suspend fun cycleDatabaseConnection(db: FirebaseDatabase) {
        val now = System.currentTimeMillis()
        if (now - lastEnsureOnlineCycleAtMs < 3_500L) return
        lastEnsureOnlineCycleAtMs = now
        Log.d(TAG, "Cycling RTDB WebSocket connection to recover from stale/frozen socket")
        runCatching { db.goOffline() }
        delay(180L)
        runCatching { db.goOnline() }
    }

    private fun ensureAnonymousUidBlocking(): String? {
        val firebaseAuth = getAuthOrNull() ?: return null
        return try {
            firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { return it }
            Tasks.await(firebaseAuth.signInAnonymously(), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
                .user?.uid?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            lastAuthError = "${t.javaClass.simpleName}: ${t.message ?: "Offline"}"
            Log.d(TAG, "Anonymous auth skipped (offline or unavailable): ${t.message}")
            null
        }
    }

    fun startInbox(myDeviceId: String) {
        if (myDeviceId.isBlank()) return
        if (activeDeviceId == myDeviceId && (inboxListener != null || inboxAttachJob?.isActive == true)) {
            return
        }
        stopInbox(clearDeviceId = false)
        activeDeviceId = myDeviceId
        val topic = topicForDevice(myDeviceId)

        inboxAttachJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (isActive && activeDeviceId == myDeviceId) {
                val attached = try {
                    val uid = ensureAnonymousUid()
                    if (uid != null) {
                        attachInboxListener(myDeviceId, topic)
                    } else {
                        false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w(TAG, "Inbox start attempt failed: ${t.message}")
                    false
                }
                if (attached) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(15_000L)
            }
        }
    }

    private fun attachInboxListener(myDeviceId: String, topic: String): Boolean {
        detachInboxListener()
        val db = getDatabaseOrNull() ?: return false
        return try {
            val ref = db.reference.child(NODE_INBOX).child(topic)
            val listener = object : ChildEventListener {
                override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                    try {
                        val key = snapshot.key ?: return
                        pruneProcessedKeys()
                        val dedupKey = "inbox:$topic:$key"
                        if (processedKeys.putIfAbsent(dedupKey, System.currentTimeMillis()) != null) {
                            return
                        }
                        val rawPayload = snapshot.child("payload").getValue(String::class.java).orEmpty()
                        val ts = snapshot.child("ts").getValue(Long::class.java) ?: 0L
                        val isPersistent = snapshot.child("persistent").getValue(Boolean::class.java) == true
                        // INSTANT AUTO-DELETE: remove the envelope immediately from Firebase upon arrival
                        snapshot.ref.removeValue().addOnFailureListener { err ->
                            Log.w(TAG, "Failed to auto-delete inbox envelope $key: ${err.message}")
                        }
                        val now = System.currentTimeMillis()
                        val isTooOld = !isPersistent && ts > 0L && (now - ts) > INBOX_STALE_DROP_MS
                        if (rawPayload.isNotBlank() && !isTooOld) {
                            val decoded = decodeWirePayload(rawPayload)
                            scope.launch(Dispatchers.IO) {
                                runCatching { onEnvelopeReceived(decoded) }
                            }
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "Error handling inbox child: ${t.message}")
                    }
                }

                override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = Unit
                override fun onChildRemoved(snapshot: DataSnapshot) = Unit
                override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "Inbox listener cancelled for $topic: ${error.message}")
                    // Self-heal: detach and automatically re-attach after short backoff
                    if (inboxListener === this) {
                        inboxRef = null
                        inboxListener = null
                    }
                    if (activeDeviceId == myDeviceId) {
                        scope.launch(Dispatchers.IO) {
                            delay(3_000L)
                            if (activeDeviceId == myDeviceId && inboxListener == null) {
                                startInbox(myDeviceId)
                            }
                        }
                    }
                }
            }
            inboxRef = ref
            inboxListener = listener
            ref.addChildEventListener(listener)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed attaching RTDB inbox listener: ${t.message}")
            inboxRef = null
            inboxListener = null
            false
        }
    }

    /**
     * One-shot inbox pull used by background JobService after boot/network restore to deliver
     * any queued offline messages immediately and auto-delete them from Firebase.
     */
    suspend fun fetchPendingInboxOnce(myDeviceId: String): Int {
        if (myDeviceId.isBlank()) return 0
        return withContext(Dispatchers.IO) {
            val uid = ensureAnonymousUid() ?: return@withContext 0
            if (uid.isBlank()) return@withContext 0
            val db = getDatabaseOrNull() ?: return@withContext 0
            val topic = topicForDevice(myDeviceId)
            try {
                val snap = Tasks.await(
                    db.reference.child(NODE_INBOX).child(topic).get(),
                    OP_TIMEOUT_SEC,
                    TimeUnit.SECONDS
                )
                var deliveredCount = 0
                val now = System.currentTimeMillis()
                snap.children.forEach { child ->
                    val key = child.key ?: return@forEach
                    pruneProcessedKeys()
                    val dedupKey = "inbox:$topic:$key"
                    if (processedKeys.putIfAbsent(dedupKey, now) != null) return@forEach
                    val rawPayload = child.child("payload").getValue(String::class.java).orEmpty()
                    val ts = child.child("ts").getValue(Long::class.java) ?: 0L
                    val isPersistent = child.child("persistent").getValue(Boolean::class.java) == true
                    runCatching { child.ref.removeValue() }
                    val isTooOld = !isPersistent && ts > 0L && (now - ts) > INBOX_STALE_DROP_MS
                    if (rawPayload.isNotBlank() && !isTooOld) {
                        val decoded = decodeWirePayload(rawPayload)
                        runCatching { onEnvelopeReceived(decoded) }
                        deliveredCount++
                    }
                }
                deliveredCount
            } catch (t: Throwable) {
                Log.w(TAG, "Background inbox fetch failed: ${t.message}")
                0
            }
        }
    }

    fun subscribeRoom(roomCode: String) {
        val clean = roomCode.trim()
        if (clean.isBlank()) return
        if (activeRoomCode == clean && (roomListener != null || roomAttachJob?.isActive == true)) {
            return
        }
        unsubscribeRoom()
        activeRoomCode = clean
        val roomTopic = topicForRoom(clean)

        roomAttachJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (isActive && activeRoomCode == clean) {
                val attached = try {
                    val uid = ensureAnonymousUid()
                    if (uid != null) {
                        attachRoomListener(roomTopic, uid)
                    } else {
                        false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w(TAG, "Room attach attempt failed: ${t.message}")
                    false
                }
                if (attached) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
            }
        }
    }

    private fun attachRoomListener(roomTopic: String, myUid: String): Boolean {
        detachRoomListener()
        val db = getDatabaseOrNull() ?: return false
        return try {
            val ref = db.reference.child(NODE_ROOMS).child(roomTopic)
            val listener = object : ChildEventListener {
                override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                    try {
                        val key = snapshot.key ?: return
                        pruneProcessedKeys()
                        val dedupKey = "room:$roomTopic:$key"
                        if (processedKeys.putIfAbsent(dedupKey, System.currentTimeMillis()) != null) {
                            return
                        }
                        val senderUid = snapshot.child("senderUid").getValue(String::class.java).orEmpty()
                        val rawPayload = snapshot.child("payload").getValue(String::class.java).orEmpty()
                        val ts = snapshot.child("ts").getValue(Long::class.java) ?: 0L
                        val now = System.currentTimeMillis()

                        // Auto-delete stale room signals immediately; delete fresh ones after short broadcast window
                        if (ts > 0L && now - ts > ROOM_SIGNAL_TTL_MS) {
                            snapshot.ref.removeValue()
                        } else {
                            scope.launch(Dispatchers.IO) {
                                delay(ROOM_SIGNAL_TTL_MS)
                                runCatching { snapshot.ref.removeValue() }
                            }
                        }

                        if (senderUid != myUid && rawPayload.isNotBlank()) {
                            val decoded = decodeWirePayload(rawPayload)
                            scope.launch(Dispatchers.IO) {
                                runCatching { onEnvelopeReceived(decoded) }
                            }
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "Error handling room child: ${t.message}")
                    }
                }

                override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = Unit
                override fun onChildRemoved(snapshot: DataSnapshot) = Unit
                override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "Room listener cancelled for $roomTopic: ${error.message}")
                }
            }
            roomRef = ref
            roomListener = listener
            ref.addChildEventListener(listener)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed attaching RTDB room listener: ${t.message}")
            roomRef = null
            roomListener = null
            false
        }
    }

    fun unsubscribeRoom() {
        activeRoomCode = null
        roomAttachJob?.cancel()
        roomAttachJob = null
        detachRoomListener()
    }

    fun stopAll() {
        stopInbox(clearDeviceId = true)
        unsubscribeRoom()
        stopIdentityObservation()
        friendsPresenceAttachJob?.cancel()
        friendsPresenceAttachJob = null
        detachAllFriendPresenceListeners()
        detachUpdateSourceListener()
        pairCodePublishJob?.cancel()
        pairCodePublishJob = null
    }

    suspend fun markCurrentUserOfflineNow(username: String, deviceId: String) {
        val key = normalizeUsername(username)
        val db = getDatabaseOrNull() ?: return
        runCatching {
            val code = activePairCode
            if (code.isNotBlank()) {
                withTimeout(4_000L) {
                    db.reference.child(NODE_PAIR_CODES).child(code).removeValue().await()
                }
            }
        }
        if (USERNAME_KEY_REGEX.matches(key)) {
            runCatching {
                val uRef = db.reference.child(NODE_USERNAMES).child(key)
                withTimeout(4_000L) {
                    uRef.updateChildren(
                        mapOf(
                            "online" to false,
                            "presenceState" to "offline",
                            "lastSeen" to ServerValue.TIMESTAMP
                        )
                    ).await()
                }
            }
        }
        if (deviceId.isNotBlank()) {
            activePairCode = ""
        }
    }

    suspend fun deleteAccountFromRtdbNow(username: String, deviceId: String) {
        val key = normalizeUsername(username)
        val uid = ensureAnonymousUid().orEmpty()
        val db = getDatabaseOrNull() ?: return
        val code = activePairCode
        if (code.isNotBlank()) {
            runCatching {
                withTimeout(5_000L) {
                    db.reference.child(NODE_PAIR_CODES).child(code).removeValue().await()
                }
            }
        }
        if (USERNAME_KEY_REGEX.matches(key)) {
            runCatching {
                val uRef = db.reference.child(NODE_USERNAMES).child(key)
                val snap = readSnapshotOnce(uRef, 5_000L)
                if (snap.exists()) {
                    val ownerUid = snap.child("ownerUid").getValue(String::class.java).orEmpty()
                    val recDeviceId = snap.child("deviceId").getValue(String::class.java).orEmpty()
                    val ownsNode = (uid.isNotBlank() && ownerUid == uid) ||
                        (deviceId.isNotBlank() && recDeviceId == deviceId)
                    if (ownsNode) {
                        withTimeout(5_000L) { uRef.removeValue().await() }
                    }
                }
            }
        }
        if (deviceId.isNotBlank()) {
            runCatching {
                withTimeout(5_000L) {
                    db.reference.child(NODE_INBOX).child(deviceId).removeValue().await()
                }
            }
        }
        activePairCode = ""
        activeDeviceId = ""
        activeDisplayName = ""
        isVerifiedUsernameOwner = false
        hasRemoteOwnershipConflict = false
        _rtdbStatus.value = RtdbPresenceStatus()
    }

    private fun detachUpdateSourceListener() {
        val ref = updateSourceRef
        val lis = updateSourceListener
        if (ref != null && lis != null) {
            runCatching { ref.removeEventListener(lis) }
        }
        updateSourceRef = null
        updateSourceListener = null
    }

    /**
     * Atomically reserves [rawUsername] permanently in Firebase Realtime Database (`/usernames/{normalized}`)
     * so only one device/account can hold a given username at a time.
     * Also stores `online: true` and `lastSeen` timestamp.
     */
    suspend fun claimUsername(
        rawUsername: String,
        deviceId: String,
        publicKeyBase64: String = "",
        pairCode: String = ""
    ): UsernameClaimResult {
        val display = rawUsername.trim().removePrefix("@")
        val key = normalizeUsername(display)
        if (!USERNAME_KEY_REGEX.matches(key)) {
            return UsernameClaimResult.Error("Use 3-24 letters, numbers, or underscores.")
        }

        val uid = ensureAnonymousUid()
        if (uid == null) {
            val detail = lastAuthError?.take(140)
            val msg = if (!detail.isNullOrBlank()) {
                "Could not verify username online ($detail). Check internet/MIUI data permissions or retry."
            } else {
                "Connect to the internet to verify and reserve your username."
            }
            _rtdbStatus.value = _rtdbStatus.value.copy(
                isConnected = false,
                isUsernameSynced = false,
                isPairCodeSynced = false,
                activeUsername = display,
                errorMessage = msg
            )
            return UsernameClaimResult.AuthUnavailable(msg)
        }
        val db = getDatabaseOrNull()
            ?: return UsernameClaimResult.AuthUnavailable("Unable to reach Firebase Realtime Database right now.")

        var effectiveCode = pairCode.trim().takeIf { PAIR_CODE_REGEX.matches(it) } ?: ""
        return presenceMutex.withLock {
            val userRef = db.reference.child(NODE_USERNAMES).child(key)
            var matchedSameDeviceOnServer = false
            try {
                val existing = readSnapshotOnce(userRef, CLAIM_TIMEOUT_MS)
                val existingClaimedAt: Any = if (existing.exists()) {
                    val existingOwnerUid = existing.child("ownerUid").getValue(String::class.java).orEmpty()
                    val existingDeviceId = existing.child("deviceId").getValue(String::class.java).orEmpty()
                    val isSameOwner = existingOwnerUid.isBlank() || existingOwnerUid == uid
                    val isSameDevice = existingDeviceId.isNotBlank() && existingDeviceId == deviceId
                    matchedSameDeviceOnServer = isSameDevice
                    if (!isSameOwner && !isSameDevice) {
                        return@withLock UsernameClaimResult.AlreadyTaken
                    }
                    existing.child("claimedAt").getValue(Long::class.java) ?: ServerValue.TIMESTAMP
                } else {
                    ServerValue.TIMESTAMP
                }

                val claimPayload = buildUsernamePayload(
                    uid = uid,
                    deviceId = deviceId,
                    displayName = display,
                    publicKeyBase64 = publicKeyBase64,
                    pairCode = effectiveCode,
                    claimedAt = existingClaimedAt
                )
                withTimeout(CLAIM_TIMEOUT_MS) { userRef.setValue(claimPayload).await() }
                runCatching {
                    withTimeout(OP_TIMEOUT_SEC * 1000L) {
                        userRef.onDisconnect().updateChildren(
                            mapOf(
                                "online" to false,
                                "presenceState" to "offline",
                                "lastSeen" to ServerValue.TIMESTAMP
                            )
                        ).await()
                    }
                }

                isVerifiedUsernameOwner = true
                hasRemoteOwnershipConflict = false
                activeDeviceId = deviceId
                activeDisplayName = display
                if (publicKeyBase64.isNotBlank()) activePublicKeyBase64 = publicKeyBase64
                if (effectiveCode.isNotBlank()) activePairCode = effectiveCode

                if (key == ADMIN_USERNAME_KEY) {
                    ensureCozmoAdminNode(db)
                }

                // Publish /pair_codes/$code immediately inside the same lock whenever publicKey is known
                var pairCodeSynced = false
                if (publicKeyBase64.isNotBlank() && PAIR_CODE_REGEX.matches(effectiveCode)) {
                    val published = publishPairCodeLocked(
                        db = db,
                        uid = uid,
                        deviceId = deviceId,
                        display = display,
                        pubKey = publicKeyBase64,
                        initialCode = effectiveCode
                    )
                    pairCodeSynced = published.first
                    if (published.second != effectiveCode) {
                        effectiveCode = published.second
                        activePairCode = effectiveCode
                        runCatching {
                            withTimeout(OP_TIMEOUT_SEC * 1000L) {
                                userRef.updateChildren(
                                    mapOf(
                                        "ownerUid" to uid,
                                        "deviceId" to deviceId.take(128),
                                        "displayName" to display.take(24),
                                        "pairCode" to effectiveCode,
                                        "online" to true,
                                        "presenceState" to currentPresenceWireValue(),
                                        "lastSeen" to ServerValue.TIMESTAMP
                                    )
                                ).await()
                            }
                        }
                    }
                }

                _rtdbStatus.value = RtdbPresenceStatus(
                    isConnected = true,
                    isUsernameSynced = true,
                    isPairCodeSynced = pairCodeSynced,
                    activeUsername = display,
                    activePairCode = effectiveCode,
                    errorMessage = null,
                    needsRulesPublish = false,
                    lastSyncedAtMs = System.currentTimeMillis()
                )

                startIdentityObservation(
                    rawUsername = display,
                    deviceId = deviceId,
                    publicKeyBase64 = publicKeyBase64,
                    pairCode = effectiveCode,
                    alreadyClaimed = true
                )
                UsernameClaimResult.Claimed
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = t.message.orEmpty()
                Log.w(TAG, "Username claim failed for $key: $msg")
                if (msg.contains("Permission denied", ignoreCase = true)) {
                    val snap = runCatching { readSnapshotOnce(userRef, 4_000L) }.getOrNull()
                    val existingOwner = snap?.child("ownerUid")?.getValue(String::class.java).orEmpty()
                    val existingDevice = snap?.child("deviceId")?.getValue(String::class.java).orEmpty()
                    val errResult = if (matchedSameDeviceOnServer || (existingDevice.isNotBlank() && existingDevice == deviceId)) {
                        UsernameClaimResult.Error(
                            "This device already owns @$display. Publish the updated database.rules.json in Firebase Realtime Database Rules so same-device login can reclaim it."
                        )
                    } else if (existingOwner.isNotBlank() && existingOwner != uid) {
                        UsernameClaimResult.AlreadyTaken
                    } else {
                        UsernameClaimResult.Error("Database permission denied. Publish the updated Realtime Database rules in Firebase Console.")
                    }
                    _rtdbStatus.value = _rtdbStatus.value.copy(
                        isUsernameSynced = false,
                        isPairCodeSynced = false,
                        activeUsername = display,
                        needsRulesPublish = errResult !is UsernameClaimResult.AlreadyTaken,
                        errorMessage = (errResult as? UsernameClaimResult.Error)?.message
                            ?: "@$display is owned by another device"
                    )
                    errResult
                } else {
                    val detail = msg.take(120).ifBlank { t.javaClass.simpleName }
                    val authMsg = "Could not reach Firebase Realtime Database ($detail). Check internet/MIUI data permissions or retry."
                    _rtdbStatus.value = _rtdbStatus.value.copy(
                        isConnected = false,
                        isUsernameSynced = false,
                        isPairCodeSynced = false,
                        activeUsername = display,
                        errorMessage = authMsg
                    )
                    UsernameClaimResult.AuthUnavailable(authMsg)
                }
            }
        }
    }

    private fun buildUsernamePayload(
        uid: String,
        deviceId: String,
        displayName: String,
        publicKeyBase64: String,
        pairCode: String,
        claimedAt: Any
    ): Map<String, Any> {
        val map = linkedMapOf<String, Any>(
            "ownerUid" to uid,
            "deviceId" to deviceId.take(128),
            "displayName" to displayName.take(24),
            "claimedAt" to claimedAt,
            "online" to true,
            "presenceState" to currentPresenceWireValue(),
            "lastSeen" to ServerValue.TIMESTAMP
        )
        if (publicKeyBase64.isNotBlank()) {
            map["publicKeyBase64"] = publicKeyBase64.take(512)
        }
        if (PAIR_CODE_REGEX.matches(pairCode.trim())) {
            map["pairCode"] = pairCode.trim()
        }
        if (activeFcmToken.isNotBlank()) {
            map["fcmToken"] = activeFcmToken.take(512)
        }
        return map
    }

    fun updateFcmToken(token: String) {
        val clean = token.trim().take(512)
        if (clean.isBlank()) return
        val changed = clean != activeFcmToken
        activeFcmToken = clean
        val key = activeIdentityKey
        if (changed && !key.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                val db = getDatabaseOrNull() ?: return@launch
                if (ensureAnonymousUid() == null) return@launch
                if (isVerifiedUsernameOwner && !hasRemoteOwnershipConflict) {
                    runCatching {
                        db.reference.child(NODE_USERNAMES).child(key).child("fcmToken").setValue(clean)
                    }
                } else {
                    requestPresenceSync(forceRepublishPairCode = false)
                }
            }
        }
    }

    /**
     * Ensures an already-onboarded local profile is registered in `/usernames/{normalized}` with
     * live `online` / `lastSeen` presence and public key, publishes the 5-digit pair code,
     * and attaches live listeners to `/usernames/{normalized}`, `/admins/{normalized}`, and `.info/connected`.
     */
    fun startIdentityObservation(
        rawUsername: String,
        deviceId: String,
        publicKeyBase64: String = "",
        pairCode: String = "",
        alreadyClaimed: Boolean = false
    ) {
        val display = rawUsername.trim().removePrefix("@")
        val key = normalizeUsername(display)
        if (!USERNAME_KEY_REGEX.matches(key)) return

        activeDisplayName = display
        if (publicKeyBase64.isNotBlank()) activePublicKeyBase64 = publicKeyBase64
        if (PAIR_CODE_REGEX.matches(pairCode.trim())) activePairCode = pairCode.trim()
        if (deviceId.isNotBlank()) activeDeviceId = deviceId

        val listenersHealthy = adminListener != null && usernameOwnerListener != null && connectedListener != null
        if (activeIdentityKey == key && (listenersHealthy || identitySyncJob?.isActive == true)) {
            recomputeAdminState()
            if (listenersHealthy) {
                requestPresenceSync(
                    forceRecheckOwnership = !isVerifiedUsernameOwner,
                    forceRepublishPairCode = true
                )
            }
            return
        }
        stopIdentityObservation()
        activeIdentityKey = key
        activeDisplayName = display
        if (publicKeyBase64.isNotBlank()) activePublicKeyBase64 = publicKeyBase64
        if (PAIR_CODE_REGEX.matches(pairCode.trim())) activePairCode = pairCode.trim()
        hasRemoteOwnershipConflict = false
        isExplicitlyRevokedInAdmins = false
        if (alreadyClaimed) {
            isVerifiedUsernameOwner = true
        }
        recomputeAdminState()

        identitySyncJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (isActive && activeIdentityKey == key) {
                val ok = try {
                    val uid = ensureAnonymousUid()
                    val db = getDatabaseOrNull()
                    if (uid != null && db != null) {
                        attachIdentityListeners(db, key, uid)
                        attachConnectedPresenceListener(db)
                        startPresenceHeartbeat(key)
                        pushPresenceAndCodeOnline(
                            forceRecheckOwnership = !alreadyClaimed || !isVerifiedUsernameOwner,
                            forceRepublishPairCode = true
                        ) || hasRemoteOwnershipConflict
                    } else {
                        false
                    }
                } catch (ce: CancellationException) {
                    if (ce !is TimeoutCancellationException) throw ce
                    false
                } catch (t: Throwable) {
                    Log.w(TAG, "Identity sync pending for $key: ${t.message}")
                    false
                }
                if (ok) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
            }
        }
    }

    private fun startPresenceHeartbeat(identityKey: String) {
        if (presenceHeartbeatJob?.isActive == true && activeIdentityKey == identityKey) return
        presenceHeartbeatJob?.cancel()
        presenceHeartbeatJob = scope.launch(Dispatchers.IO) {
            var retryMs = 2_500L
            while (isActive && activeIdentityKey == identityKey) {
                val status = _rtdbStatus.value
                val synced = status.isUsernameSynced && status.isPairCodeSynced && isRtdbConnected
                val waitMs = if (synced) {
                    retryMs = 2_500L
                    15_000L
                } else {
                    val current = retryMs
                    retryMs = (retryMs * 2).coerceAtMost(10_000L)
                    current
                }
                delay(waitMs)
                if (activeIdentityKey == identityKey) {
                    pushPresenceAndCodeOnline(
                        forceRecheckOwnership = !isVerifiedUsernameOwner,
                        forceRepublishPairCode = !status.isPairCodeSynced
                    )
                }
            }
        }
    }

    private fun requestPresenceSync(
        forceRecheckOwnership: Boolean = false,
        forceRepublishPairCode: Boolean = false
    ) {
        if (presenceSyncInFlight) {
            pendingPresenceResync = true
            return
        }
        scope.launch(Dispatchers.IO) {
            pushPresenceAndCodeOnline(
                forceRecheckOwnership = forceRecheckOwnership,
                forceRepublishPairCode = forceRepublishPairCode
            )
        }
    }

    fun setForegroundPresence(inForeground: Boolean) {
        val changed = isForegroundPresence != inForeground
        isForegroundPresence = inForeground
        if (changed && !activeIdentityKey.isNullOrBlank()) {
            requestPresenceSync(forceRepublishPairCode = false)
        }
    }

    /**
     * Immediately restores Firebase RTDB connection, marks this user `online = true`,
     * re-registers `onDisconnect`, re-attaches inbox & friend presence watchers, and refreshes friends' online states.
     * Called on app start/resume (`onStart`/`onResume`) and network recovery.
     */
    fun ensureOnlineNow() {
        scope.launch(Dispatchers.IO) {
            try {
                val db = getDatabaseOrNull()
                if (db != null) {
                    val disconnectedTooLong = !isRtdbConnected &&
                        lastDisconnectedAtMs > 0L &&
                        (System.currentTimeMillis() - lastDisconnectedAtMs) > 2_000L
                    if (disconnectedTooLong) {
                        cycleDatabaseConnection(db)
                    } else {
                        runCatching { db.goOnline() }
                    }
                }
                val uid = ensureAnonymousUid()
                if (db != null && uid != null) {
                    attachUpdateSourceListener(db)
                    if (connectedListener == null) {
                        attachConnectedPresenceListener(db)
                    }
                }
                val devId = activeDeviceId
                if (!devId.isNullOrBlank() && inboxListener == null) {
                    startInbox(devId)
                }
                val identityDisplay = activeDisplayName.ifBlank { activeIdentityKey.orEmpty() }
                if (identityDisplay.isNotBlank() && !devId.isNullOrBlank() &&
                    (adminListener == null || usernameOwnerListener == null || connectedListener == null || (!isVerifiedUsernameOwner && identitySyncJob?.isActive != true))
                ) {
                    startIdentityObservation(
                        rawUsername = identityDisplay,
                        deviceId = devId,
                        publicKeyBase64 = activePublicKeyBase64,
                        pairCode = activePairCode
                    )
                } else {
                    pushPresenceAndCodeOnline(
                        forceRecheckOwnership = true,
                        forceRepublishPairCode = true
                    )
                }
                activeIdentityKey?.let { startPresenceHeartbeat(it) }
                refreshFriendsPresenceNow()
            } catch (ce: CancellationException) {
                if (ce !is TimeoutCancellationException) throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "ensureOnlineNow failed: ${t.message}")
            }
        }
    }

    /**
     * Publishes this device's active 5-digit pairing code to `/pair_codes/{code}` (auto-removed on disconnect)
     * and keeps `/usernames/{normalized}/pairCode` synced so 5-digit pairing works across any network.
     */
    fun publishPairCode(
        pairCode: String,
        deviceId: String,
        username: String,
        publicKeyBase64: String
    ) {
        val cleanCode = pairCode.trim()
        if (!PAIR_CODE_REGEX.matches(cleanCode)) return
        activePairCode = cleanCode
        if (deviceId.isNotBlank()) activeDeviceId = deviceId
        if (username.isNotBlank()) activeDisplayName = username.trim()
        if (publicKeyBase64.isNotBlank()) activePublicKeyBase64 = publicKeyBase64

        pairCodePublishJob?.cancel()
        pairCodePublishJob = scope.launch(Dispatchers.IO) {
            pushPresenceAndCodeOnline(forceRepublishPairCode = true)
        }
    }

    private suspend fun publishPairCodeLocked(
        db: FirebaseDatabase,
        uid: String,
        deviceId: String,
        display: String,
        pubKey: String,
        initialCode: String
    ): Pair<Boolean, String> {
        var candidateCode = initialCode.trim()
        if (!PAIR_CODE_REGEX.matches(candidateCode) || deviceId.isBlank() || display.isBlank() || pubKey.isBlank()) {
            return false to candidateCode
        }
        val prev = lastPublishedPairCode
        if (!prev.isNullOrBlank() && prev != candidateCode) {
            runCatching {
                db.reference.child(NODE_PAIR_CODES).child(prev).removeValue()
            }
        }
        repeat(4) { attempt ->
            if (attempt > 0) {
                candidateCode = PairingCodec.generateFiveDigitCode("${System.nanoTime()}-${UUID.randomUUID()}")
            }
            val codeRef = db.reference.child(NODE_PAIR_CODES).child(candidateCode)
            val payload = mapOf(
                "ownerUid" to uid,
                "deviceId" to deviceId.take(128),
                "username" to display.take(24),
                "publicKeyBase64" to pubKey.take(512),
                "updatedAt" to ServerValue.TIMESTAMP
            )
            val outcome = runCatching {
                withTimeout(OP_TIMEOUT_SEC * 1000L) {
                    codeRef.setValue(payload).await()
                }
                withTimeout(OP_TIMEOUT_SEC * 1000L) {
                    codeRef.onDisconnect().removeValue().await()
                }
                true
            }
            if (outcome.isSuccess) {
                lastPublishedPairCode = candidateCode
                if (candidateCode != initialCode.trim()) {
                    activePairCode = candidateCode
                    onPairCodeCollisionRotated?.invoke(candidateCode)
                }
                return true to candidateCode
            }
            val err = outcome.exceptionOrNull()
            val msg = err?.message.orEmpty()
            Log.w(TAG, "Pair code publish failed for $candidateCode (attempt ${attempt + 1}): $msg")
            if (!msg.contains("Permission denied", ignoreCase = true)) {
                return false to initialCode.trim()
            }
            // If Permission denied, verify whether that 5-digit code belongs to another active user; if so rotate code
            val existingOwnerDev = runCatching {
                readSnapshotOnce(codeRef, 3_500L).child("deviceId").getValue(String::class.java).orEmpty()
            }.getOrDefault("")
            if (existingOwnerDev.isNotBlank() && existingOwnerDev == deviceId) {
                // Same deviceId rejected => rules on Firebase Console need updating
                return false to initialCode.trim()
            }
        }
        return false to initialCode.trim()
    }

    private suspend fun pushPresenceAndCodeOnline(
        forceRecheckOwnership: Boolean = false,
        forceRepublishPairCode: Boolean = false
    ): Boolean {
        return presenceMutex.withLock {
            presenceSyncInFlight = true
            try {
                var result = pushPresenceAndCodeOnlineLocked(
                    forceRecheckOwnership = forceRecheckOwnership,
                    forceRepublishPairCode = forceRepublishPairCode
                )
                if (pendingPresenceResync) {
                    pendingPresenceResync = false
                    result = pushPresenceAndCodeOnlineLocked(
                        forceRecheckOwnership = forceRecheckOwnership,
                        forceRepublishPairCode = true
                    )
                }
                result
            } finally {
                presenceSyncInFlight = false
            }
        }
    }

    private suspend fun pushPresenceAndCodeOnlineLocked(
        forceRecheckOwnership: Boolean,
        forceRepublishPairCode: Boolean
    ): Boolean {
        var uid = ensureAnonymousUid()
        val db = getDatabaseOrNull()
        val devId = activeDeviceId.orEmpty()
        val display = activeDisplayName.trim()
        val pubKey = activePublicKeyBase64
        var code = activePairCode.trim()
        val key = activeIdentityKey

        if (uid == null || db == null) {
            _rtdbStatus.value = _rtdbStatus.value.copy(
                isConnected = isRtdbConnected,
                activeUsername = display.ifBlank { _rtdbStatus.value.activeUsername },
                errorMessage = lastAuthError ?: "Waiting for Firebase connection"
            )
            return false
        }

        var wroteOnline = false
        var pairCodeOk = false
        var latestError: String? = null
        var needsRules = false

        // 1. Fast-path: write online=true in a single round-trip via updateChildren,
        //    falling back to read+setValue (or socket cycle / token refresh) only if needed.
        if (!key.isNullOrBlank() && devId.isNotBlank() && display.isNotBlank()) {
            val userRef = db.reference.child(NODE_USERNAMES).child(key)
            val skipFastPath = hasRemoteOwnershipConflict && !forceRecheckOwnership
            if (!skipFastPath) {
                fun buildUpdates(currentUid: String): LinkedHashMap<String, Any> = linkedMapOf<String, Any>(
                    "ownerUid" to currentUid,
                    "online" to true,
                    "presenceState" to currentPresenceWireValue(),
                    "lastSeen" to ServerValue.TIMESTAMP,
                    "deviceId" to devId.take(128),
                    "displayName" to display.take(24)
                ).apply {
                    if (pubKey.isNotBlank()) put("publicKeyBase64", pubKey.take(512))
                    if (PAIR_CODE_REGEX.matches(code)) put("pairCode", code)
                    if (activeFcmToken.isNotBlank()) put("fcmToken", activeFcmToken.take(512))
                }

                var fastWriteErr: Throwable? = null
                try {
                    withTimeout(OP_TIMEOUT_SEC * 1000L) {
                        userRef.updateChildren(buildUpdates(uid)).await()
                    }
                    wroteOnline = true
                    isVerifiedUsernameOwner = true
                    hasRemoteOwnershipConflict = false
                } catch (t: TimeoutCancellationException) {
                    fastWriteErr = t
                    Log.w(TAG, "Fast presence update timed out for $key; cycling RTDB socket and retrying")
                    cycleDatabaseConnection(db)
                    try {
                        withTimeout(OP_TIMEOUT_SEC * 1000L) {
                            userRef.updateChildren(buildUpdates(uid)).await()
                        }
                        wroteOnline = true
                        isVerifiedUsernameOwner = true
                        hasRemoteOwnershipConflict = false
                        fastWriteErr = null
                    } catch (ce: CancellationException) {
                        if (ce !is TimeoutCancellationException) throw ce
                        fastWriteErr = ce
                    } catch (t2: Throwable) {
                        fastWriteErr = t2
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    fastWriteErr = t
                }

                if (!wroteOnline && fastWriteErr != null) {
                    // Fallback: inspect server node (required when node doesn't exist yet so claimedAt is missing,
                    // or if cached auth token expired, or if another device owns this username).
                    try {
                        val snap = try {
                            readSnapshotOnce(userRef, LOOKUP_TIMEOUT_MS)
                        } catch (t: TimeoutCancellationException) {
                            cycleDatabaseConnection(db)
                            readSnapshotOnce(userRef, LOOKUP_TIMEOUT_MS)
                        }
                        val existingOwner = snap.child("ownerUid").getValue(String::class.java).orEmpty()
                        val existingDevice = snap.child("deviceId").getValue(String::class.java).orEmpty()
                        val canOwn = !snap.exists() ||
                            existingOwner.isBlank() ||
                            existingOwner == uid ||
                            (existingDevice.isNotBlank() && existingDevice == devId)

                        if (canOwn) {
                            val claimedAtVal: Any = snap.child("claimedAt").getValue(Long::class.java)
                                ?: ServerValue.TIMESTAMP
                            var wroteSet = false
                            var setErr: Throwable? = null
                            try {
                                withTimeout(OP_TIMEOUT_SEC * 1000L) {
                                    userRef.setValue(
                                        buildUsernamePayload(uid, devId, display, pubKey, code, claimedAtVal)
                                    ).await()
                                }
                                wroteSet = true
                            } catch (ce: CancellationException) {
                                if (ce !is TimeoutCancellationException) throw ce
                                setErr = ce
                            } catch (err: Throwable) {
                                setErr = err
                            }

                            // If Permission denied on a same-device/new node, force-refresh Firebase Auth ID token once
                            if (!wroteSet && setErr?.message.orEmpty().contains("Permission denied", ignoreCase = true)) {
                                val refreshedUid = ensureAnonymousUid(forceTokenRefresh = true)
                                if (!refreshedUid.isNullOrBlank()) {
                                    uid = refreshedUid
                                    try {
                                        withTimeout(OP_TIMEOUT_SEC * 1000L) {
                                            userRef.setValue(
                                                buildUsernamePayload(refreshedUid, devId, display, pubKey, code, claimedAtVal)
                                            ).await()
                                        }
                                        wroteSet = true
                                        setErr = null
                                    } catch (ce: CancellationException) {
                                        if (ce !is TimeoutCancellationException) throw ce
                                        setErr = ce
                                    } catch (err2: Throwable) {
                                        setErr = err2
                                    }
                                }
                            }

                            if (wroteSet) {
                                wroteOnline = true
                                isVerifiedUsernameOwner = true
                                hasRemoteOwnershipConflict = false
                            } else {
                                val errMsg = setErr?.message.orEmpty()
                                if (errMsg.contains("Permission denied", ignoreCase = true)) {
                                    needsRules = true
                                    latestError = "Database Permission Denied for @$key — publish database.rules.json in Firebase Console."
                                } else {
                                    latestError = errMsg.ifBlank { "Timed out updating online presence" }
                                }
                                logPresenceErrorThrottled("Failed marking @$key online in database", setErr)
                            }
                        } else {
                            isVerifiedUsernameOwner = false
                            hasRemoteOwnershipConflict = true
                            latestError = "Username @$key is owned by another device/install in database (delete /usernames/$key in Firebase Console to reclaim)"
                            logPresenceErrorThrottled(latestError!!, null, "localDev=${devId.take(8)} remoteDev=${existingDevice.take(8)}")
                        }
                    } catch (ce: CancellationException) {
                        if (ce !is TimeoutCancellationException) throw ce
                        latestError = "Connection to Firebase Realtime Database timed out"
                    } catch (err: Throwable) {
                        val errMsg = err.message.orEmpty()
                        if (errMsg.contains("Permission denied", ignoreCase = true)) {
                            needsRules = true
                            latestError = "Database Permission Denied — publish updated database.rules.json in Firebase Console."
                        } else {
                            latestError = errMsg.ifBlank { "Failed checking username in database" }
                        }
                        logPresenceErrorThrottled("Presence check failed for @$key", err)
                    }
                }
            } else {
                latestError = "Username @$key is owned by another device/install in database (delete /usernames/$key in Firebase Console to reclaim)"
            }

            if (wroteOnline && isVerifiedUsernameOwner && !hasRemoteOwnershipConflict) {
                try {
                    withTimeout(OP_TIMEOUT_SEC * 1000L) {
                        userRef.onDisconnect().updateChildren(
                            mapOf(
                                "online" to false,
                                "presenceState" to "offline",
                                "lastSeen" to ServerValue.TIMESTAMP
                            )
                        ).await()
                    }
                } catch (ce: CancellationException) {
                    if (ce !is TimeoutCancellationException) throw ce
                    Log.w(TAG, "Presence onDisconnect timed out for $key")
                } catch (err: Throwable) {
                    Log.w(TAG, "Presence onDisconnect registration failed for $key: ${err.message}")
                }
                if (key == ADMIN_USERNAME_KEY && !isListedInAdmins) {
                    ensureCozmoAdminNode(db)
                }
                recomputeAdminState()
                startPresenceHeartbeat(key)
            }
        }

        // 2. Ensure active 5-digit code is live under `/pair_codes/$code` with automatic `onDisconnect().removeValue()`
        val activeUid = uid
        if (!activeUid.isNullOrBlank() && PAIR_CODE_REGEX.matches(code) && devId.isNotBlank() && display.isNotBlank() && pubKey.isNotBlank()) {
            val shouldWriteCode = if (forceRepublishPairCode || lastPublishedPairCode != code) {
                true
            } else {
                val codeSnap = runCatching {
                    readSnapshotOnce(db.reference.child(NODE_PAIR_CODES).child(code), 4_000L)
                }.getOrNull()
                if (codeSnap == null || !codeSnap.exists()) {
                    true
                } else {
                    val remoteUid = codeSnap.child("ownerUid").getValue(String::class.java).orEmpty()
                    val remoteDev = codeSnap.child("deviceId").getValue(String::class.java).orEmpty()
                    val remotePub = codeSnap.child("publicKeyBase64").getValue(String::class.java).orEmpty()
                    val remoteUpdated = codeSnap.child("updatedAt").getValue(Long::class.java) ?: 0L
                    val staleAge = (System.currentTimeMillis() - remoteUpdated) > 120_000L
                    remoteUid != activeUid || remoteDev != devId || remotePub != pubKey || staleAge
                }
            }

            if (shouldWriteCode) {
                val published = publishPairCodeLocked(
                    db = db,
                    uid = activeUid,
                    deviceId = devId,
                    display = display,
                    pubKey = pubKey,
                    initialCode = code
                )
                pairCodeOk = published.first
                if (published.second != code) {
                    code = published.second
                    if (wroteOnline && !key.isNullOrBlank()) {
                        runCatching {
                            db.reference.child(NODE_USERNAMES).child(key).child("pairCode").setValue(code)
                        }
                    }
                }
                if (!pairCodeOk && latestError == null) {
                    latestError = "Unable to publish 5-digit pair code to database"
                }
            } else {
                pairCodeOk = true
            }
        }

        val serverConfirmedOnline = wroteOnline || pairCodeOk
        if (serverConfirmedOnline) {
            isRtdbConnected = true
        }
        _rtdbStatus.value = RtdbPresenceStatus(
            isConnected = isRtdbConnected || serverConfirmedOnline,
            isUsernameSynced = wroteOnline && isVerifiedUsernameOwner && !hasRemoteOwnershipConflict,
            isPairCodeSynced = pairCodeOk,
            activeUsername = display.ifBlank { _rtdbStatus.value.activeUsername },
            activePairCode = code,
            errorMessage = latestError,
            needsRulesPublish = needsRules,
            lastSyncedAtMs = if (serverConfirmedOnline) System.currentTimeMillis() else _rtdbStatus.value.lastSyncedAtMs
        )

        return wroteOnline && (pubKey.isBlank() || pairCodeOk)
    }

    private fun logPresenceErrorThrottled(message: String, error: Throwable?, details: String? = null) {
        val now = System.currentTimeMillis()
        if (now - lastPresenceErrorLogAtMs > 60_000L) {
            lastPresenceErrorLogAtMs = now
            AppDiagnosticsLogger.logError("Presence", message, error, details = details)
        }
    }

    private fun attachConnectedPresenceListener(db: FirebaseDatabase) {
        detachConnectedPresenceListener()
        runCatching {
            val cRef = db.getReference(".info/connected")
            val cListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val connected = snapshot.getValue(Boolean::class.java) == true
                    isRtdbConnected = connected
                    if (!connected) {
                        lastDisconnectedAtMs = System.currentTimeMillis()
                    }
                    _rtdbStatus.value = _rtdbStatus.value.copy(isConnected = connected)
                    if (connected) {
                        scope.launch(Dispatchers.IO) {
                            val key = activeIdentityKey
                            val uid = ensureAnonymousUid()
                            if (!key.isNullOrBlank() && uid != null && (usernameOwnerListener == null || adminListener == null)) {
                                attachIdentityListeners(db, key, uid)
                            }
                            requestPresenceSync(
                                forceRecheckOwnership = true,
                                forceRepublishPairCode = true
                            )
                            val devId = activeDeviceId
                            if (!devId.isNullOrBlank() && inboxListener == null) {
                                startInbox(devId)
                            }
                            refreshFriendsPresenceNow()
                        }
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, ".info/connected listener cancelled: ${error.message}")
                    if (connectedListener === this) {
                        connectedRef = null
                        connectedListener = null
                    }
                }
            }
            connectedRef = cRef
            connectedListener = cListener
            cRef.addValueEventListener(cListener)
        }
    }

    /**
     * Looks up a peer permanently registered in `/usernames/{normalized}`.
     */
    suspend fun lookupPeerByUsername(rawUsername: String): DirectoryPeerRecord? {
        val key = normalizeUsername(rawUsername)
        if (!USERNAME_KEY_REGEX.matches(key)) return null
        ensureAnonymousUid() ?: return null
        val db = getDatabaseOrNull() ?: return null
        return try {
            val snap = readSnapshotOnce(db.reference.child(NODE_USERNAMES).child(key), LOOKUP_TIMEOUT_MS)
            parseUsernameSnapshot(snap, fallbackUsername = key)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Username lookup failed for $key: ${t.message}")
            null
        }
    }

    /**
     * Looks up an online peer by their active 5-digit pairing code in `/pair_codes/{code}`.
     */
    suspend fun lookupPeerByPairCode(rawCode: String): DirectoryPeerRecord? {
        val code = rawCode.trim()
        if (!PAIR_CODE_REGEX.matches(code)) return null
        ensureAnonymousUid() ?: return null
        val db = getDatabaseOrNull() ?: return null
        return try {
            val snap = readSnapshotOnce(db.reference.child(NODE_PAIR_CODES).child(code), LOOKUP_TIMEOUT_MS)
            if (!snap.exists()) return null
            val deviceId = snap.child("deviceId").getValue(String::class.java).orEmpty()
            val username = snap.child("username").getValue(String::class.java).orEmpty()
            val pubKey = snap.child("publicKeyBase64").getValue(String::class.java).orEmpty()
            val updatedAt = snap.child("updatedAt").getValue(Long::class.java) ?: System.currentTimeMillis()
            if (deviceId.isBlank() || username.isBlank()) return null
            DirectoryPeerRecord(
                deviceId = deviceId,
                username = username,
                publicKeyBase64 = pubKey,
                online = true,
                lastSeen = updatedAt,
                pairCode = code
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Pair code lookup failed for $code: ${t.message}")
            null
        }
    }

    /**
     * Publishes a signed serverless call offer/reply payload (`PC1:...`) behind a short 6-digit code
     * using the existing `/rooms/{topic}/payload` RTDB path (auto-removed on disconnect).
     */
    suspend fun publishShortCallCode(signedPayload: String): String? {
        val trimmed = signedPayload.trim()
        if (trimmed.isBlank()) return null
        val uid = ensureAnonymousUid() ?: return null
        val db = getDatabaseOrNull() ?: return null
        val wire = encodeWirePayload(trimmed)
        if (wire.length > MAX_PAYLOAD_CHARS) return null

        val shortCode = kotlin.random.Random.nextInt(100_000, 1_000_000).toString()
        val topic = topicForRoom("call:$shortCode")
        return try {
            val ref = db.reference.child(NODE_ROOMS).child(topic).child("invite")
            withTimeout(OP_TIMEOUT_SEC * 1000L) {
                ref.onDisconnect().removeValue().await()
            }
            val payload = mapOf(
                "senderUid" to uid,
                "payload" to wire,
                "ts" to ServerValue.TIMESTAMP
            )
            withTimeout(OP_TIMEOUT_SEC * 1000L) {
                ref.setValue(payload).await()
            }
            shortCode
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed publishing short call code: ${t.message}")
            null
        }
    }

    /**
     * Resolves a short 6-digit call code back into its cryptographically signed `PC1:...` payload.
     */
    suspend fun resolveShortCallCode(rawCode: String): String? {
        val code = rawCode.trim()
        if (!SHORT_CALL_CODE_REGEX.matches(code)) return null
        ensureAnonymousUid() ?: return null
        val db = getDatabaseOrNull() ?: return null
        val topic = topicForRoom("call:$code")
        return try {
            val snap = readSnapshotOnce(
                db.reference.child(NODE_ROOMS).child(topic).child("invite"),
                LOOKUP_TIMEOUT_MS
            )
            if (!snap.exists()) return null
            val ts = snap.child("ts").getValue(Long::class.java) ?: 0L
            if (ts > 0L && System.currentTimeMillis() - ts > SHORT_CALL_CODE_TTL_MS) {
                runCatching { snap.ref.removeValue() }
                return null
            }
            val rawWire = snap.child("payload").getValue(String::class.java).orEmpty()
            if (rawWire.isBlank()) return null
            decodeWirePayload(rawWire)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Short call code lookup failed for $code: ${t.message}")
            null
        }
    }

    fun clearShortCallCode(rawCode: String) {
        val code = rawCode.trim()
        if (!SHORT_CALL_CODE_REGEX.matches(code)) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val db = getDatabaseOrNull() ?: return@launch
                val topic = topicForRoom("call:$code")
                db.reference.child(NODE_ROOMS).child(topic).child("invite").removeValue()
            }
        }
    }

    /**
     * Attaches live listeners to `/usernames/{normalized}` for all saved friends so their
     * real-time Online / Last Seen status stays synced automatically across Wi-Fi & 5G.
     * Automatically retries with exponential backoff if Firebase Auth or network is still warming up.
     */
    fun observeFriendsPresence(
        friends: List<Pair<String, String>>,
        onUpdate: suspend (DirectoryPeerRecord) -> Unit
    ) {
        lastObservedFriends = friends
        lastFriendPresenceCallback = onUpdate
        friendsPresenceAttachJob?.cancel()
        friendsPresenceAttachJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 1_500L
            while (isActive) {
                val uid = ensureAnonymousUid()
                val db = getDatabaseOrNull()
                if (uid != null && db != null) {
                    syncFriendPresenceListenersNow(db, friends, onUpdate)
                    break
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(15_000L)
            }
        }
    }

    /**
     * Re-attaches any dropped friend listeners and performs a fresh one-shot read of every
     * friend's `/usernames/{key}` node so Online status updates immediately on foreground or network switch.
     */
    fun refreshFriendsPresenceNow() {
        val friends = lastObservedFriends
        val callback = lastFriendPresenceCallback ?: return
        if (friends.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val uid = ensureAnonymousUid() ?: return@launch
            val db = getDatabaseOrNull() ?: return@launch
            if (uid.isBlank()) return@launch
            syncFriendPresenceListenersNow(db, friends, callback)
            friends.forEach { (expectedDeviceId, username) ->
                val key = normalizeUsername(username)
                if (!USERNAME_KEY_REGEX.matches(key) || expectedDeviceId.isBlank()) return@forEach
                runCatching {
                    val snap = readSnapshotOnce(db.reference.child(NODE_USERNAMES).child(key), LOOKUP_TIMEOUT_MS)
                    val rec = parseUsernameSnapshot(snap, username)
                    if (rec != null && (rec.deviceId == expectedDeviceId || rec.username.equals(username, ignoreCase = true) || expectedDeviceId.isBlank())) {
                        callback(rec)
                    }
                }
            }
        }
    }

    private fun syncFriendPresenceListenersNow(
        db: FirebaseDatabase,
        friends: List<Pair<String, String>>,
        onUpdate: suspend (DirectoryPeerRecord) -> Unit
    ) {
        val desiredByKey = linkedMapOf<String, Pair<String, String>>()
        friends.forEach { (deviceId, username) ->
            val key = normalizeUsername(username)
            if (USERNAME_KEY_REGEX.matches(key) && deviceId.isNotBlank()) {
                desiredByKey[key] = deviceId to username
            }
        }

        // Detach listeners for removed friends
        friendPresenceListeners.keys.toList().forEach { existingKey ->
            if (existingKey !in desiredByKey) {
                friendPresenceListeners.remove(existingKey)?.let { (ref, lis) ->
                    runCatching { ref.removeEventListener(lis) }
                }
            }
        }

        // Attach listeners for new or previously-cancelled friends
        desiredByKey.forEach { (key, pair) ->
            val (expectedDeviceId, fallbackName) = pair
            if (!friendPresenceListeners.containsKey(key)) {
                runCatching {
                    val ref = db.reference.child(NODE_USERNAMES).child(key)
                    val listener = object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            val rec = parseUsernameSnapshot(snapshot, fallbackName) ?: return
                            if (rec.deviceId == expectedDeviceId || rec.username.equals(fallbackName, ignoreCase = true) || expectedDeviceId.isBlank()) {
                                scope.launch(Dispatchers.IO) {
                                    runCatching { onUpdate(rec) }
                                }
                            }
                        }

                        override fun onCancelled(error: DatabaseError) {
                            Log.w(TAG, "Friend presence listener cancelled for $key: ${error.message}")
                            friendPresenceListeners.remove(key)
                        }
                    }
                    if (friendPresenceListeners.putIfAbsent(key, ref to listener) == null) {
                        ref.addValueEventListener(listener)
                    }
                }
            }
        }
    }

    private fun parseUsernameSnapshot(snapshot: DataSnapshot, fallbackUsername: String): DirectoryPeerRecord? {
        if (!snapshot.exists()) return null
        val deviceId = snapshot.child("deviceId").getValue(String::class.java).orEmpty()
        if (deviceId.isBlank()) return null
        val displayName = snapshot.child("displayName").getValue(String::class.java)
            ?.takeIf { it.isNotBlank() } ?: fallbackUsername
        val pubKey = snapshot.child("publicKeyBase64").getValue(String::class.java).orEmpty()
        val online = snapshot.child("online").getValue(Boolean::class.java) == true
        val rawPresence = snapshot.child("presenceState").getValue(String::class.java).orEmpty().lowercase()
        val presenceState = when {
            !online -> PeerPresenceState.OFFLINE
            rawPresence == "away" -> PeerPresenceState.AWAY
            else -> PeerPresenceState.ONLINE
        }
        val lastSeen = snapshot.child("lastSeen").getValue(Long::class.java)
            ?: snapshot.child("claimedAt").getValue(Long::class.java)
            ?: 0L
        val pairCode = snapshot.child("pairCode").getValue(String::class.java).orEmpty()
        return DirectoryPeerRecord(
            deviceId = deviceId,
            username = displayName,
            publicKeyBase64 = pubKey,
            online = online,
            lastSeen = lastSeen,
            pairCode = pairCode,
            presenceState = presenceState
        )
    }

    private fun attachIdentityListeners(db: FirebaseDatabase, key: String, myUid: String) {
        detachIdentityListeners()

        // 1. Live owner check on /usernames/$key
        runCatching {
            val uRef = db.reference.child(NODE_USERNAMES).child(key)
            val uListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val currentUid = getAuthOrNull()?.currentUser?.uid?.takeIf { it.isNotBlank() } ?: myUid
                    val currentDevId = activeDeviceId.orEmpty()
                    val ownerUid = snapshot.child("ownerUid").getValue(String::class.java).orEmpty()
                    val nodeDeviceId = snapshot.child("deviceId").getValue(String::class.java).orEmpty()
                    val nodeOnline = snapshot.child("online").getValue(Boolean::class.java) == true
                    val nodePresenceState = snapshot.child("presenceState").getValue(String::class.java).orEmpty().lowercase()
                    val nodePubKey = snapshot.child("publicKeyBase64").getValue(String::class.java).orEmpty()
                    val nodePairCode = snapshot.child("pairCode").getValue(String::class.java).orEmpty()
                    val isSameDevice = currentDevId.isNotBlank() && nodeDeviceId.isNotBlank() && nodeDeviceId == currentDevId
                    if (!snapshot.exists()) {
                        isVerifiedUsernameOwner = false
                        hasRemoteOwnershipConflict = false
                        requestPresenceSync(
                            forceRecheckOwnership = true,
                            forceRepublishPairCode = true
                        )
                    } else if (ownerUid == currentUid || isSameDevice || ownerUid.isBlank()) {
                        isVerifiedUsernameOwner = true
                        hasRemoteOwnershipConflict = false
                        if (key == ADMIN_USERNAME_KEY && !isListedInAdmins) {
                            scope.launch(Dispatchers.IO) { ensureCozmoAdminNode(db) }
                        }
                        val keyDrift = activePublicKeyBase64.isNotBlank() && nodePubKey != activePublicKeyBase64
                        val codeDrift = PAIR_CODE_REGEX.matches(activePairCode) && nodePairCode != activePairCode
                        val presenceDrift = nodeOnline && nodePresenceState != currentPresenceWireValue()
                        // Self-heal if a delayed onDisconnect flipped us to offline or a field drifted
                        if (!nodeOnline || ownerUid != currentUid || keyDrift || codeDrift || presenceDrift) {
                            requestPresenceSync(forceRepublishPairCode = !nodeOnline || codeDrift || keyDrift)
                        }
                        startPresenceHeartbeat(key)
                    } else if (currentDevId.isNotBlank()) {
                        isVerifiedUsernameOwner = false
                        hasRemoteOwnershipConflict = true
                        _rtdbStatus.value = _rtdbStatus.value.copy(
                            isUsernameSynced = false,
                            isPairCodeSynced = false,
                            activeUsername = activeDisplayName.ifBlank { key },
                            errorMessage = "@$key is currently registered to a different device/signature in database."
                        )
                    }
                    recomputeAdminState()
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "Username owner listener cancelled: ${error.message}")
                    if (usernameOwnerListener === this) {
                        usernameOwnerRef = null
                        usernameOwnerListener = null
                    }
                    if (activeIdentityKey == key) {
                        scope.launch(Dispatchers.IO) {
                            delay(3_000L)
                            if (activeIdentityKey == key && usernameOwnerListener == null) {
                                ensureOnlineNow()
                            }
                        }
                    }
                }
            }
            usernameOwnerRef = uRef
            usernameOwnerListener = uListener
            uRef.addValueEventListener(uListener)
        }

        // 2. Live admin check on /admins/$key (supports boolean true, "true", or 1 for ANY admin user)
        runCatching {
            val aRef = db.reference.child(NODE_ADMINS).child(key)
            val aListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val listed = parseAdminSnapshotFlag(snapshot)
                    isListedInAdmins = listed
                    isExplicitlyRevokedInAdmins = snapshot.exists() && !listed
                    if (key == ADMIN_USERNAME_KEY && isVerifiedUsernameOwner && !snapshot.exists()) {
                        scope.launch(Dispatchers.IO) { ensureCozmoAdminNode(db) }
                    }
                    recomputeAdminState()
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "Admin listener cancelled for $key: ${error.message}")
                    isExplicitlyRevokedInAdmins = false
                    recomputeAdminState()
                }
            }
            adminRef = aRef
            adminListener = aListener
            aRef.addValueEventListener(aListener)
        }

        // 3. Global live update source check on /update_source
        attachUpdateSourceListener(db)
    }

    private fun parseAdminSnapshotFlag(snapshot: DataSnapshot): Boolean {
        if (!snapshot.exists()) return false
        return when (val raw = snapshot.value) {
            is Boolean -> raw
            is String -> raw.trim().equals("true", ignoreCase = true) || raw.trim() == "1"
            is Number -> raw.toInt() == 1
            else -> false
        }
    }

    private fun recomputeAdminState() {
        val key = activeIdentityKey
        _isAdmin.value = !key.isNullOrBlank() && (
            isListedInAdmins || (key == ADMIN_USERNAME_KEY && !isExplicitlyRevokedInAdmins)
        )
    }

    private fun stopIdentityObservation() {
        activeIdentityKey = null
        identitySyncJob?.cancel()
        identitySyncJob = null
        presenceHeartbeatJob?.cancel()
        presenceHeartbeatJob = null
        detachIdentityListeners()
        detachConnectedPresenceListener()
        isVerifiedUsernameOwner = false
        isListedInAdmins = false
        isExplicitlyRevokedInAdmins = false
        hasRemoteOwnershipConflict = false
        _isAdmin.value = false
    }

    private fun detachIdentityListeners() {
        val aRef = adminRef
        val aLis = adminListener
        if (aRef != null && aLis != null) {
            runCatching { aRef.removeEventListener(aLis) }
        }
        adminRef = null
        adminListener = null

        val uRef = usernameOwnerRef
        val uLis = usernameOwnerListener
        if (uRef != null && uLis != null) {
            runCatching { uRef.removeEventListener(uLis) }
        }
        usernameOwnerRef = null
        usernameOwnerListener = null
    }

    private fun detachConnectedPresenceListener() {
        val cRef = connectedRef
        val cLis = connectedListener
        if (cRef != null && cLis != null) {
            runCatching { cRef.removeEventListener(cLis) }
        }
        connectedRef = null
        connectedListener = null
    }

    private fun detachAllFriendPresenceListeners() {
        friendPresenceListeners.values.forEach { (ref, lis) ->
            runCatching { ref.removeEventListener(lis) }
        }
        friendPresenceListeners.clear()
    }

    private fun stopInbox(clearDeviceId: Boolean = false) {
        if (clearDeviceId) {
            activeDeviceId = null
        }
        inboxAttachJob?.cancel()
        inboxAttachJob = null
        detachInboxListener()
    }

    private fun detachInboxListener() {
        val ref = inboxRef
        val listener = inboxListener
        if (ref != null && listener != null) {
            runCatching { ref.removeEventListener(listener) }
        }
        inboxRef = null
        inboxListener = null
    }

    private fun detachRoomListener() {
        val ref = roomRef
        val listener = roomListener
        if (ref != null && listener != null) {
            runCatching { ref.removeEventListener(listener) }
        }
        roomRef = null
        roomListener = null
    }

    fun publishToDevice(
        targetDeviceId: String,
        rawEnvelopeJson: String,
        persistForOffline: Boolean = false,
        customTtlMs: Long? = null,
        attachOnDisconnectRemove: Boolean = !persistForOffline
    ): Boolean {
        if (targetDeviceId.isBlank()) return false
        val body = encodeWirePayload(rawEnvelopeJson)
        if (body.isEmpty() || body.length > MAX_PAYLOAD_CHARS) return false

        val topic = topicForDevice(targetDeviceId)
        val envId = "env_${UUID.randomUUID().toString().replace("-", "")}"

        var lastError: Throwable? = null
        repeat(2) { attempt ->
            val uid = ensureAnonymousUidBlocking()
            val db = getDatabaseOrNull()
            if (uid != null && db != null) {
                val payload = HashMap<String, Any>().apply {
                    put("senderUid", uid)
                    put("payload", body)
                    put("ts", ServerValue.TIMESTAMP)
                    if (persistForOffline) {
                        put("persistent", true)
                    }
                }
                try {
                    val envRef = db.reference.child(NODE_INBOX).child(topic).child(envId)
                    if (!persistForOffline && attachOnDisconnectRemove) {
                        envRef.onDisconnect().removeValue()
                    }
                    Tasks.await(envRef.setValue(payload), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
                    if (!persistForOffline) {
                        val ttlMs = (customTtlMs ?: HANDSHAKE_SIGNAL_TTL_MS).coerceIn(5_000L, 120_000L)
                        // Auto-delete ephemeral handshake after TTL if recipient stayed offline
                        scope.launch(Dispatchers.IO) {
                            delay(ttlMs)
                            runCatching { envRef.removeValue() }
                        }
                    }
                    return true
                } catch (t: Throwable) {
                    lastError = t
                    Log.w(TAG, "RTDB publish attempt ${attempt + 1} to $topic failed: ${t.message}")
                }
            }
            if (attempt == 0) {
                runCatching { Thread.sleep(600L) }
            }
        }
        val now = System.currentTimeMillis()
        if (now - lastInboxErrorLogAtMs > 20_000L) {
            lastInboxErrorLogAtMs = now
            AppDiagnosticsLogger.logError(
                "RtdbInbox",
                "Failed sending message to peer inbox",
                lastError,
                details = lastError?.message ?: lastAuthError ?: "Firebase Auth/RTDB unavailable"
            )
        }
        return false
    }

    fun publishToRoom(roomCode: String, rawEnvelopeJson: String): Boolean {
        val clean = roomCode.trim()
        if (clean.isBlank()) return false
        val uid = ensureAnonymousUidBlocking() ?: return false
        val db = getDatabaseOrNull() ?: return false
        val body = encodeWirePayload(rawEnvelopeJson)
        if (body.isEmpty() || body.length > MAX_PAYLOAD_CHARS) return false

        val roomTopic = topicForRoom(clean)
        val sigId = "sig_${UUID.randomUUID().toString().replace("-", "")}"
        val payload = mapOf(
            "senderUid" to uid,
            "payload" to body,
            "ts" to ServerValue.TIMESTAMP
        )
        return try {
            val sigRef = db.reference.child(NODE_ROOMS).child(roomTopic).child(sigId)
            sigRef.onDisconnect().removeValue()
            Tasks.await(sigRef.setValue(payload), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
            scope.launch(Dispatchers.IO) {
                delay(ROOM_SIGNAL_TTL_MS)
                runCatching { sigRef.removeValue() }
            }
            true
        } catch (t: Throwable) {
            Log.d(TAG, "RTDB publish to room $roomTopic failed: ${t.message}")
            false
        }
    }

    private fun pruneProcessedKeys() {
        if (processedKeys.size > 300) {
            val cutoff = System.currentTimeMillis() - 120_000L
            processedKeys.entries.removeIf { it.value < cutoff }
        }
    }
}
