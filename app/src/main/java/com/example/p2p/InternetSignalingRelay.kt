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
    val pairCode: String = ""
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
        private const val NODE_PAIR_CODES = "pair_codes"
        private const val COMPRESSED_PREFIX = "OCZ1:"
        private const val MAX_PAYLOAD_CHARS = 250_000
        private const val OP_TIMEOUT_SEC = 8L
        private const val CLAIM_TIMEOUT_MS = 10_000L
        private const val LOOKUP_TIMEOUT_MS = 8_000L
        private const val ROOM_SIGNAL_TTL_MS = 12_000L
        private const val HANDSHAKE_SIGNAL_TTL_MS = 12_000L
        private const val INBOX_STALE_DROP_MS = 45_000L
        private const val FALLBACK_RTDB_URL =
            "https://ourcall20-default-rtdb.asia-southeast1.firebasedatabase.app"
        private val USERNAME_KEY_REGEX = Regex("^[a-z0-9_]{3,24}$")
        private val PAIR_CODE_REGEX = Regex("^[0-9]{5}$")

        const val ADMIN_USERNAME_KEY = "cozmo"

        fun normalizeUsername(raw: String): String =
            raw.trim().removePrefix("@").lowercase(Locale.ROOT)

        fun isAdminUsername(raw: String): Boolean =
            normalizeUsername(raw) == ADMIN_USERNAME_KEY

        fun isValidUsernameKey(raw: String): Boolean =
            USERNAME_KEY_REGEX.matches(normalizeUsername(raw))

        fun isValidPairCode(raw: String): Boolean =
            PAIR_CODE_REGEX.matches(raw.trim())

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

    private val _isAdmin = MutableStateFlow(false)
    val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

    private var inboxAttachJob: Job? = null
    private var roomAttachJob: Job? = null
    private var identitySyncJob: Job? = null
    private var pairCodePublishJob: Job? = null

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
    private var lastPublishedPairCode: String? = null
    @Volatile
    private var isVerifiedUsernameOwner: Boolean = false
    @Volatile
    private var isListedInAdmins: Boolean = false
    @Volatile
    private var hasRemoteOwnershipConflict: Boolean = false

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
                ensureAnonymousUid()
                getDatabaseOrNull()
            }
        }
    }

    private suspend fun ensureAnonymousUid(): String? {
        val firebaseAuth = getAuthOrNull() ?: return null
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
        return authMutex.withLock {
            try {
                firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let {
                    lastAuthError = null
                    return@withLock it
                }
            } catch (_: Throwable) {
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
                    throw e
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
        stopInbox()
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
                        // INSTANT AUTO-DELETE: remove the handshake envelope immediately upon delivery
                        snapshot.ref.removeValue().addOnFailureListener { err ->
                            Log.w(TAG, "Failed to auto-delete inbox envelope $key: ${err.message}")
                        }
                        val now = System.currentTimeMillis()
                        val isTooOld = ts > 0L && (now - ts) > INBOX_STALE_DROP_MS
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
        stopInbox()
        unsubscribeRoom()
        stopIdentityObservation()
        detachAllFriendPresenceListeners()
        pairCodePublishJob?.cancel()
        pairCodePublishJob = null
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
            return UsernameClaimResult.AuthUnavailable(msg)
        }
        val db = getDatabaseOrNull()
            ?: return UsernameClaimResult.AuthUnavailable("Unable to reach Firebase Realtime Database right now.")

        val userRef = db.reference.child(NODE_USERNAMES).child(key)
        return try {
            val existing = readSnapshotOnce(userRef, CLAIM_TIMEOUT_MS)
            val existingClaimedAt: Any = if (existing.exists()) {
                val existingOwnerUid = existing.child("ownerUid").getValue(String::class.java).orEmpty()
                if (existingOwnerUid.isNotBlank() && existingOwnerUid != uid) {
                    return UsernameClaimResult.AlreadyTaken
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
                pairCode = pairCode,
                claimedAt = existingClaimedAt
            )
            withTimeout(CLAIM_TIMEOUT_MS) { userRef.setValue(claimPayload).await() }

            isVerifiedUsernameOwner = true
            hasRemoteOwnershipConflict = false
            if (key == ADMIN_USERNAME_KEY) {
                ensureCozmoAdminNode(db)
            }
            startIdentityObservation(
                rawUsername = display,
                deviceId = deviceId,
                publicKeyBase64 = publicKeyBase64,
                pairCode = pairCode,
                alreadyClaimed = true
            )
            UsernameClaimResult.Claimed
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            Log.w(TAG, "Username claim failed for $key: $msg")
            if (msg.contains("Permission denied", ignoreCase = true)) {
                val existingOwner = runCatching {
                    readSnapshotOnce(userRef, 4_000L).child("ownerUid").getValue(String::class.java).orEmpty()
                }.getOrNull()
                if (!existingOwner.isNullOrBlank() && existingOwner != uid) {
                    UsernameClaimResult.AlreadyTaken
                } else {
                    UsernameClaimResult.Error("Database permission denied. Publish the updated Realtime Database rules in Firebase Console.")
                }
            } else {
                val detail = msg.take(120).ifBlank { t.javaClass.simpleName }
                UsernameClaimResult.AuthUnavailable(
                    "Could not reach Firebase Realtime Database ($detail). Check internet/MIUI data permissions or retry."
                )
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
            "lastSeen" to ServerValue.TIMESTAMP
        )
        if (publicKeyBase64.isNotBlank()) {
            map["publicKeyBase64"] = publicKeyBase64.take(512)
        }
        if (PAIR_CODE_REGEX.matches(pairCode.trim())) {
            map["pairCode"] = pairCode.trim()
        }
        return map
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

        if (activeIdentityKey == key && (adminListener != null || identitySyncJob?.isActive == true)) {
            // Update publicKey / pairCode in place if newly available
            if (publicKeyBase64.isNotBlank() || PAIR_CODE_REGEX.matches(pairCode.trim())) {
                scope.launch(Dispatchers.IO) {
                    pushPresenceAndCodeOnline()
                }
            }
            return
        }
        stopIdentityObservation()
        activeIdentityKey = key
        activeDisplayName = display
        if (publicKeyBase64.isNotBlank()) activePublicKeyBase64 = publicKeyBase64
        if (PAIR_CODE_REGEX.matches(pairCode.trim())) activePairCode = pairCode.trim()
        hasRemoteOwnershipConflict = false
        recomputeAdminState()

        identitySyncJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (isActive && activeIdentityKey == key) {
                val ok = try {
                    val uid = ensureAnonymousUid()
                    val db = getDatabaseOrNull()
                    if (uid != null && db != null) {
                        val userRef = db.reference.child(NODE_USERNAMES).child(key)
                        if (!alreadyClaimed) {
                            val snap = readSnapshotOnce(userRef, CLAIM_TIMEOUT_MS)
                            val existingOwner = snap.child("ownerUid").getValue(String::class.java).orEmpty()
                            if (!snap.exists() || existingOwner == uid) {
                                val claimedAtVal: Any = snap.child("claimedAt").getValue(Long::class.java)
                                    ?: ServerValue.TIMESTAMP
                                val payload = buildUsernamePayload(
                                    uid = uid,
                                    deviceId = deviceId,
                                    displayName = display,
                                    publicKeyBase64 = activePublicKeyBase64,
                                    pairCode = activePairCode,
                                    claimedAt = claimedAtVal
                                )
                                withTimeout(CLAIM_TIMEOUT_MS) { userRef.setValue(payload).await() }
                                isVerifiedUsernameOwner = true
                                hasRemoteOwnershipConflict = false
                                if (key == ADMIN_USERNAME_KEY) {
                                    ensureCozmoAdminNode(db)
                                }
                            } else {
                                isVerifiedUsernameOwner = false
                                hasRemoteOwnershipConflict = true
                            }
                            recomputeAdminState()
                        } else {
                            isVerifiedUsernameOwner = true
                            hasRemoteOwnershipConflict = false
                            if (key == ADMIN_USERNAME_KEY) {
                                ensureCozmoAdminNode(db)
                            }
                            recomputeAdminState()
                        }
                        attachIdentityListeners(db, key, uid)
                        attachConnectedPresenceListener(db)
                        pushPresenceAndCodeOnline()
                        true
                    } else {
                        false
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "Identity sync pending for $key: ${t.message}")
                    false
                }
                if (ok) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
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
            pushPresenceAndCodeOnline()
        }
    }

    private suspend fun pushPresenceAndCodeOnline() {
        val uid = ensureAnonymousUid() ?: return
        val db = getDatabaseOrNull() ?: return
        val devId = activeDeviceId.orEmpty()
        val display = activeDisplayName.trim()
        val pubKey = activePublicKeyBase64
        val code = activePairCode.trim()
        val key = activeIdentityKey

        // 1. Update live presence (`online = true`, `lastSeen`) + `onDisconnect` offline handler on `/usernames/$key`
        if (!key.isNullOrBlank() && isVerifiedUsernameOwner && devId.isNotBlank() && display.isNotBlank()) {
            runCatching {
                val userRef = db.reference.child(NODE_USERNAMES).child(key)
                userRef.onDisconnect().updateChildren(
                    mapOf(
                        "online" to false,
                        "lastSeen" to ServerValue.TIMESTAMP
                    )
                )
                val updates = linkedMapOf<String, Any>(
                    "online" to true,
                    "lastSeen" to ServerValue.TIMESTAMP,
                    "deviceId" to devId.take(128),
                    "displayName" to display.take(24)
                )
                if (pubKey.isNotBlank()) {
                    updates["publicKeyBase64"] = pubKey.take(512)
                }
                if (PAIR_CODE_REGEX.matches(code)) {
                    updates["pairCode"] = code
                }
                userRef.updateChildren(updates)
            }.onFailure { err ->
                Log.w(TAG, "Presence update failed for $key: ${err.message}")
            }
        }

        // 2. Publish active 5-digit code to `/pair_codes/$code` with automatic `onDisconnect().removeValue()`
        if (PAIR_CODE_REGEX.matches(code) && devId.isNotBlank() && display.isNotBlank() && pubKey.isNotBlank()) {
            val prev = lastPublishedPairCode
            if (!prev.isNullOrBlank() && prev != code) {
                runCatching {
                    db.reference.child(NODE_PAIR_CODES).child(prev).removeValue()
                }
            }
            runCatching {
                val codeRef = db.reference.child(NODE_PAIR_CODES).child(code)
                codeRef.onDisconnect().removeValue()
                val payload = mapOf(
                    "ownerUid" to uid,
                    "deviceId" to devId.take(128),
                    "username" to display.take(24),
                    "publicKeyBase64" to pubKey.take(512),
                    "updatedAt" to ServerValue.TIMESTAMP
                )
                codeRef.setValue(payload)
                lastPublishedPairCode = code
            }.onFailure { err ->
                Log.w(TAG, "Pair code publish failed for $code: ${err.message}")
            }
        }
    }

    private fun attachConnectedPresenceListener(db: FirebaseDatabase) {
        detachConnectedPresenceListener()
        runCatching {
            val cRef = db.getReference(".info/connected")
            val cListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val connected = snapshot.getValue(Boolean::class.java) == true
                    if (connected) {
                        scope.launch(Dispatchers.IO) {
                            pushPresenceAndCodeOnline()
                            val devId = activeDeviceId
                            if (!devId.isNullOrBlank() && inboxListener == null) {
                                startInbox(devId)
                            }
                        }
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, ".info/connected listener cancelled: ${error.message}")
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
     * Attaches live listeners to `/usernames/{normalized}` for all saved friends so their
     * real-time Online / Last Seen status stays synced automatically across Wi-Fi & 5G.
     */
    fun observeFriendsPresence(
        friends: List<Pair<String, String>>,
        onUpdate: suspend (DirectoryPeerRecord) -> Unit
    ) {
        scope.launch(Dispatchers.IO) {
            ensureAnonymousUid() ?: return@launch
            val db = getDatabaseOrNull() ?: return@launch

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

            // Attach listeners for new friends
            desiredByKey.forEach { (key, pair) ->
                val (expectedDeviceId, fallbackName) = pair
                if (!friendPresenceListeners.containsKey(key)) {
                    runCatching {
                        val ref = db.reference.child(NODE_USERNAMES).child(key)
                        val listener = object : ValueEventListener {
                            override fun onDataChange(snapshot: DataSnapshot) {
                                val rec = parseUsernameSnapshot(snapshot, fallbackName) ?: return
                                if (rec.deviceId == expectedDeviceId || expectedDeviceId.isBlank()) {
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { onUpdate(rec) }
                                    }
                                }
                            }

                            override fun onCancelled(error: DatabaseError) {
                                Log.d(TAG, "Friend presence listener cancelled for $key: ${error.message}")
                            }
                        }
                        if (friendPresenceListeners.putIfAbsent(key, ref to listener) == null) {
                            ref.addValueEventListener(listener)
                        }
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
            pairCode = pairCode
        )
    }

    private fun attachIdentityListeners(db: FirebaseDatabase, key: String, myUid: String) {
        detachIdentityListeners()

        // 1. Live owner check on /usernames/$key
        runCatching {
            val uRef = db.reference.child(NODE_USERNAMES).child(key)
            val uListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val ownerUid = snapshot.child("ownerUid").getValue(String::class.java).orEmpty()
                    if (snapshot.exists() && ownerUid.isNotBlank() && ownerUid != myUid) {
                        isVerifiedUsernameOwner = false
                        hasRemoteOwnershipConflict = true
                    } else if (snapshot.exists() && ownerUid == myUid) {
                        isVerifiedUsernameOwner = true
                        hasRemoteOwnershipConflict = false
                        if (key == ADMIN_USERNAME_KEY && !isListedInAdmins) {
                            scope.launch(Dispatchers.IO) { ensureCozmoAdminNode(db) }
                        }
                    }
                    recomputeAdminState()
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "Username owner listener cancelled: ${error.message}")
                }
            }
            usernameOwnerRef = uRef
            usernameOwnerListener = uListener
            uRef.addValueEventListener(uListener)
        }

        // 2. Live admin check on /admins/$key (auto-creates /admins/cozmo = true if cozmo owns it)
        runCatching {
            val aRef = db.reference.child(NODE_ADMINS).child(key)
            val aListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    isListedInAdmins = snapshot.getValue(Boolean::class.java) == true
                    if (key == ADMIN_USERNAME_KEY && isVerifiedUsernameOwner && !isListedInAdmins) {
                        scope.launch(Dispatchers.IO) { ensureCozmoAdminNode(db) }
                    }
                    recomputeAdminState()
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "Admin listener cancelled for $key: ${error.message}")
                    isListedInAdmins = false
                    recomputeAdminState()
                }
            }
            adminRef = aRef
            adminListener = aListener
            aRef.addValueEventListener(aListener)
        }
    }

    private fun recomputeAdminState() {
        _isAdmin.value = (activeIdentityKey == ADMIN_USERNAME_KEY) && !hasRemoteOwnershipConflict
    }

    private fun stopIdentityObservation() {
        activeIdentityKey = null
        identitySyncJob?.cancel()
        identitySyncJob = null
        detachIdentityListeners()
        detachConnectedPresenceListener()
        isVerifiedUsernameOwner = false
        isListedInAdmins = false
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

    private fun stopInbox() {
        activeDeviceId = null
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

    fun publishToDevice(targetDeviceId: String, rawEnvelopeJson: String): Boolean {
        if (targetDeviceId.isBlank()) return false
        val body = encodeWirePayload(rawEnvelopeJson)
        if (body.isEmpty() || body.length > MAX_PAYLOAD_CHARS) return false

        val topic = topicForDevice(targetDeviceId)
        val envId = "env_${UUID.randomUUID().toString().replace("-", "")}"

        repeat(2) { attempt ->
            val uid = ensureAnonymousUidBlocking()
            val db = getDatabaseOrNull()
            if (uid != null && db != null) {
                val payload = mapOf(
                    "senderUid" to uid,
                    "payload" to body,
                    "ts" to ServerValue.TIMESTAMP
                )
                try {
                    val envRef = db.reference.child(NODE_INBOX).child(topic).child(envId)
                    envRef.onDisconnect().removeValue()
                    Tasks.await(envRef.setValue(payload), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
                    // Auto-delete ephemeral handshake after short TTL if recipient was offline
                    scope.launch(Dispatchers.IO) {
                        delay(HANDSHAKE_SIGNAL_TTL_MS)
                        runCatching { envRef.removeValue() }
                    }
                    return true
                } catch (t: Throwable) {
                    Log.w(TAG, "RTDB publish attempt ${attempt + 1} to $topic failed: ${t.message}")
                }
            }
            if (attempt == 0) {
                runCatching { Thread.sleep(600L) }
            }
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
