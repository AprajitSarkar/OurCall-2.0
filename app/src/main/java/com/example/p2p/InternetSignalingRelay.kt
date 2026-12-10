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
import com.google.firebase.database.database
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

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
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val scope: CoroutineScope,
    private val onEnvelopeReceived: suspend (rawEnvelopeJson: String) -> Unit
) {
    companion object {
        private const val TAG = "RtdbRelay"
        private const val NODE_INBOX = "inbox"
        private const val NODE_ROOMS = "rooms"
        private const val COMPRESSED_PREFIX = "OCZ1:"
        private const val MAX_PAYLOAD_CHARS = 250_000
        private const val OP_TIMEOUT_SEC = 6L
        private const val ROOM_SIGNAL_TTL_MS = 12_000L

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

    private val auth: FirebaseAuth by lazy { Firebase.auth }
    private val database: FirebaseDatabase by lazy { Firebase.database }
    private val authMutex = Mutex()

    private var inboxAttachJob: Job? = null
    private var roomAttachJob: Job? = null

    @Volatile
    private var activeDeviceId: String? = null
    @Volatile
    private var activeRoomCode: String? = null

    @Volatile
    private var inboxRef: DatabaseReference? = null
    @Volatile
    private var inboxListener: ChildEventListener? = null

    @Volatile
    private var roomRef: DatabaseReference? = null
    @Volatile
    private var roomListener: ChildEventListener? = null

    private val processedKeys = ConcurrentHashMap<String, Long>()

    private suspend fun ensureAnonymousUid(): String? {
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { return it }
        return authMutex.withLock {
            auth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { return@withLock it }
            try {
                auth.signInAnonymously().await().user?.uid?.takeIf { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Silent anonymous auth pending/offline: ${e.message}")
                null
            }
        }
    }

    private fun ensureAnonymousUidBlocking(): String? {
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { return it }
        return try {
            Tasks.await(auth.signInAnonymously(), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
                .user?.uid?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.d(TAG, "Anonymous auth skipped (offline or unavailable): ${e.message}")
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
                val uid = ensureAnonymousUid()
                if (uid != null) {
                    attachInboxListener(topic)
                    break
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
            }
        }
    }

    private fun attachInboxListener(topic: String) {
        detachInboxListener()
        val ref = database.reference.child(NODE_INBOX).child(topic)
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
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
                val uid = ensureAnonymousUid()
                if (uid != null) {
                    attachRoomListener(roomTopic, uid)
                    break
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
            }
        }
    }

    private fun attachRoomListener(roomTopic: String, myUid: String) {
        detachRoomListener()
        val ref = database.reference.child(NODE_ROOMS).child(roomTopic)
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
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
        val body = encodeWirePayload(rawEnvelopeJson)
        if (body.isEmpty() || body.length > MAX_PAYLOAD_CHARS) return false

        val topic = topicForDevice(targetDeviceId)
        val envId = "env_${UUID.randomUUID().toString().replace("-", "")}"
        val envRef = database.reference.child(NODE_INBOX).child(topic).child(envId)
        val payload = mapOf(
            "senderUid" to uid,
            "payload" to body,
            "ts" to ServerValue.TIMESTAMP
        )
        return try {
            Tasks.await(envRef.setValue(payload), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
            true
        } catch (e: Exception) {
            Log.d(TAG, "RTDB publish to device $topic failed: ${e.message}")
            false
        }
    }

    fun publishToRoom(roomCode: String, rawEnvelopeJson: String): Boolean {
        val clean = roomCode.trim()
        if (clean.isBlank()) return false
        val uid = ensureAnonymousUidBlocking() ?: return false
        val body = encodeWirePayload(rawEnvelopeJson)
        if (body.isEmpty() || body.length > MAX_PAYLOAD_CHARS) return false

        val roomTopic = topicForRoom(clean)
        val sigId = "sig_${UUID.randomUUID().toString().replace("-", "")}"
        val sigRef = database.reference.child(NODE_ROOMS).child(roomTopic).child(sigId)
        val payload = mapOf(
            "senderUid" to uid,
            "payload" to body,
            "ts" to ServerValue.TIMESTAMP
        )
        return try {
            sigRef.onDisconnect().removeValue()
            Tasks.await(sigRef.setValue(payload), OP_TIMEOUT_SEC, TimeUnit.SECONDS)
            true
        } catch (e: Exception) {
            Log.d(TAG, "RTDB publish to room $roomTopic failed: ${e.message}")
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
