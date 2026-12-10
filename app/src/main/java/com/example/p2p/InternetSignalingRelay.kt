package com.example.p2p

import android.content.Context
import android.util.Base64
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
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
    data class Error(val message: String) : UsernameClaimResult()
}

/**
 * Zero-Login, End-to-End Encrypted Firebase Realtime Database Handshake Relay.
 *
 * - Same Wi-Fi / hotspot WITHOUT internet continues to use direct LAN TCP + UDP (< 10ms).
 * - Whenever devices are on different networks (Wi-Fi ↔ 5G, NAT traversal, etc.), this relay
 *   uses silent background Anonymous Auth (`Firebase.auth.signInAnonymously()`) with ZERO login
 *   screens to exchange already ECDSA-signed and ECDH/AES-256-GCM encrypted handshake envelopes
 *   through the user's private Firebase Realtime Database (`ourcall20`).
 * - INSTANT AUTO-DELETE: Every delivered handshake envelope is deleted from Realtime Database
 *   the millisecond it arrives (`snapshot.ref.removeValue()`), leaving zero lingering data.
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
        private const val COMPRESSED_PREFIX = "OCZ1:"
        private const val MAX_PAYLOAD_CHARS = 250_000
        private const val OP_TIMEOUT_SEC = 6L
        private const val CLAIM_TIMEOUT_MS = 10_000L
        private const val ROOM_SIGNAL_TTL_MS = 12_000L
        private const val FALLBACK_RTDB_URL =
            "https://ourcall20-default-rtdb.asia-southeast1.firebasedatabase.app"
        private val USERNAME_KEY_REGEX = Regex("^[a-z0-9_]{3,24}$")

        fun normalizeUsername(raw: String): String = raw.trim().lowercase(Locale.ROOT)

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

    @Volatile
    private var activeDeviceId: String? = null
    @Volatile
    private var activeRoomCode: String? = null
    @Volatile
    private var activeIdentityKey: String? = null
    @Volatile
    private var isVerifiedUsernameOwner: Boolean = false
    @Volatile
    private var isListedInAdmins: Boolean = false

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

    private fun getAuthOrNull(): FirebaseAuth? {
        return try {
            Firebase.auth
        } catch (t: Throwable) {
            Log.w(TAG, "FirebaseAuth unavailable: ${t.message}")
            null
        }
    }

    private fun getDatabaseOrNull(): FirebaseDatabase? {
        val url = resolveDatabaseUrl()
        return try {
            Firebase.database(url)
        } catch (t: Throwable) {
            try {
                Firebase.database
            } catch (t2: Throwable) {
                Log.w(TAG, "FirebaseDatabase unavailable ($url): ${t.message} / ${t2.message}")
                null
            }
        }
    }

    private suspend fun ensureAnonymousUid(): String? {
        val firebaseAuth = getAuthOrNull() ?: return null
        try {
            firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { return it }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed reading currentUser: ${t.message}")
            return null
        }
        return authMutex.withLock {
            try {
                firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { return@withLock it }
                firebaseAuth.signInAnonymously().await().user?.uid?.takeIf { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Silent anonymous auth pending/offline: ${t.message}")
                null
            }
        }
    }

    private fun ensureAnonymousUidBlocking(): String? {
        val firebaseAuth = getAuthOrNull() ?: return null
        return try {
            firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { return it }
            Tasks.await(firebaseAuth.signInAnonymously(), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
                .user?.uid?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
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
                        attachInboxListener(topic)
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
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
            }
        }
    }

    private fun attachInboxListener(topic: String): Boolean {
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
                        // INSTANT AUTO-DELETE: remove the handshake envelope immediately upon delivery
                        snapshot.ref.removeValue().addOnFailureListener { err ->
                            Log.w(TAG, "Failed to auto-delete inbox envelope $key: ${err.message}")
                        }
                        if (rawPayload.isNotBlank()) {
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
    }

    /**
     * Atomically reserves [rawUsername] in Firebase Realtime Database (`/usernames/{normalized}`)
     * so only one device/account can hold a given username at a time.
     * Server-side RTDB rules enforce `!data.exists() || data.child('ownerUid').val() === auth.uid`.
     */
    suspend fun claimUsername(rawUsername: String, deviceId: String): UsernameClaimResult {
        val display = rawUsername.trim()
        val key = normalizeUsername(display)
        if (!USERNAME_KEY_REGEX.matches(key)) {
            return UsernameClaimResult.Error("Use 3-24 letters, numbers, or underscores.")
        }

        val uid = ensureAnonymousUid()
            ?: return UsernameClaimResult.Error("Connect to the internet to verify and reserve your username.")
        val db = getDatabaseOrNull()
            ?: return UsernameClaimResult.Error("Unable to reach Firebase Realtime Database.")

        val userRef = db.reference.child(NODE_USERNAMES).child(key)
        return try {
            val existing = withTimeout(CLAIM_TIMEOUT_MS) { userRef.get().await() }
            if (existing.exists()) {
                val existingOwnerUid = existing.child("ownerUid").getValue(String::class.java).orEmpty()
                if (existingOwnerUid.isNotBlank() && existingOwnerUid != uid) {
                    return UsernameClaimResult.AlreadyTaken
                }
            }

            val claimPayload = mapOf(
                "ownerUid" to uid,
                "deviceId" to deviceId.take(128),
                "displayName" to display.take(24),
                "claimedAt" to ServerValue.TIMESTAMP
            )
            withTimeout(CLAIM_TIMEOUT_MS) { userRef.setValue(claimPayload).await() }

            isVerifiedUsernameOwner = true
            startIdentityObservation(display, deviceId, alreadyClaimed = true)
            UsernameClaimResult.Claimed
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            Log.w(TAG, "Username claim failed for $key: $msg")
            if (msg.contains("Permission denied", ignoreCase = true)) {
                // Re-check whether someone else claimed it concurrently vs rules not yet published
                val existingOwner = runCatching {
                    withTimeout(4_000L) {
                        userRef.get().await().child("ownerUid").getValue(String::class.java).orEmpty()
                    }
                }.getOrNull()
                if (!existingOwner.isNullOrBlank() && existingOwner != uid) {
                    UsernameClaimResult.AlreadyTaken
                } else {
                    UsernameClaimResult.Error("Database permission denied. Publish the updated Realtime Database rules in Firebase Console.")
                }
            } else {
                UsernameClaimResult.Error("Could not verify username availability. Check your internet connection and try again.")
            }
        }
    }

    /**
     * Ensures an already-onboarded local profile is registered in `/usernames/{normalized}`
     * and attaches live listeners to `/usernames/{normalized}` and `/admins/{normalized}`.
     */
    fun startIdentityObservation(rawUsername: String, deviceId: String, alreadyClaimed: Boolean = false) {
        val display = rawUsername.trim()
        val key = normalizeUsername(display)
        if (!USERNAME_KEY_REGEX.matches(key)) return
        if (activeIdentityKey == key && (adminListener != null || identitySyncJob?.isActive == true)) {
            return
        }
        stopIdentityObservation()
        activeIdentityKey = key

        identitySyncJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (isActive && activeIdentityKey == key) {
                val ok = try {
                    val uid = ensureAnonymousUid()
                    val db = getDatabaseOrNull()
                    if (uid != null && db != null) {
                        val userRef = db.reference.child(NODE_USERNAMES).child(key)
                        if (!alreadyClaimed) {
                            val snap = withTimeout(CLAIM_TIMEOUT_MS) { userRef.get().await() }
                            val existingOwner = snap.child("ownerUid").getValue(String::class.java).orEmpty()
                            if (!snap.exists() || existingOwner == uid) {
                                val payload = mapOf(
                                    "ownerUid" to uid,
                                    "deviceId" to deviceId.take(128),
                                    "displayName" to display.take(24),
                                    "claimedAt" to ServerValue.TIMESTAMP
                                )
                                withTimeout(CLAIM_TIMEOUT_MS) { userRef.setValue(payload).await() }
                                isVerifiedUsernameOwner = true
                            } else {
                                isVerifiedUsernameOwner = false
                            }
                        } else {
                            isVerifiedUsernameOwner = true
                        }
                        attachIdentityListeners(db, key, uid)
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

    private fun attachIdentityListeners(db: FirebaseDatabase, key: String, myUid: String) {
        detachIdentityListeners()

        // 1. Live owner check on /usernames/$key
        runCatching {
            val uRef = db.reference.child(NODE_USERNAMES).child(key)
            val uListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val ownerUid = snapshot.child("ownerUid").getValue(String::class.java).orEmpty()
                    isVerifiedUsernameOwner = snapshot.exists() && ownerUid == myUid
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

        // 2. Live read-only admin check on /admins/$key
        runCatching {
            val aRef = db.reference.child(NODE_ADMINS).child(key)
            val aListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    isListedInAdmins = snapshot.getValue(Boolean::class.java) == true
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
        _isAdmin.value = isVerifiedUsernameOwner && isListedInAdmins
    }

    private fun stopIdentityObservation() {
        activeIdentityKey = null
        identitySyncJob?.cancel()
        identitySyncJob = null
        detachIdentityListeners()
        isVerifiedUsernameOwner = false
        isListedInAdmins = false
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
        val uid = ensureAnonymousUidBlocking() ?: return false
        val db = getDatabaseOrNull() ?: return false
        val body = encodeWirePayload(rawEnvelopeJson)
        if (body.isEmpty() || body.length > MAX_PAYLOAD_CHARS) return false

        val topic = topicForDevice(targetDeviceId)
        val envId = "env_${UUID.randomUUID().toString().replace("-", "")}"
        val payload = mapOf(
            "senderUid" to uid,
            "payload" to body,
            "ts" to ServerValue.TIMESTAMP
        )
        return try {
            val envRef = db.reference.child(NODE_INBOX).child(topic).child(envId)
            Tasks.await(envRef.setValue(payload), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
            true
        } catch (t: Throwable) {
            Log.d(TAG, "RTDB publish to device $topic failed: ${t.message}")
            false
        }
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
