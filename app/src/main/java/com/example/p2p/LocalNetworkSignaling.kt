package com.example.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.call.CallNotificationManager
import com.example.chat.AvatarStore
import com.example.chat.ChatMediaStorage
import com.example.crypto.CryptoManager
import com.example.data.PulseCallRepository
import com.example.data.local.CallDirection
import com.example.data.local.CallStatus
import com.example.data.local.CallType
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.data.local.FriendEntity
import com.example.data.local.LocalProfileEntity
import com.example.diagnostics.AppDiagnosticsLogger
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 100% Serverless & Offline-Capable Local Network Peer Discovery & Per-Peer E2EE TCP Signaling:
 * - Dual discovery: Android mDNS (_pulsecall._tcp.) + Offline LAN UDP Broadcast Beacon (port 45991)
 *   so same-Wi-Fi / hotspot devices find each other instantly with ZERO internet required.
 * - Per-connection E2EE isolation: private non-handshake peer traffic is wrapped in
 *   SignalType.ENCRYPTED_ENVELOPE (ECDH P-256 -> AES-256-GCM with AAD `senderId|targetId|envelopeId`
 *   + ECDSA-SHA256 signature verified against pinned friend public keys).
 * - Mutual 5-digit pairing code, signed QR pairing, & Room QR lobbies.
 * - Direct P2P chat, live typing, chunked per-peer isolated media/voice/file transfers, & WebRTC signaling.
 */
class LocalNetworkSignaling(
    private val context: Context,
    private val repository: PulseCallRepository
) {
    companion object {
        const val RELAY_HOST = "relay"
        const val PENDING_OFFLINE_PAIR_SOURCE = "Pending online sync"
        const val PENDING_RECOVERY_PAIR_SOURCE = "Restoring when online"
        private const val TAG = "LocalNetSignaling"
        private const val SERVICE_TYPE = "_pulsecall._tcp."
        private const val UDP_DISCOVERY_PORT = 45991
        private const val SOCKET_TIMEOUT_MS = 6000
        private const val LAN_CONNECT_TIMEOUT_MS = 900
        private const val MEDIA_CHUNK_BYTES = 48 * 1024
        private const val RELAY_MEDIA_CHUNK_BYTES = 16 * 1024
        private const val PEER_STALE_TIMEOUT_MS = 32_000L

        private val PRIVATE_ENCRYPTED_TYPES = setOf(
            SignalType.P2P_OFFER,
            SignalType.P2P_ANSWER,
            SignalType.P2P_ICE,
            SignalType.CALL_OFFER,
            SignalType.CALL_ANSWER,
            SignalType.CALL_ICE,
            SignalType.CALL_REJECT,
            SignalType.CALL_END,
            SignalType.TYPING_STATUS,
            SignalType.CHAT_TEXT,
            SignalType.CHAT_DELIVERED,
            SignalType.CHAT_READ,
            SignalType.CHAT_REACTION,
            SignalType.CHAT_MEDIA_START,
            SignalType.CHAT_MEDIA_CHUNK,
            SignalType.CHAT_MEDIA_END,
            SignalType.CHAT_MEDIA_CANCEL,
            SignalType.MISSED_CALL_SYNC,
            SignalType.AVATAR_REQUEST,
            SignalType.AVATAR_SYNC_START,
            SignalType.AVATAR_SYNC_CHUNK,
            SignalType.AVATAR_SYNC_END
        )

        /**
         * Strict allowlist: ONLY ephemeral pairing & WebRTC setup handshakes may ever
         * use Firebase Realtime Database `/inbox` (and are deleted immediately upon arrival).
         * Chat texts, media, typing, receipts, and heartbeats NEVER touch Firebase.
         */
        private val HANDSHAKE_RELAY_TYPES = setOf(
            SignalType.PAIR_HANDSHAKE,
            SignalType.PAIR_HANDSHAKE_ACK,
            SignalType.P2P_OFFER,
            SignalType.P2P_ANSWER,
            SignalType.P2P_ICE,
            SignalType.CALL_OFFER,
            SignalType.CALL_ANSWER,
            SignalType.CALL_ICE,
            SignalType.CALL_REJECT,
            SignalType.CALL_END
        )

        private val AVATAR_RELAY_FALLBACK_TYPES = setOf(
            SignalType.AVATAR_REQUEST,
            SignalType.AVATAR_SYNC_START,
            SignalType.AVATAR_SYNC_CHUNK,
            SignalType.AVATAR_SYNC_END,
            SignalType.RECOVERY_PROBE,
            SignalType.RECOVERY_BUNDLE
        )
    }

    @Volatile
    var onIncomingLiveLocation: ((peerDeviceId: String, peerUsername: String, locationJson: String, isLiveUpdate: Boolean) -> Unit)? = null

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught signaling coroutine error: ${throwable.message}", throwable)
        AppDiagnosticsLogger.logError("LocalNetwork", "Background signaling error", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val startMutex = Mutex()
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var udpListenerJob: Job? = null
    private var udpBroadcastJob: Job? = null

    var localPort: Int = 0
        private set
    @Volatile
    private var isRunning = false
    private var registeredServiceName: String? = null

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveExecutor = Executors.newSingleThreadExecutor()

    private val _isLocalActive = MutableStateFlow(false)
    val isLocalActive: StateFlow<Boolean> = _isLocalActive.asStateFlow()

    private val _discoveredPeers = MutableStateFlow<Map<String, DiscoveredPeer>>(emptyMap())
    val discoveredPeers: StateFlow<Map<String, DiscoveredPeer>> = _discoveredPeers.asStateFlow()

    private val _incomingFriendRequests = MutableStateFlow<List<IncomingFriendRequest>>(emptyList())
    val incomingFriendRequests: StateFlow<List<IncomingFriendRequest>> = _incomingFriendRequests.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val _incomingChatBanners = MutableSharedFlow<IncomingChatBanner>(extraBufferCapacity = 16)
    val incomingChatBanners: SharedFlow<IncomingChatBanner> = _incomingChatBanners.asSharedFlow()

    private val _incomingCallOffers = MutableSharedFlow<IncomingLanCallOffer>(extraBufferCapacity = 8)
    val incomingCallOffers: SharedFlow<IncomingLanCallOffer> = _incomingCallOffers.asSharedFlow()

    private val _remoteCallAnswers = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8)
    val remoteCallAnswers: SharedFlow<Pair<String, String>> = _remoteCallAnswers.asSharedFlow()

    private val _remoteIceCandidates = MutableSharedFlow<Triple<String, String, Int>>(extraBufferCapacity = 64)
    val remoteIceCandidates: SharedFlow<Triple<String, String, Int>> = _remoteIceCandidates.asSharedFlow()

    // Pair(callId, "REASON|senderUsername")
    private val _remoteCallEnded = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8)
    val remoteCallEnded: SharedFlow<Pair<String, String>> = _remoteCallEnded.asSharedFlow()

    // --- 5-Digit Pairing & Multi-User Call Rooms ---
    private val _myPairCode = MutableStateFlow(PairingCodec.generateFiveDigitCode())
    val myPairCode: StateFlow<String> = _myPairCode.asStateFlow()

    private val _activeRoom = MutableStateFlow<ActiveRoomLobby?>(null)
    val activeRoom: StateFlow<ActiveRoomLobby?> = _activeRoom.asStateFlow()

    // --- P2P Chat Typing & Chunked Transfer State ---
    private val _typingPeers = MutableStateFlow<Set<String>>(emptySet())
    val typingPeers: StateFlow<Set<String>> = _typingPeers.asStateFlow()

    private val _transferProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val transferProgress: StateFlow<Map<String, Float>> = _transferProgress.asStateFlow()

    private val cancelledTransfers = ConcurrentHashMap.newKeySet<String>()
    private val activeSyncPeers = ConcurrentHashMap.newKeySet<String>()
    private val seenEnvelopeSignatures = ConcurrentHashMap<String, Long>()
    private val internetRelay: InternetSignalingRelay by lazy {
        InternetSignalingRelay(context.applicationContext, scope) { rawLine ->
            processRawEnvelopeLine(rawLine, RELAY_HOST)
        }.apply {
            onPairCodeCollisionRotated = { newCode ->
                _myPairCode.value = newCode
            }
        }
    }

    private val p2pDataTransport: PeerP2pDataTransport by lazy {
        PeerP2pDataTransport(
            context = context.applicationContext,
            scope = scope,
            myDeviceIdProvider = { repository.getProfileOnce()?.deviceId.orEmpty() },
            sendHandshakeSignal = { peerDeviceId, signalType, extra ->
                val profile = repository.getProfileOnce() ?: return@PeerP2pDataTransport false
                val peerPub = repository.getFriendByDeviceId(peerDeviceId)?.publicKeyBase64
                    ?: _discoveredPeers.value[peerDeviceId]?.publicKeyBase64.orEmpty()
                sendPrivateOrSigned(
                    host = RELAY_HOST,
                    port = 0,
                    targetDeviceId = peerDeviceId,
                    targetPublicKey = peerPub,
                    type = signalType,
                    profile = profile,
                    extra = extra
                )
            },
            onChannelMessageReceived = { _, rawEnvelope ->
                processRawEnvelopeLine(rawEnvelope, RELAY_HOST)
            },
            onChannelOpened = { peerDeviceId ->
                flushPendingForPeer(peerDeviceId)
                syncMyAvatarToPeer(peerDeviceId)
                scope.launch {
                    val friend = repository.getFriendByDeviceId(peerDeviceId)
                    if (peerDeviceId in pendingRecoveryPeers ||
                        friend?.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                    ) {
                        sendRecoveryBundleToPeer(peerDeviceId)
                    }
                }
            }
        )
    }

    private val rtdbOnlinePeers = ConcurrentHashMap<String, Boolean>()
    private val ackedPairPeers = ConcurrentHashMap.newKeySet<String>()
    private val pendingRecoveryPeers = ConcurrentHashMap.newKeySet<String>()
    private val activeRecoveryPushPeers = ConcurrentHashMap.newKeySet<String>()
    private val lastPairSyncSentAt = ConcurrentHashMap<String, Long>()
    private var friendsPresenceJob: Job? = null
    private var onlineSyncLoopJob: Job? = null

    val isAdmin: StateFlow<Boolean>
        get() = internetRelay.isAdmin

    val remoteUpdateSource: StateFlow<RemoteUpdateSource?>
        get() = internetRelay.remoteUpdateSource

    val rtdbStatus: StateFlow<RtdbPresenceStatus>
        get() = internetRelay.rtdbStatus

    fun retryRtdbSync() = internetRelay.ensureOnlineNow()

    suspend fun fetchRemoteUpdateSourceOnce(): RemoteUpdateSource? =
        internetRelay.fetchRemoteUpdateSourceOnce()

    suspend fun seedUpdateSourceIfMissing(rawUrlOrSlug: String) =
        internetRelay.seedUpdateSourceIfMissing(rawUrlOrSlug)

    suspend fun updateGlobalUpdateSource(rawUrlOrSlug: String): Result<RemoteUpdateSource> =
        internetRelay.updateGlobalUpdateSource(rawUrlOrSlug)

    fun prewarmFirebaseAuth() {
        internetRelay.prewarmAuth()
    }

    suspend fun claimUsername(
        username: String,
        deviceId: String,
        publicKeyBase64: String = ""
    ): UsernameClaimResult {
        return internetRelay.claimUsername(
            rawUsername = username,
            deviceId = deviceId,
            publicKeyBase64 = publicKeyBase64,
            pairCode = _myPairCode.value
        )
    }

    suspend fun publishShortCallCode(signedPayload: String): String? =
        internetRelay.publishShortCallCode(signedPayload)

    suspend fun resolveShortCallCode(shortCode: String): String? =
        internetRelay.resolveShortCallCode(shortCode)

    fun clearShortCallCode(shortCode: String) =
        internetRelay.clearShortCallCode(shortCode)

    private data class IncomingMediaBuffer(
        val messageId: String,
        val peerDeviceId: String,
        val senderUsername: String,
        val messageType: ChatMessageType,
        val caption: String,
        val fileName: String,
        val mime: String,
        val totalChunks: Int,
        val durationSeconds: Long,
        val isViewOnce: Boolean,
        val viewOnceDurationSeconds: Long = 0L,
        val isVoiceNote: Boolean,
        val replyToMessageId: String? = null,
        val replyToSender: String? = null,
        val replyToPreview: String? = null,
        val chunks: MutableMap<Int, ByteArray> = mutableMapOf()
    )

    private data class IncomingAvatarBuffer(
        val peerDeviceId: String,
        val avatarHash: String,
        val totalChunks: Int,
        val chunks: ConcurrentHashMap<Int, ByteArray> = ConcurrentHashMap(),
        @Volatile var endReceived: Boolean = false
    )

    private val incomingMediaBuffers = ConcurrentHashMap<String, IncomingMediaBuffer>()
    private val incomingAvatarBuffers = ConcurrentHashMap<String, IncomingAvatarBuffer>()
    private val syncedAvatarHashByPeer = ConcurrentHashMap<String, String>()
    private val activeAvatarPushPeers = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    var activeOpenChatPeerId: String? = null

    @Volatile
    var isAppInForeground: Boolean = false

    fun regeneratePairCode() {
        val nextCode = PairingCodec.generateFiveDigitCode("${System.nanoTime()}-${UUID.randomUUID()}")
        _myPairCode.value = nextCode
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            runCatching {
                internetRelay.publishPairCode(
                    pairCode = nextCode,
                    deviceId = profile.deviceId,
                    username = profile.username,
                    publicKeyBase64 = profile.publicKeyBase64
                )
            }
        }
        refreshAdvertising()
    }

    suspend fun buildMySignedPairQrUri(): String? {
        val profile = repository.getProfileOnce() ?: return null
        return PairingCodec.encodeCompactPairUri(
            pairCode = _myPairCode.value,
            username = profile.username
        )
    }

    fun syncIdentityNow(profile: LocalProfileEntity) {
        runCatching {
            internetRelay.startIdentityObservation(
                rawUsername = profile.username,
                deviceId = profile.deviceId,
                publicKeyBase64 = profile.publicKeyBase64,
                pairCode = _myPairCode.value
            )
        }
    }

    fun onFcmTokenUpdated(token: String) {
        runCatching {
            internetRelay.updateFcmToken(token)
        }
    }

    fun startIfReady() {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            syncIdentityNow(profile)
            if (isRunning) return@launch
            startMutex.withLock {
                if (isRunning) return@withLock
                val settings = repository.settingsFlow.first()
                startServerAndDiscovery(profile, settings.publicDiscoverable)
            }
        }
    }

    /**
     * Used by the persisted background JobService & BootReceiver so messages and calls arrive
     * even if the user restarted their phone or never reopened the app.
     */
    suspend fun pollBackgroundInboxOnce(): Int {
        val profile = repository.getProfileOnce() ?: return 0
        startIfReady()
        return internetRelay.fetchPendingInboxOnce(profile.deviceId)
    }

    fun refreshAdvertising() {
        scope.launch {
            startMutex.withLock {
                val profile = repository.getProfileOnce() ?: return@withLock
                val settings = repository.settingsFlow.first()
                if (!isRunning) {
                    startServerAndDiscovery(profile, settings.publicDiscoverable)
                } else {
                    syncIdentityNow(profile)
                    unregisterNsd()
                    registerNsdService(profile, settings.publicDiscoverable)
                    sendSingleUdpBeacon(profile, settings.publicDiscoverable)
                }
            }
        }
    }

    /**
     * Called automatically when device internet connectivity returns after being offline.
     * Re-establishes relay inbox, presence watchers, pair code publication, pending message queues,
     * and avatar sync without requiring the user to manually refresh.
     */
    fun onNetworkRestored() {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val settings = repository.settingsFlow.first()
            if (!isRunning) {
                startMutex.withLock {
                    if (!isRunning) {
                        startServerAndDiscovery(profile, settings.publicDiscoverable)
                    }
                }
                return@launch
            }
            runCatching { internetRelay.startInbox(profile.deviceId) }
            runCatching {
                internetRelay.startIdentityObservation(
                    rawUsername = profile.username,
                    deviceId = profile.deviceId,
                    publicKeyBase64 = profile.publicKeyBase64,
                    pairCode = _myPairCode.value
                )
            }
            runCatching { internetRelay.ensureOnlineNow() }
            runCatching {
                internetRelay.publishPairCode(
                    pairCode = _myPairCode.value,
                    deviceId = profile.deviceId,
                    username = profile.username,
                    publicKeyBase64 = profile.publicKeyBase64
                )
            }
            runCatching { startFriendsPresenceSync() }
            runCatching { sendSingleUdpBeacon(profile, settings.publicDiscoverable) }
            runCatching { pingKnownFriends(profile) }
            // Flush any queued chats/files, pending offline pairs, recovery bundles, and avatars
            val friends = repository.getFriendsOnce()
            val onlineIds = (_discoveredPeers.value.keys + rtdbOnlinePeers.keys).toSet()
            friends.forEach { friend ->
                if (friend.friendDeviceId in onlineIds || friend.friendDeviceId == activeOpenChatPeerId) {
                    if (friend.pairingSource == PENDING_OFFLINE_PAIR_SOURCE ||
                        friend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                    ) {
                        sendPairHandshakeToFriend(profile, friend, force = true)
                    }
                    if (friend.friendDeviceId in pendingRecoveryPeers ||
                        friend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                    ) {
                        sendRecoveryBundleToPeer(friend.friendDeviceId)
                    }
                    flushPendingForPeer(friend.friendDeviceId)
                    syncMyAvatarToPeer(friend.friendDeviceId)
                }
            }
        }
    }

    /**
     * Called when MainActivity resumes so real-time database presence immediately flips back
     * to online=true and any pending offline pairings, recoveries, or queued messages flush now.
     */
    fun onAppBackgrounded() {
        isAppInForeground = false
        internetRelay.setForegroundPresence(false)
        OurCallInboxJobService.scheduleAll(context)
        OurCallSyncService.stop(context)
    }

    fun onAppForegrounded() {
        isAppInForeground = true
        internetRelay.setForegroundPresence(true)
        scope.launch {
            val openPeer = activeOpenChatPeerId
            if (!openPeer.isNullOrBlank()) {
                val cleared = repository.markPeerMessagesRead(openPeer)
                if (cleared > 0) {
                    sendChatReadReceipt(openPeer)
                }
            }
            val profile = repository.getProfileOnce() ?: return@launch
            OurCallSyncService.stop(context)
            OurCallInboxJobService.schedulePeriodic(context)
            if (!isRunning) {
                val settings = repository.settingsFlow.first()
                startMutex.withLock {
                    if (!isRunning) {
                        startServerAndDiscovery(profile, settings.publicDiscoverable)
                    }
                }
            }
            syncIdentityNow(profile)
            runCatching { internetRelay.ensureOnlineNow() }
            if (friendsPresenceJob?.isActive != true) {
                runCatching { startFriendsPresenceSync() }
            }
            runCatching { internetRelay.refreshFriendsPresenceNow() }
            runCatching {
                val friends = repository.getFriendsOnce()
                val onlineIds = (_discoveredPeers.value.keys + rtdbOnlinePeers.keys).toSet()
                friends.forEach { friend ->
                    if (friend.friendDeviceId in onlineIds) {
                        if (friend.pairingSource == PENDING_OFFLINE_PAIR_SOURCE ||
                            friend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                        ) {
                            sendPairHandshakeToFriend(profile, friend)
                        }
                        if (friend.friendDeviceId in pendingRecoveryPeers ||
                            friend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                        ) {
                            sendRecoveryBundleToPeer(friend.friendDeviceId)
                        }
                        syncMyAvatarToPeer(friend.friendDeviceId)
                    }
                }
                val pendingPeers = repository.getPeersWithPendingOutgoingMessages()
                pendingPeers.forEach { peerId ->
                    if (peerId in onlineIds) {
                        flushPendingForPeer(peerId)
                    }
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        isRunning = false
        _isLocalActive.value = false
        friendsPresenceJob?.cancel()
        friendsPresenceJob = null
        onlineSyncLoopJob?.cancel()
        onlineSyncLoopJob = null
        rtdbOnlinePeers.clear()
        pendingRecoveryPeers.clear()
        activeRecoveryPushPeers.clear()
        lastPairSyncSentAt.clear()
        p2pDataTransport.stopAll()
        internetRelay.stopAll()
        unregisterNsd()
        stopNsdDiscovery()
        udpListenerJob?.cancel()
        udpBroadcastJob?.cancel()
        try {
            udpSocket?.close()
        } catch (_: Exception) {
        }
        udpSocket = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {
        }
    }

    suspend fun markOfflineAndStop(username: String, deviceId: String) {
        runCatching { internetRelay.markCurrentUserOfflineNow(username, deviceId) }
        stop()
        _discoveredPeers.value = emptyMap()
    }

    suspend fun deleteAccountAndStop(username: String, deviceId: String) {
        runCatching { internetRelay.deleteAccountFromRtdbNow(username, deviceId) }
        stop()
        _discoveredPeers.value = emptyMap()
        _typingPeers.value = emptySet()
    }

    private fun startServerAndDiscovery(profile: LocalProfileEntity, publicDiscoverable: Boolean) {
        try {
            runCatching {
                multicastLock = wifiManager?.createMulticastLock("ourcall_mdns")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }
            val socket = ServerSocket(0)
            serverSocket = socket
            localPort = socket.localPort
            isRunning = true
            _isLocalActive.value = true

            scope.launch {
                while (isRunning && !socket.isClosed) {
                    try {
                        val client = socket.accept()
                        scope.launch { handleIncomingClient(client) }
                    } catch (e: Exception) {
                        if (isRunning) Log.w(TAG, "Socket accept error: ${e.message}")
                    }
                }
            }

            runCatching { registerNsdService(profile, publicDiscoverable) }
            runCatching { startNsdDiscovery(profile) }
            runCatching { startOfflineUdpDiscovery(profile) }
            runCatching { internetRelay.startInbox(profile.deviceId) }
            runCatching {
                internetRelay.startIdentityObservation(
                    rawUsername = profile.username,
                    deviceId = profile.deviceId,
                    publicKeyBase64 = profile.publicKeyBase64,
                    pairCode = _myPairCode.value
                )
            }
            runCatching {
                internetRelay.publishPairCode(
                    pairCode = _myPairCode.value,
                    deviceId = profile.deviceId,
                    username = profile.username,
                    publicKeyBase64 = profile.publicKeyBase64
                )
            }
            runCatching { startFriendsPresenceSync() }
            runCatching { startOnlinePendingSyncLoop() }
            runCatching { pingKnownFriends(profile) }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start local signaling", t)
            AppDiagnosticsLogger.logError("LocalNetwork", "Failed starting LAN signaling server", t)
            _isLocalActive.value = false
        }
    }

    private fun startOnlinePendingSyncLoop() {
        onlineSyncLoopJob?.cancel()
        onlineSyncLoopJob = scope.launch {
            var tick = 0
            while (isRunning) {
                delay(8_000L)
                tick++
                try {
                    val profile = repository.getProfileOnce() ?: continue
                    if (tick % 3 == 0) {
                        runCatching { internetRelay.refreshFriendsPresenceNow() }
                    }
                    val onlineIds = (_discoveredPeers.value.keys + rtdbOnlinePeers.keys).toSet()
                    if (onlineIds.isEmpty()) continue

                    val friends = repository.getFriendsOnce()
                    val myAvatarHash = AvatarStore.getMyAvatarHash(context)
                    friends.forEach { friend ->
                        val peerId = friend.friendDeviceId
                        if (peerId !in onlineIds) return@forEach
                        if (friend.pairingSource == PENDING_OFFLINE_PAIR_SOURCE ||
                            friend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                        ) {
                            sendPairHandshakeToFriend(profile, friend)
                        }
                        if (peerId in pendingRecoveryPeers ||
                            friend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                        ) {
                            sendRecoveryBundleToPeer(peerId)
                        }
                        if (myAvatarHash.isNotBlank() && syncedAvatarHashByPeer[peerId] != myAvatarHash) {
                            syncMyAvatarToPeer(peerId)
                        }
                    }

                    val pendingPeers = repository.getPeersWithPendingOutgoingMessages()
                    pendingPeers.forEach { peerId ->
                        if (peerId in onlineIds) {
                            flushPendingForPeer(peerId)
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private suspend fun sendPairHandshakeToFriend(
        profile: LocalProfileEntity,
        friend: FriendEntity,
        force: Boolean = false
    ): Boolean {
        val now = System.currentTimeMillis()
        val last = lastPairSyncSentAt[friend.friendDeviceId] ?: 0L
        if (!force && now - last < 6_000L) return false
        lastPairSyncSentAt[friend.friendDeviceId] = now

        val settings = repository.settingsFlow.first()
        val repoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
        val target = resolvePeerTarget(friend.friendDeviceId)
        val host = target?.first ?: friend.lastHostAddress.orEmpty().ifBlank { RELAY_HOST }
        val port = target?.second ?: friend.lastPort
        return sendSignedEnvelope(
            host = host,
            port = port,
            type = SignalType.PAIR_HANDSHAKE,
            profile = profile,
            extra = JSONObject().apply {
                put("listenPort", localPort)
                put("targetCode", _discoveredPeers.value[friend.friendDeviceId]?.pairCode.orEmpty())
                put("appVersion", BuildConfig.VERSION_NAME)
                put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
                put("githubRepo", repoSlug)
                put("retryNonce", UUID.randomUUID().toString().take(8))
            },
            targetDeviceId = friend.friendDeviceId,
            preferRelayAlso = true
        )
    }

    private fun sendRecoveryBundleToPeer(peerDeviceId: String) {
        if (!activeRecoveryPushPeers.add(peerDeviceId)) return
        scope.launch {
            try {
                val profile = repository.getProfileOnce() ?: return@launch
                val friend = repository.getFriendByDeviceId(peerDeviceId) ?: return@launch
                if (friend.publicKeyBase64.isBlank()) return@launch
                val rawBundle = repository.buildRecoveryBundleIfMatched(
                    probeDeviceId = peerDeviceId,
                    probeUsername = friend.username,
                    probeNewPublicKey = friend.publicKeyBase64
                ) ?: return@launch
                val target = resolvePeerTarget(peerDeviceId) ?: Triple(RELAY_HOST, 0, friend.publicKeyBase64)
                val encryptedBundle = CryptoManager.encryptForPeer(
                    myPrivateKeyBase64 = profile.privateKeyBase64,
                    peerPublicKeyBase64 = friend.publicKeyBase64,
                    plaintext = rawBundle,
                    aad = "pulsecall-recovery"
                )
                // Delivered strictly phone-to-phone (LAN TCP or WebRTC P2P DataChannel — NEVER Firebase RTDB)
                val sent = sendSignedEnvelope(
                    host = target.first,
                    port = target.second,
                    type = SignalType.RECOVERY_BUNDLE,
                    profile = profile,
                    extra = JSONObject().apply {
                        put("ciphertext", encryptedBundle)
                        put("listenPort", localPort)
                    },
                    targetDeviceId = peerDeviceId,
                    preferRelayAlso = false
                )
                if (sent) {
                    pendingRecoveryPeers.remove(peerDeviceId)
                    if (friend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE) {
                        repository.updateFriendPairingSource(peerDeviceId, "Paired E2EE")
                    }
                    syncMyAvatarToPeer(peerDeviceId, force = true)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Recovery bundle push to $peerDeviceId deferred: ${e.message}")
            } finally {
                activeRecoveryPushPeers.remove(peerDeviceId)
            }
        }
    }

    private fun startFriendsPresenceSync() {
        friendsPresenceJob?.cancel()
        friendsPresenceJob = scope.launch {
            repository.friendsFlow.collect { friends ->
                val pairs = friends.map { it.friendDeviceId to it.username }
                internetRelay.observeFriendsPresence(pairs) { record ->
                    handleFriendDirectoryPresence(record)
                }
            }
        }
    }

    private suspend fun handleFriendDirectoryPresence(record: DirectoryPeerRecord) {
        val matchedById = repository.getFriendByDeviceId(record.deviceId)
        val matchedByUsername = if (matchedById == null && record.username.isNotBlank()) {
            repository.getFriendByUsername(record.username)
        } else {
            null
        }
        val deviceIdChanged = matchedByUsername != null && matchedByUsername.friendDeviceId != record.deviceId
        val existingFriend = if (deviceIdChanged) {
            val oldId = matchedByUsername!!.friendDeviceId
            val migrated = repository.migrateFriendDeviceId(
                oldFriend = matchedByUsername,
                newDeviceId = record.deviceId,
                newUsername = record.username,
                newPublicKeyBase64 = record.publicKeyBase64,
                pairingSource = PENDING_RECOVERY_PAIR_SOURCE
            )
            pendingRecoveryPeers.remove(oldId)
            pendingRecoveryPeers.add(record.deviceId)
            rtdbOnlinePeers.remove(oldId)
            _discoveredPeers.update { it - oldId }
            p2pDataTransport.closePeer(oldId)
            p2pDataTransport.closePeer(record.deviceId)
            migrated
        } else {
            matchedById ?: return
        }
        if (record.lastSeen > 0L) {
            repository.updateFriendLastSeen(record.deviceId, record.lastSeen)
        }

        // Detect when an existing friend reinstalled on the SAME or a NEW deviceId (new identity keypair):
        // update pinned key automatically and schedule mutual re-pair + encrypted recovery bundle.
        val keyChanged = deviceIdChanged || (
            record.publicKeyBase64.isNotBlank() &&
                existingFriend.publicKeyBase64.isNotBlank() &&
                record.publicKeyBase64 != existingFriend.publicKeyBase64
            )
        if (keyChanged && !deviceIdChanged) {
            repository.updateFriendPublicKey(record.deviceId, record.publicKeyBase64)
            repository.updateFriendPairingSource(record.deviceId, PENDING_RECOVERY_PAIR_SOURCE)
            pendingRecoveryPeers.add(record.deviceId)
            p2pDataTransport.closePeer(record.deviceId)
        }

        val updatedFriend = if (keyChanged && !deviceIdChanged) {
            repository.getFriendByDeviceId(record.deviceId) ?: existingFriend
        } else {
            existingFriend
        }

        if (record.online) {
            rtdbOnlinePeers[record.deviceId] = true
            val current = _discoveredPeers.value[record.deviceId]
            val pubKey = record.publicKeyBase64.ifBlank { updatedFriend.publicKeyBase64 }
            val staleLanRoute = current != null &&
                current.hostAddress != RELAY_HOST &&
                (System.currentTimeMillis() - current.lastSeenAt) > 15_000L
            val presenceChanged = current != null && current.presenceState != record.presenceState
            if (current == null || current.hostAddress == RELAY_HOST || staleLanRoute || keyChanged || presenceChanged) {
                recordDiscoveredPeer(
                    deviceId = record.deviceId,
                    username = updatedFriend.username.ifBlank { record.username },
                    publicKey = pubKey,
                    host = if (staleLanRoute || current == null) RELAY_HOST else current.hostAddress,
                    port = if (staleLanRoute || current == null) 0 else current.port,
                    publicDiscoverable = true,
                    pairCode = record.pairCode,
                    presenceState = record.presenceState
                )
            } else {
                syncMyAvatarToPeer(record.deviceId)
            }

            val needsPairSync = updatedFriend.pairingSource == PENDING_OFFLINE_PAIR_SOURCE ||
                updatedFriend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE ||
                keyChanged ||
                record.deviceId in pendingRecoveryPeers
            if (needsPairSync) {
                val myProfile = repository.getProfileOnce()
                if (myProfile != null) {
                    sendPairHandshakeToFriend(myProfile, updatedFriend, force = true)
                }
            }

            val needsRecovery = record.deviceId in pendingRecoveryPeers ||
                updatedFriend.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
            if (needsRecovery) {
                scope.launch {
                    delay(1_200L)
                    sendRecoveryBundleToPeer(record.deviceId)
                }
            }

            val hasPendingMessages = repository.getPendingOutgoingMessagesForPeer(record.deviceId).isNotEmpty()
            if ((activeOpenChatPeerId == record.deviceId || hasPendingMessages || needsRecovery) &&
                (current == null || current.hostAddress == RELAY_HOST || keyChanged)
            ) {
                p2pDataTransport.ensureConnectedAsync(record.deviceId)
            }
            if (hasPendingMessages) {
                flushPendingForPeer(record.deviceId)
            }
        } else {
            rtdbOnlinePeers.remove(record.deviceId)
            p2pDataTransport.closePeer(record.deviceId)
            _discoveredPeers.update { current ->
                val existing = current[record.deviceId]
                if (existing != null && existing.hostAddress == RELAY_HOST) {
                    current - record.deviceId
                } else {
                    current
                }
            }
        }
    }

    // =========================================================================
    // 100% OFFLINE SAME-NETWORK UDP BROADCAST DISCOVERY (ZERO INTERNET REQUIRED)
    // =========================================================================

    private fun startOfflineUdpDiscovery(myProfile: LocalProfileEntity) {
        udpListenerJob?.cancel()
        udpBroadcastJob?.cancel()

        udpListenerJob = scope.launch {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(UDP_DISCOVERY_PORT))
                }
                udpSocket = sock
                val buffer = ByteArray(4096)
                while (isRunning && !sock.isClosed) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        sock.receive(packet)
                        val senderIp = packet.address?.hostAddress ?: continue
                        val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        handleIncomingUdpBeacon(raw, senderIp)
                    } catch (e: Exception) {
                        if (isRunning) delay(300L)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "UDP discovery listener bind failed: ${e.message}")
            }
        }

        udpBroadcastJob = scope.launch {
            var tick = 0
            while (isRunning) {
                try {
                    val latestProfile = repository.getProfileOnce() ?: myProfile
                    val settings = repository.settingsFlow.first()
                    sendSingleUdpBeacon(latestProfile, settings.publicDiscoverable)
                    tick++

                    // Prune stale LAN peers that haven't been heard from in 32s (keep friends confirmed online via RTDB)
                    val now = System.currentTimeMillis()
                    _discoveredPeers.update { current ->
                        current.filterValues { peer ->
                            rtdbOnlinePeers[peer.deviceId] == true ||
                                (now - peer.lastSeenAt <= PEER_STALE_TIMEOUT_MS)
                        }
                    }

                    // Prune seen envelope deduplication cache
                    if (seenEnvelopeSignatures.size > 400) {
                        seenEnvelopeSignatures.entries.removeIf { now - it.value > 120_000L }
                    }

                    // Auto-sync any pending offline messages/media/missed-calls to peers currently online
                    val onlinePeers = _discoveredPeers.value
                    if (onlinePeers.isNotEmpty()) {
                        val pendingPeerIds = repository.getPeersWithPendingOutgoingMessages()
                        pendingPeerIds.forEach { peerId ->
                            if (onlinePeers.containsKey(peerId)) {
                                flushPendingForPeer(peerId)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                delay(2500L)
            }
        }
    }

    private suspend fun sendSingleUdpBeacon(profile: LocalProfileEntity, publicDiscoverable: Boolean) {
        if (localPort <= 0) return
        try {
            val pairCode = _myPairCode.value
            val repoSlug = repository.settingsFlow.first().githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
            val canonical = "OURCALL_BEACON|${profile.deviceId}|${profile.username}|$localPort|$publicDiscoverable|$pairCode"
            val sig = CryptoManager.signPayload(profile.privateKeyBase64, canonical)
            val json = JSONObject().apply {
                put("v", 1)
                put("deviceId", profile.deviceId)
                put("username", profile.username)
                put("publicKey", profile.publicKeyBase64)
                put("tcpPort", localPort)
                put("publicDiscoverable", publicDiscoverable)
                put("pairCode", pairCode)
                put("appVersion", BuildConfig.VERSION_NAME)
                put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
                put("githubRepo", repoSlug)
                put("sig", sig)
            }.toString()
            val bytes = json.toByteArray(Charsets.UTF_8)
            val targets = PairingCodec.getAllBroadcastAddresses()
            DatagramSocket().use { sender ->
                sender.broadcast = true
                targets.forEach { addr ->
                    runCatching {
                        sender.send(DatagramPacket(bytes, bytes.size, addr, UDP_DISCOVERY_PORT))
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun handleIncomingUdpBeacon(raw: String, remoteIp: String) {
        try {
            val obj = JSONObject(raw)
            if (obj.optInt("v", 0) != 1) return
            val senderDeviceId = obj.getString("deviceId")
            val myProfile = repository.getProfileOnce() ?: return
            if (senderDeviceId == myProfile.deviceId) return

            val senderUsername = obj.getString("username")
            val senderPublicKey = obj.getString("publicKey")
            val senderTcpPort = obj.getInt("tcpPort")
            val peerPublic = obj.optBoolean("publicDiscoverable", true)
            val peerCode = obj.optString("pairCode", "")
            val peerAppVersion = obj.optString("appVersion", "")
            val peerAppVersionCode = obj.optInt("appVersionCode", 0)
            val peerGithubRepo = obj.optString("githubRepo", "")
            val sig = obj.getString("sig")

            val canonical = "OURCALL_BEACON|$senderDeviceId|$senderUsername|$senderTcpPort|$peerPublic|$peerCode"
            if (!CryptoManager.verifySignature(senderPublicKey, canonical, sig)) return

            val existingFriend = repository.getFriendByDeviceId(senderDeviceId)
            if (existingFriend != null && senderTcpPort > 0) {
                repository.updateFriendEndpoint(senderDeviceId, remoteIp, senderTcpPort)
            }
            if (peerPublic || existingFriend != null) {
                recordDiscoveredPeer(
                    deviceId = senderDeviceId,
                    username = senderUsername,
                    publicKey = senderPublicKey,
                    host = remoteIp,
                    port = senderTcpPort,
                    publicDiscoverable = peerPublic,
                    pairCode = peerCode,
                    appVersion = peerAppVersion,
                    appVersionCode = peerAppVersionCode,
                    githubRepoSlug = peerGithubRepo
                )
            }
        } catch (_: Exception) {
        }
    }

    // =========================================================================
    // mDNS / NSD SERVICE REGISTRATION & DISCOVERY
    // =========================================================================

    private fun registerNsdService(profile: LocalProfileEntity, publicDiscoverable: Boolean) {
        val manager = nsdManager ?: return
        val deviceHash = CryptoManager.hashDeviceId(profile.deviceId)
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "OurCall_${deviceHash.take(10)}"
            serviceType = SERVICE_TYPE
            port = localPort
            setAttribute("h", deviceHash)
            setAttribute("p", if (publicDiscoverable) "1" else "0")
            setAttribute("c", _myPairCode.value)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        try {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    private fun unregisterNsd() {
        val manager = nsdManager ?: return
        registrationListener?.let {
            try {
                manager.unregisterService(it)
            } catch (_: Exception) {
            }
        }
        registrationListener = null
    }

    private fun startNsdDiscovery(myProfile: LocalProfileEntity) {
        val manager = nsdManager ?: return
        val myHash = CryptoManager.hashDeviceId(myProfile.deviceId)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceName == registeredServiceName) return
                if (service.serviceName.endsWith(myHash.take(10))) return
                resolveServiceCompat(manager, service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val lostPrefix = service.serviceName
                    .removePrefix("OurCall_")
                    .removePrefix("PulseCall_")
                _discoveredPeers.update { current ->
                    current.filterValues { !CryptoManager.hashDeviceId(it.deviceId).startsWith(lostPrefix) }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveServiceCompat(manager: NsdManager, service: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                manager.registerServiceInfoCallback(
                    service,
                    resolveExecutor,
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                        override fun onServiceUpdated(info: NsdServiceInfo) {
                            val host = info.hostAddresses.firstOrNull()?.hostAddress ?: return
                            if (info.port > 0) onResolvedHost(host, info.port)
                            try {
                                manager.unregisterServiceInfoCallback(this)
                            } catch (_: Exception) {
                            }
                        }
                        override fun onServiceLost() {}
                        override fun onServiceInfoCallbackUnregistered() {}
                    }
                )
            } catch (_: Exception) {
            }
        } else {
            try {
                manager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        if (info.port > 0) onResolvedHost(host, info.port)
                    }
                })
            } catch (_: Exception) {
            }
        }
    }

    private fun stopNsdDiscovery() {
        val manager = nsdManager ?: return
        discoveryListener?.let {
            try {
                manager.stopServiceDiscovery(it)
            } catch (_: Exception) {
            }
        }
        discoveryListener = null
    }

    private fun onResolvedHost(host: String, port: Int) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val settings = repository.settingsFlow.first()
            val repoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
            sendSignedEnvelope(
                host = host,
                port = port,
                type = SignalType.HELLO,
                profile = profile,
                extra = JSONObject().apply {
                    put("listenPort", localPort)
                    put("publicDiscoverable", settings.publicDiscoverable)
                    put("pairCode", _myPairCode.value)
                    put("appVersion", BuildConfig.VERSION_NAME)
                    put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
                    put("githubRepo", repoSlug)
                }
            )
            sendSignedEnvelope(
                host = host,
                port = port,
                type = SignalType.RECOVERY_PROBE,
                profile = profile,
                extra = JSONObject().apply { put("listenPort", localPort) }
            )
        }
    }

    private fun pingKnownFriends(profile: LocalProfileEntity) {
        scope.launch {
            val friends = repository.getFriendsOnce()
            val settings = repository.settingsFlow.first()
            val repoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
            friends.forEach { friend ->
                val host = friend.lastHostAddress.orEmpty()
                val port = friend.lastPort
                // Send HELLO only over direct LAN — cross-network online status comes from /usernames presence
                if (host.isNotBlank() && host != RELAY_HOST && port > 0) {
                    sendSignedEnvelope(
                        host = host,
                        port = port,
                        type = SignalType.HELLO,
                        profile = profile,
                        extra = JSONObject().apply {
                            put("listenPort", localPort)
                            put("publicDiscoverable", settings.publicDiscoverable)
                            put("pairCode", _myPairCode.value)
                            put("appVersion", BuildConfig.VERSION_NAME)
                            put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
                            put("githubRepo", repoSlug)
                            put("avatarHash", AvatarStore.getMyAvatarHash(context))
                        },
                        targetDeviceId = friend.friendDeviceId,
                        preferRelayAlso = false
                    )
                }
            }
        }
    }

    // =========================================================================
    // MUTUAL 5-DIGIT CODE & QR PAIRING
    // =========================================================================

    fun pairByFiveDigitCode(code: String) {
        pairByCodeOrUsername(code)
    }

    /**
     * Pairs from a compact OurCall QR code (`ourcall://p/<5-digit-code>/<username>`).
     * Tries the active 5-digit code first (LAN or RTDB), and seamlessly falls back to the
     * permanent @username if the friend rotated their code or is currently offline.
     */
    fun pairByCompactQr(pairCode: String, fallbackUsername: String?) {
        val cleanCode = pairCode.trim()
        val cleanUser = fallbackUsername?.trim()?.removePrefix("@").orEmpty()
        if (cleanCode.isEmpty() && cleanUser.isEmpty()) return

        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val settings = repository.settingsFlow.first()
            val repoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }

            if (InternetSignalingRelay.isValidPairCode(cleanCode)) {
                if (cleanCode == _myPairCode.value) {
                    _toastEvents.tryEmit("That is your own QR code.")
                    return@launch
                }
                val lanMatch = _discoveredPeers.value.values.firstOrNull { it.pairCode == cleanCode }
                val rtdbMatch = if (lanMatch == null) {
                    internetRelay.lookupPeerByPairCode(cleanCode)
                } else null

                val targetDeviceId = lanMatch?.deviceId ?: rtdbMatch?.deviceId.orEmpty()
                val targetUsername = lanMatch?.username ?: rtdbMatch?.username.orEmpty()
                val targetPubKey = lanMatch?.publicKeyBase64 ?: rtdbMatch?.publicKeyBase64.orEmpty()
                val targetHost = lanMatch?.hostAddress ?: RELAY_HOST
                val targetPort = lanMatch?.port ?: 0

                if (targetDeviceId.isNotBlank() && targetUsername.isNotBlank()) {
                    if (targetDeviceId == profile.deviceId) {
                        _toastEvents.tryEmit("That is your own QR code.")
                        return@launch
                    }
                    completeMutualPairing(
                        profile = profile,
                        repoSlug = repoSlug,
                        targetDeviceId = targetDeviceId,
                        targetUsername = targetUsername,
                        targetPublicKey = targetPubKey,
                        targetHost = targetHost,
                        targetPort = targetPort,
                        pairCode = cleanCode,
                        pairingSource = "QR scanned by you",
                        peerCurrentlyOnline = true,
                        peerLastSeen = System.currentTimeMillis()
                    )
                    return@launch
                }
            }

            if (cleanUser.isNotBlank()) {
                pairByCodeOrUsername("@$cleanUser")
            } else {
                _toastEvents.tryEmit("No active device found for this QR code.")
            }
        }
    }

    fun pairByCodeOrUsername(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val settings = repository.settingsFlow.first()
            val repoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }

            if (InternetSignalingRelay.isValidPairCode(trimmed)) {
                if (trimmed == _myPairCode.value) {
                    _toastEvents.tryEmit("That is your own 5-digit pair code.")
                    return@launch
                }
                val lanMatch = _discoveredPeers.value.values.firstOrNull { it.pairCode == trimmed }
                val rtdbMatch = if (lanMatch == null) {
                    internetRelay.lookupPeerByPairCode(trimmed)
                } else null

                val targetDeviceId = lanMatch?.deviceId ?: rtdbMatch?.deviceId.orEmpty()
                val targetUsername = lanMatch?.username ?: rtdbMatch?.username.orEmpty()
                val targetPubKey = lanMatch?.publicKeyBase64 ?: rtdbMatch?.publicKeyBase64.orEmpty()
                val targetHost = lanMatch?.hostAddress ?: RELAY_HOST
                val targetPort = lanMatch?.port ?: 0

                if (targetDeviceId.isBlank() || targetUsername.isBlank()) {
                    _toastEvents.tryEmit("No active device found with code $trimmed. Ask them to open OurCall or pair by their @username.")
                    return@launch
                }
                if (targetDeviceId == profile.deviceId) {
                    _toastEvents.tryEmit("That is your own device code.")
                    return@launch
                }

                completeMutualPairing(
                    profile = profile,
                    repoSlug = repoSlug,
                    targetDeviceId = targetDeviceId,
                    targetUsername = targetUsername,
                    targetPublicKey = targetPubKey,
                    targetHost = targetHost,
                    targetPort = targetPort,
                    pairCode = trimmed,
                    pairingSource = "Code paired by you",
                    peerCurrentlyOnline = true,
                    peerLastSeen = System.currentTimeMillis()
                )
                return@launch
            }

            val cleanUsername = trimmed.removePrefix("@").trim()
            if (!InternetSignalingRelay.isValidUsernameKey(cleanUsername)) {
                _toastEvents.tryEmit("Enter a valid 5-digit code or @username (3–24 letters, numbers, or _).")
                return@launch
            }
            if (cleanUsername.equals(profile.username, ignoreCase = true)) {
                _toastEvents.tryEmit("That is your own username.")
                return@launch
            }

            val lanMatch = _discoveredPeers.value.values.firstOrNull {
                it.username.equals(cleanUsername, ignoreCase = true)
            }
            val rtdbMatch = internetRelay.lookupPeerByUsername(cleanUsername)

            val targetDeviceId = lanMatch?.deviceId ?: rtdbMatch?.deviceId.orEmpty()
            val targetUsername = rtdbMatch?.username?.takeIf { it.isNotBlank() }
                ?: lanMatch?.username.orEmpty()
            val targetPubKey = lanMatch?.publicKeyBase64?.takeIf { it.isNotBlank() }
                ?: rtdbMatch?.publicKeyBase64.orEmpty()
            val targetHost = lanMatch?.hostAddress ?: RELAY_HOST
            val targetPort = lanMatch?.port ?: 0
            val peerOnline = lanMatch != null || (rtdbMatch?.online == true)
            val peerLastSeen = rtdbMatch?.lastSeen ?: System.currentTimeMillis()

            if (targetDeviceId.isBlank() || targetUsername.isBlank()) {
                _toastEvents.tryEmit("User @$cleanUsername was not found. Check spelling or ask them to open OurCall once.")
                return@launch
            }
            if (targetDeviceId == profile.deviceId) {
                _toastEvents.tryEmit("That is your own device.")
                return@launch
            }

            completeMutualPairing(
                profile = profile,
                repoSlug = repoSlug,
                targetDeviceId = targetDeviceId,
                targetUsername = targetUsername,
                targetPublicKey = targetPubKey,
                targetHost = targetHost,
                targetPort = targetPort,
                pairCode = rtdbMatch?.pairCode.orEmpty(),
                pairingSource = "Paired via @username",
                peerCurrentlyOnline = peerOnline,
                peerLastSeen = peerLastSeen
            )
        }
    }

    fun pairBySignedPayload(payload: PairingPayload) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            if (payload.deviceId == profile.deviceId) {
                _toastEvents.tryEmit("That is your own device QR code.")
                return@launch
            }
            val liveMatch = _discoveredPeers.value[payload.deviceId]
            val targetHost = liveMatch?.hostAddress?.takeIf { it.isNotBlank() } ?: payload.hostAddress
            val targetPort = liveMatch?.port?.takeIf { it > 0 } ?: payload.port

            val settings = repository.settingsFlow.first()
            val repoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }

            completeMutualPairing(
                profile = profile,
                repoSlug = repoSlug,
                targetDeviceId = payload.deviceId,
                targetUsername = payload.username,
                targetPublicKey = payload.publicKeyBase64,
                targetHost = targetHost,
                targetPort = targetPort,
                pairCode = payload.pairCode,
                pairingSource = "Scanned by you",
                peerCurrentlyOnline = liveMatch != null,
                peerLastSeen = System.currentTimeMillis()
            )
        }
    }

    private suspend fun completeMutualPairing(
        profile: LocalProfileEntity,
        repoSlug: String,
        targetDeviceId: String,
        targetUsername: String,
        targetPublicKey: String,
        targetHost: String,
        targetPort: Int,
        pairCode: String,
        pairingSource: String,
        peerCurrentlyOnline: Boolean,
        peerLastSeen: Long
    ) {
        ackedPairPeers.remove(targetDeviceId)

        val storedSource = if (peerCurrentlyOnline) pairingSource else PENDING_OFFLINE_PAIR_SOURCE
        repository.upsertFriend(
            friendDeviceId = targetDeviceId,
            username = targetUsername,
            peerPublicKeyBase64 = targetPublicKey,
            hostAddress = targetHost,
            port = targetPort,
            pairingSource = storedSource
        )
        if (peerLastSeen > 0L) {
            repository.updateFriendLastSeen(targetDeviceId, peerLastSeen)
        }
        if (peerCurrentlyOnline) {
            rtdbOnlinePeers[targetDeviceId] = true
            recordDiscoveredPeer(
                deviceId = targetDeviceId,
                username = targetUsername,
                publicKey = targetPublicKey,
                host = targetHost,
                port = targetPort,
                publicDiscoverable = true,
                pairCode = pairCode
            )
        }

        val handshakeExtra = JSONObject().apply {
            put("listenPort", localPort)
            put("targetCode", pairCode)
            put("appVersion", BuildConfig.VERSION_NAME)
            put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
            put("githubRepo", repoSlug)
        }

        val delivered = if (peerCurrentlyOnline) {
            sendSignedEnvelope(
                host = targetHost,
                port = targetPort,
                type = SignalType.PAIR_HANDSHAKE,
                profile = profile,
                extra = handshakeExtra,
                targetDeviceId = targetDeviceId,
                preferRelayAlso = true
            )
        } else {
            // Peer is currently offline — skip sending an ephemeral 12s inbox packet that would expire;
            // handleFriendDirectoryPresence will automatically send PAIR_HANDSHAKE the instant they come online.
            false
        }

        if (!peerCurrentlyOnline) {
            _toastEvents.tryEmit("Added @$targetUsername — waiting for them to come online to sync both devices.")
        } else if (delivered) {
            _toastEvents.tryEmit("Paired with @$targetUsername! Syncing both devices…")
        } else {
            repository.updateFriendPairingSource(targetDeviceId, PENDING_OFFLINE_PAIR_SOURCE)
            _toastEvents.tryEmit("Added @$targetUsername — will finish syncing when connected.")
        }

        if (peerCurrentlyOnline) {
            // Safety retry after 3.5s if the remote device hasn't ACKed yet (covers brief auth/network warm-up)
            scope.launch {
                delay(3_500L)
                if (targetDeviceId !in ackedPairPeers) {
                    val retried = sendSignedEnvelope(
                        host = targetHost,
                        port = targetPort,
                        type = SignalType.PAIR_HANDSHAKE,
                        profile = profile,
                        extra = JSONObject(handshakeExtra.toString()).apply {
                            put("retryNonce", UUID.randomUUID().toString().take(8))
                        },
                        targetDeviceId = targetDeviceId,
                        preferRelayAlso = true
                    )
                    if (!retried) {
                        repository.updateFriendPairingSource(targetDeviceId, PENDING_OFFLINE_PAIR_SOURCE)
                    }
                }
            }
        }
    }

    // =========================================================================
    // MULTI-USER CALL ROOMS (LAN LOBBY WITH INSTANT ROOM CODE + ROOM QR)
    // =========================================================================

    fun createRoom() {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val code = PairingCodec.generateFiveDigitCode("room-${System.nanoTime()}")
            val localIp = PairingCodec.getLocalIpv4Address()
            val port = localPort.takeIf { it > 0 } ?: 41414
            val qrUri = PairingCodec.encodeCompactRoomUri(code)
            val me = RoomParticipant(
                deviceId = profile.deviceId,
                username = profile.username,
                publicKeyBase64 = profile.publicKeyBase64,
                hostAddress = localIp,
                port = port
            )
            _activeRoom.value = ActiveRoomLobby(
                roomCode = code,
                hostDeviceId = profile.deviceId,
                hostUsername = profile.username,
                participants = listOf(me),
                roomQrUri = qrUri
            )
            internetRelay.subscribeRoom(code)
            _toastEvents.tryEmit("Room $code created — share code or tap QR to enlarge")
        }
    }

    fun joinRoom(roomCode: String) {
        val clean = roomCode.trim()
        if (clean.length < 4) {
            _toastEvents.tryEmit("Enter a valid Room Code")
            return
        }
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val localIp = PairingCodec.getLocalIpv4Address()
            val port = localPort.takeIf { it > 0 } ?: 41414
            val qrUri = PairingCodec.encodeCompactRoomUri(clean)
            val me = RoomParticipant(
                deviceId = profile.deviceId,
                username = profile.username,
                publicKeyBase64 = profile.publicKeyBase64,
                hostAddress = localIp,
                port = port
            )
            _activeRoom.value = ActiveRoomLobby(
                roomCode = clean,
                hostDeviceId = "",
                hostUsername = "Room $clean",
                participants = listOf(me),
                roomQrUri = qrUri
            )
            internetRelay.subscribeRoom(clean)
            val joinExtra = JSONObject().apply {
                put("roomCode", clean)
                put("listenPort", localPort)
            }
            val targets = collectReachableEndpoints()
            targets.forEach { (host, targetPort) ->
                sendSignedEnvelope(
                    host = host,
                    port = targetPort,
                    type = SignalType.ROOM_JOIN,
                    profile = profile,
                    extra = joinExtra
                )
            }
            publishRoomEnvelope(clean, SignalType.ROOM_JOIN, profile, joinExtra)
            _toastEvents.tryEmit("Joined Room $clean — discovering live participants…")
        }
    }

    fun joinRoomByQrPayload(payload: RoomQrPayload) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val localIp = PairingCodec.getLocalIpv4Address()
            val port = localPort.takeIf { it > 0 } ?: 41414
            val me = RoomParticipant(
                deviceId = profile.deviceId,
                username = profile.username,
                publicKeyBase64 = profile.publicKeyBase64,
                hostAddress = localIp,
                port = port
            )
            val hostParticipant = if (payload.hostDeviceId != profile.deviceId) {
                repository.upsertFriend(
                    friendDeviceId = payload.hostDeviceId,
                    username = payload.hostUsername,
                    peerPublicKeyBase64 = payload.hostPublicKeyBase64,
                    hostAddress = payload.hostAddress,
                    port = payload.hostPort,
                    pairingSource = "Joined Room"
                )
                RoomParticipant(
                    deviceId = payload.hostDeviceId,
                    username = payload.hostUsername,
                    publicKeyBase64 = payload.hostPublicKeyBase64,
                    hostAddress = payload.hostAddress,
                    port = payload.hostPort
                )
            } else null

            val qrUri = PairingCodec.encodeCompactRoomUri(payload.roomCode)
            _activeRoom.value = ActiveRoomLobby(
                roomCode = payload.roomCode,
                hostDeviceId = payload.hostDeviceId,
                hostUsername = payload.hostUsername,
                participants = listOfNotNull(me, hostParticipant),
                roomQrUri = qrUri
            )
            internetRelay.subscribeRoom(payload.roomCode)
            if (payload.hostDeviceId != profile.deviceId) {
                val joinExtra = JSONObject().apply {
                    put("roomCode", payload.roomCode)
                    put("listenPort", localPort)
                }
                sendSignedEnvelope(
                    host = payload.hostAddress,
                    port = payload.hostPort,
                    type = SignalType.ROOM_JOIN,
                    profile = profile,
                    extra = joinExtra,
                    targetDeviceId = payload.hostDeviceId,
                    preferRelayAlso = true
                )
                publishRoomEnvelope(payload.roomCode, SignalType.ROOM_JOIN, profile, joinExtra)
            }
            _toastEvents.tryEmit("Joined Room ${payload.roomCode} via QR!")
        }
    }

    fun leaveRoom() {
        val current = _activeRoom.value ?: return
        _activeRoom.value = null
        internetRelay.unsubscribeRoom()
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val leaveExtra = JSONObject().apply { put("roomCode", current.roomCode) }
            current.participants
                .filter { it.deviceId != profile.deviceId }
                .forEach { p ->
                    sendSignedEnvelope(
                        host = p.hostAddress,
                        port = p.port,
                        type = SignalType.ROOM_LEAVE,
                        profile = profile,
                        extra = leaveExtra,
                        targetDeviceId = p.deviceId
                    )
                }
            publishRoomEnvelope(current.roomCode, SignalType.ROOM_LEAVE, profile, leaveExtra)
        }
    }

    private suspend fun collectReachableEndpoints(): List<Pair<String, Int>> {
        val map = linkedMapOf<String, Pair<String, Int>>()
        _discoveredPeers.value.values.forEach { map[it.deviceId] = it.hostAddress to it.port }
        repository.getFriendsOnce().forEach { f ->
            if (!f.lastHostAddress.isNullOrBlank() && f.lastPort > 0 && f.friendDeviceId !in map) {
                map[f.friendDeviceId] = f.lastHostAddress to f.lastPort
            }
        }
        return map.values.toList()
    }

    // =========================================================================
    // P2P CHAT: TYPING, TEXT, VOICE NOTES, MEDIA & CHUNKED FILE TRANSFERS
    // =========================================================================

    private suspend fun resolvePeerTarget(peerDeviceId: String): Triple<String, Int, String>? {
        val friend = repository.getFriendByDeviceId(peerDeviceId)
        val live = _discoveredPeers.value[peerDeviceId]
        val pubKey = friend?.publicKeyBase64?.takeIf { it.isNotBlank() } ?: live?.publicKeyBase64.orEmpty()
        if (live != null && (live.port > 0 || live.hostAddress == RELAY_HOST)) {
            return Triple(live.hostAddress, live.port, pubKey)
        }
        if (friend != null && !friend.lastHostAddress.isNullOrBlank() && (friend.lastPort > 0 || friend.lastHostAddress == RELAY_HOST)) {
            return Triple(friend.lastHostAddress, friend.lastPort, pubKey)
        }
        if (friend != null) {
            return Triple(RELAY_HOST, 0, pubKey)
        }
        return null
    }

    fun sendTypingStatus(peerDeviceId: String, isTyping: Boolean) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val (host, port, peerPubKey) = resolvePeerTarget(peerDeviceId) ?: return@launch
            sendPrivateOrSigned(
                host = host,
                port = port,
                targetDeviceId = peerDeviceId,
                targetPublicKey = peerPubKey,
                type = SignalType.TYPING_STATUS,
                profile = profile,
                extra = JSONObject().apply { put("typing", isTyping) }
            )
        }
    }

    fun sendChatReadReceipt(peerDeviceId: String, upToCreatedAt: Long = System.currentTimeMillis()) {
        scope.launch {
            sendChatReadReceiptNow(peerDeviceId, upToCreatedAt)
        }
    }

    suspend fun sendChatReadReceiptNow(peerDeviceId: String, upToCreatedAt: Long = System.currentTimeMillis()) {
        val profile = repository.getProfileOnce() ?: return
        val resolved = resolvePeerTarget(peerDeviceId)
        val peerPubKey = resolved?.third ?: repository.getFriendByDeviceId(peerDeviceId)?.publicKeyBase64.orEmpty()
        if (peerPubKey.isBlank()) return
        sendPrivateOrSigned(
            host = resolved?.first ?: RELAY_HOST,
            port = resolved?.second ?: 0,
            targetDeviceId = peerDeviceId,
            targetPublicKey = peerPubKey,
            type = SignalType.CHAT_READ,
            profile = profile,
            extra = JSONObject().apply { put("upToCreatedAt", upToCreatedAt) }
        )
    }

    fun sendMessageReaction(peerDeviceId: String, messageId: String, emoji: String) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val resolved = resolvePeerTarget(peerDeviceId)
            val peerPubKey = resolved?.third ?: repository.getFriendByDeviceId(peerDeviceId)?.publicKeyBase64.orEmpty()
            if (peerPubKey.isBlank()) return@launch
            sendPrivateOrSigned(
                host = resolved?.first ?: RELAY_HOST,
                port = resolved?.second ?: 0,
                targetDeviceId = peerDeviceId,
                targetPublicKey = peerPubKey,
                type = SignalType.CHAT_REACTION,
                profile = profile,
                extra = JSONObject().apply {
                    put("messageId", messageId)
                    put("emoji", emoji)
                }
            )
        }
    }

    fun sendChatText(
        peerDeviceId: String,
        text: String,
        replyToMessageId: String? = null,
        replyToSender: String? = null,
        replyToPreview: String? = null
    ) {
        if (text.trim().isEmpty()) return
        scope.launch {
            sendChatTextNow(
                peerDeviceId = peerDeviceId,
                text = text,
                replyToMessageId = replyToMessageId,
                replyToSender = replyToSender,
                replyToPreview = replyToPreview
            )
        }
    }

    suspend fun sendChatTextNow(
        peerDeviceId: String,
        text: String,
        replyToMessageId: String? = null,
        replyToSender: String? = null,
        replyToPreview: String? = null
    ): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val profile = repository.getProfileOnce() ?: return false
        val msgId = UUID.randomUUID().toString()
        val createdAt = System.currentTimeMillis()
        val safeReplyId = replyToMessageId?.takeIf { it.isNotBlank() }
        val safeReplySender = if (safeReplyId != null) replyToSender?.takeIf { it.isNotBlank() } else null
        val safeReplyPreview = if (safeReplyId != null) replyToPreview?.takeIf { it.isNotBlank() } else null
        val entity = ChatMessageEntity(
            messageId = msgId,
            peerDeviceId = peerDeviceId,
            senderDeviceId = profile.deviceId,
            isOutgoing = true,
            messageType = ChatMessageType.TEXT.name,
            textContent = trimmed,
            deliveryStatus = ChatDeliveryStatus.SENDING.name,
            isUnread = false,
            createdAt = createdAt,
            replyToMessageId = safeReplyId,
            replyToSender = safeReplySender,
            replyToPreview = safeReplyPreview
        )
        repository.saveChatMessage(entity)

        val resolved = resolvePeerTarget(peerDeviceId)
        val friendKey = resolved?.third ?: repository.getFriendByDeviceId(peerDeviceId)?.publicKeyBase64.orEmpty()
        val targetHost = resolved?.first ?: RELAY_HOST
        val targetPort = resolved?.second ?: 0

        val sent = sendPrivateOrSigned(
            host = targetHost,
            port = targetPort,
            targetDeviceId = peerDeviceId,
            targetPublicKey = friendKey,
            type = SignalType.CHAT_TEXT,
            profile = profile,
            extra = JSONObject().apply {
                put("messageId", msgId)
                put("text", trimmed)
                put("createdAt", createdAt)
                put("listenPort", localPort)
                if (safeReplyId != null) {
                    val wireSender = if (safeReplySender == "You") profile.username else safeReplySender.orEmpty()
                    put("replyToMessageId", safeReplyId)
                    put("replyToSender", wireSender)
                    put("replyToPreview", safeReplyPreview.orEmpty())
                }
            }
        )
        repository.updateChatDeliveryStatus(
            msgId,
            if (sent) ChatDeliveryStatus.SENT else ChatDeliveryStatus.WAITING_FOR_ONLINE
        )
        return sent
    }

    fun sendChatLocation(
        peerDeviceId: String,
        messageId: String,
        messageType: ChatMessageType,
        locationJson: String,
        createdAt: Long,
        isLiveUpdate: Boolean
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val resolved = resolvePeerTarget(peerDeviceId)
            val friendKey = resolved?.third ?: repository.getFriendByDeviceId(peerDeviceId)?.publicKeyBase64.orEmpty()
            val targetHost = resolved?.first ?: RELAY_HOST
            val targetPort = resolved?.second ?: 0

            val sent = sendPrivateOrSigned(
                host = targetHost,
                port = targetPort,
                targetDeviceId = peerDeviceId,
                targetPublicKey = friendKey,
                type = if (isLiveUpdate) SignalType.LIVE_LOCATION_UPDATE else SignalType.CHAT_LOCATION,
                profile = profile,
                extra = JSONObject().apply {
                    put("messageId", messageId)
                    put("messageType", messageType.name)
                    put("locationJson", locationJson)
                    put("createdAt", createdAt)
                    put("listenPort", localPort)
                }
            )
            if (!isLiveUpdate) {
                repository.updateChatDeliveryStatus(
                    messageId,
                    if (sent) ChatDeliveryStatus.SENT else ChatDeliveryStatus.WAITING_FOR_ONLINE
                )
            }
        }
    }

    fun sendChatMedia(
        peerDeviceId: String,
        file: File,
        messageType: ChatMessageType,
        mimeType: String,
        caption: String = "",
        isViewOnce: Boolean = false,
        durationSeconds: Long = 0L,
        viewOnceDurationSeconds: Long = 0L,
        isVoiceNote: Boolean = (messageType == ChatMessageType.VOICE_NOTE)
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val msgId = UUID.randomUUID().toString()
            // Encrypt freshly captured camera/voice files in place before persisting
            ChatMediaStorage.ensureEncryptedAtRest(context, file)
            val totalBytes = ChatMediaStorage.getPlaintextSize(file).coerceAtLeast(1L)
            val sanitizedTimer = if (isViewOnce && viewOnceDurationSeconds > 0L) {
                viewOnceDurationSeconds.coerceAtLeast(2L)
            } else {
                0L
            }
            val isOnline = _discoveredPeers.value.containsKey(peerDeviceId)
            val entity = ChatMessageEntity(
                messageId = msgId,
                peerDeviceId = peerDeviceId,
                senderDeviceId = profile.deviceId,
                isOutgoing = true,
                messageType = messageType.name,
                textContent = caption,
                mediaPath = file.absolutePath,
                mediaMime = mimeType,
                fileName = file.name,
                fileSizeBytes = totalBytes,
                durationSeconds = durationSeconds,
                isViewOnce = isViewOnce,
                deliveryStatus = if (isOnline) ChatDeliveryStatus.SENDING.name else ChatDeliveryStatus.WAITING_FOR_ONLINE.name,
                isUnread = false,
                createdAt = System.currentTimeMillis(),
                isVoiceNote = isVoiceNote,
                viewOnceDurationSeconds = sanitizedTimer
            )
            repository.saveChatMessage(entity)

            val target = resolvePeerTarget(peerDeviceId)
            if (target == null) {
                repository.updateChatDeliveryStatus(msgId, ChatDeliveryStatus.WAITING_FOR_ONLINE)
                return@launch
            }

            // Always attempt immediate transmission (LAN if known, otherwise Internet Relay)
            // instead of blocking on local _discoveredPeers heartbeat timing!
            transmitQueuedMediaMessage(entity, profile, target)
        }
    }

    private suspend fun transmitQueuedMediaMessage(
        entity: ChatMessageEntity,
        profile: LocalProfileEntity,
        target: Triple<String, Int, String>
    ): Boolean {
        val msgId = entity.messageId
        val path = entity.mediaPath
        val file = if (!path.isNullOrBlank()) File(path) else null
        if (file == null || !file.exists()) {
            repository.updateChatDeliveryStatus(msgId, ChatDeliveryStatus.FAILED)
            return false
        }

        val isRelayRoute = target.first == RELAY_HOST || target.second <= 0
        val chunkSize = if (isRelayRoute) RELAY_MEDIA_CHUNK_BYTES else MEDIA_CHUNK_BYTES
        val totalBytes = ChatMediaStorage.getPlaintextSize(file).coerceAtLeast(1L)
        cancelledTransfers.remove(msgId)
        repository.updateChatDeliveryStatus(msgId, ChatDeliveryStatus.SENDING)
        val totalChunks = ((totalBytes + chunkSize - 1) / chunkSize).toInt().coerceAtLeast(1)
        _transferProgress.update { it + (msgId to 0.02f) }

        val startOk = sendPrivateOrSigned(
            host = target.first,
            port = target.second,
            targetDeviceId = entity.peerDeviceId,
            targetPublicKey = target.third,
            type = SignalType.CHAT_MEDIA_START,
            profile = profile,
            extra = JSONObject().apply {
                put("messageId", msgId)
                put("messageType", entity.messageType)
                put("caption", entity.textContent)
                put("fileName", entity.fileName ?: file.name)
                put("mime", entity.mediaMime ?: "application/octet-stream")
                put("totalChunks", totalChunks)
                put("fileSize", totalBytes)
                put("durationSeconds", entity.durationSeconds)
                put("isViewOnce", entity.isViewOnce)
                put("viewOnceDurationSeconds", entity.viewOnceDurationSeconds)
                put("isVoiceNote", entity.isVoiceNote)
                put("createdAt", entity.createdAt)
                put("listenPort", localPort)
            }
        )
        if (!startOk) {
            _transferProgress.update { it - msgId }
            repository.updateChatDeliveryStatus(msgId, ChatDeliveryStatus.WAITING_FOR_ONLINE)
            return false
        }

        var aborted = false
        var userCancelled = false
        ChatMediaStorage.openDecryptedStream(context, file).use { input ->
            val buf = ByteArray(chunkSize)
            var chunkIndex = 0
            while (true) {
                if (cancelledTransfers.contains(msgId)) {
                    aborted = true
                    userCancelled = true
                    sendPrivateOrSigned(
                        host = target.first,
                        port = target.second,
                        targetDeviceId = entity.peerDeviceId,
                        targetPublicKey = target.third,
                        type = SignalType.CHAT_MEDIA_CANCEL,
                        profile = profile,
                        extra = JSONObject().apply { put("messageId", msgId) }
                    )
                    break
                }
                val read = input.read(buf)
                if (read <= 0) break
                val slice = if (read == buf.size) buf else buf.copyOf(read)
                val encoded = Base64.encodeToString(slice, Base64.NO_WRAP)
                var chunkOk = false
                val maxAttempts = if (isRelayRoute) 3 else 1
                for (attempt in 1..maxAttempts) {
                    chunkOk = sendPrivateOrSigned(
                        host = target.first,
                        port = target.second,
                        targetDeviceId = entity.peerDeviceId,
                        targetPublicKey = target.third,
                        type = SignalType.CHAT_MEDIA_CHUNK,
                        profile = profile,
                        extra = JSONObject().apply {
                            put("messageId", msgId)
                            put("index", chunkIndex)
                            put("data", encoded)
                        }
                    )
                    if (chunkOk) break
                    if (attempt < maxAttempts) {
                        delay(350L * attempt)
                    }
                }
                if (!chunkOk) {
                    aborted = true
                    break
                }
                chunkIndex++
                val progress = (chunkIndex.toFloat() / totalChunks.toFloat()).coerceIn(0.05f, 0.98f)
                _transferProgress.update { it + (msgId to progress) }
                if (isRelayRoute) {
                    delay(15L)
                }
            }
        }

        if (aborted) {
            _transferProgress.update { it - msgId }
            repository.updateChatDeliveryStatus(
                msgId,
                if (userCancelled) ChatDeliveryStatus.FAILED else ChatDeliveryStatus.WAITING_FOR_ONLINE
            )
            return false
        }

        val endOk = sendPrivateOrSigned(
            host = target.first,
            port = target.second,
            targetDeviceId = entity.peerDeviceId,
            targetPublicKey = target.third,
            type = SignalType.CHAT_MEDIA_END,
            profile = profile,
            extra = JSONObject().apply {
                put("messageId", msgId)
                put("listenPort", localPort)
            }
        )
        _transferProgress.update { it - msgId }
        repository.updateChatDeliveryStatus(
            msgId,
            if (endOk) ChatDeliveryStatus.SENT else ChatDeliveryStatus.WAITING_FOR_ONLINE
        )
        return endOk
    }

    /**
     * Immediately flushes all queued offline messages, media/files (with live upload progress),
     * and missed call logs to [peerDeviceId] the instant they come online.
     */
    fun flushPendingForPeer(peerDeviceId: String) {
        if (!activeSyncPeers.add(peerDeviceId)) return
        scope.launch {
            try {
                val pending = repository.getPendingOutgoingMessagesForPeer(peerDeviceId)
                if (pending.isEmpty()) return@launch
                val profile = repository.getProfileOnce() ?: return@launch
                val friend = repository.getFriendByDeviceId(peerDeviceId)
                if (friend != null && friend.pairingSource == PENDING_OFFLINE_PAIR_SOURCE) {
                    // Ensure the remote peer has us in their Friends list before opening P2P_OFFER
                    sendPairHandshakeToFriend(profile, friend)
                    delay(800L)
                }
                val target = resolvePeerTarget(peerDeviceId) ?: return@launch

                for (msg in pending) {
                    if (cancelledTransfers.contains(msg.messageId)) continue
                    when (msg.messageType) {
                        ChatMessageType.TEXT.name -> {
                            repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.SENDING)
                            val ok = sendPrivateOrSigned(
                                host = target.first,
                                port = target.second,
                                targetDeviceId = peerDeviceId,
                                targetPublicKey = target.third,
                                type = SignalType.CHAT_TEXT,
                                profile = profile,
                                extra = JSONObject().apply {
                                    put("messageId", msg.messageId)
                                    put("text", msg.textContent)
                                    put("createdAt", msg.createdAt)
                                    put("listenPort", localPort)
                                    if (!msg.replyToMessageId.isNullOrBlank()) {
                                        val wireSender = if (msg.replyToSender == "You") profile.username else msg.replyToSender.orEmpty()
                                        put("replyToMessageId", msg.replyToMessageId)
                                        put("replyToSender", wireSender)
                                        put("replyToPreview", msg.replyToPreview.orEmpty())
                                    }
                                }
                            )
                            if (ok) {
                                repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.SENT)
                            } else {
                                repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.WAITING_FOR_ONLINE)
                                break
                            }
                        }
                        ChatMessageType.LOCATION.name, ChatMessageType.LIVE_LOCATION.name -> {
                            repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.SENDING)
                            val ok = sendPrivateOrSigned(
                                host = target.first,
                                port = target.second,
                                targetDeviceId = peerDeviceId,
                                targetPublicKey = target.third,
                                type = SignalType.CHAT_LOCATION,
                                profile = profile,
                                extra = JSONObject().apply {
                                    put("messageId", msg.messageId)
                                    put("messageType", msg.messageType)
                                    put("locationJson", msg.textContent)
                                    put("createdAt", msg.createdAt)
                                    put("listenPort", localPort)
                                }
                            )
                            if (ok) {
                                repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.SENT)
                            } else {
                                repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.WAITING_FOR_ONLINE)
                                break
                            }
                        }
                        ChatMessageType.CALL_LOG.name -> {
                            val callId = msg.messageId.removePrefix("call_log_")
                            val ok = sendPrivateOrSigned(
                                host = target.first,
                                port = target.second,
                                targetDeviceId = peerDeviceId,
                                targetPublicKey = target.third,
                                type = SignalType.MISSED_CALL_SYNC,
                                profile = profile,
                                extra = JSONObject().apply {
                                    put("callId", callId)
                                    put("callType", msg.callType ?: CallType.VIDEO.name)
                                    put("startedAt", msg.createdAt)
                                    put("durationSeconds", msg.durationSeconds)
                                    put("listenPort", localPort)
                                }
                            )
                            if (ok) {
                                repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.DELIVERED)
                            } else {
                                repository.updateChatDeliveryStatus(msg.messageId, ChatDeliveryStatus.WAITING_FOR_ONLINE)
                                break
                            }
                        }
                        else -> {
                            val ok = transmitQueuedMediaMessage(msg, profile, target)
                            if (!ok && !cancelledTransfers.contains(msg.messageId)) {
                                break
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Pending queue sync for $peerDeviceId paused: ${e.message}")
            } finally {
                activeSyncPeers.remove(peerDeviceId)
            }
        }
    }

    fun cancelMediaTransfer(messageId: String) {
        cancelledTransfers.add(messageId)
        _transferProgress.update { it - messageId }
    }

    /**
     * Immediately pings a specific peer over LAN/Relay and flushes any queued outgoing messages,
     * voice notes, files, or profile picture updates when the user opens their chat.
     */
    fun pingPeerAndFlush(peerDeviceId: String) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val settings = repository.settingsFlow.first()
            val target = resolvePeerTarget(peerDeviceId) ?: return@launch
            val myRepoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
            val myAvatarHash = AvatarStore.getMyAvatarHash(context)
            val hasDirectLan = target.first.isNotBlank() && target.first != RELAY_HOST && target.second > 0
            if (hasDirectLan) {
                val lanOk = sendSignedEnvelope(
                    host = target.first,
                    port = target.second,
                    type = SignalType.HELLO,
                    profile = profile,
                    extra = JSONObject().apply {
                        put("listenPort", localPort)
                        put("publicDiscoverable", settings.publicDiscoverable)
                        put("pairCode", _myPairCode.value)
                        put("appVersion", BuildConfig.VERSION_NAME)
                        put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
                        put("githubRepo", myRepoSlug)
                        put("avatarHash", myAvatarHash)
                    },
                    targetDeviceId = peerDeviceId,
                    preferRelayAlso = false
                )
                if (!lanOk) {
                    p2pDataTransport.ensureConnectedAsync(peerDeviceId)
                }
            } else {
                // Proactively open direct encrypted WebRTC P2P DataChannel before user sends a message
                p2pDataTransport.ensureConnectedAsync(peerDeviceId)
            }
            flushPendingForPeer(peerDeviceId)
            syncMyAvatarToPeer(peerDeviceId)
        }
    }

    /**
     * Broadcasts our newly uploaded profile photo to all online friends immediately (and also
     * attempts saved friends whose presence heartbeat may be catching up).
     * Offline friends will receive it automatically the instant they come online.
     */
    fun broadcastMyAvatarToOnlinePeers() {
        syncedAvatarHashByPeer.clear()
        scope.launch {
            val allFriendIds = repository.getFriendsOnce().map { it.friendDeviceId }.distinct()
            val onlineSet = (_discoveredPeers.value.keys + rtdbOnlinePeers.keys).toSet()
            val prioritized = allFriendIds.sortedByDescending { it in onlineSet }
            prioritized.forEach { peerId ->
                syncMyAvatarToPeer(peerId, force = true)
            }
        }
    }

    /**
     * Broadcasts profile photo removal to all currently online friends so their UI updates instantly.
     */
    fun broadcastMyAvatarRemoval() {
        syncedAvatarHashByPeer.clear()
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val allFriendIds = repository.getFriendsOnce().map { it.friendDeviceId }.distinct()
            allFriendIds.forEach { peerId ->
                val target = resolvePeerTarget(peerId) ?: return@forEach
                runCatching {
                    sendPrivateOrSigned(
                        host = target.first,
                        port = target.second,
                        targetDeviceId = peerId,
                        targetPublicKey = target.third,
                        type = SignalType.AVATAR_SYNC_START,
                        profile = profile,
                        extra = JSONObject().apply {
                            put("avatarHash", "")
                            put("totalChunks", 0)
                            put("removed", true)
                            put("listenPort", localPort)
                        }
                    )
                }
            }
        }
    }

    private fun syncMyAvatarToPeer(peerDeviceId: String, force: Boolean = false) {
        val myHash = AvatarStore.getMyAvatarHash(context)
        if (myHash.isBlank()) return
        if (!force && syncedAvatarHashByPeer[peerDeviceId] == myHash) return
        if (!activeAvatarPushPeers.add(peerDeviceId)) return

        scope.launch {
            try {
                val bytes = AvatarStore.getMyAvatarBytes(context) ?: return@launch
                val profile = repository.getProfileOnce() ?: return@launch
                val target = resolvePeerTarget(peerDeviceId) ?: return@launch
                val isRelayRoute = target.first == RELAY_HOST || target.second <= 0
                if (isRelayRoute) {
                    p2pDataTransport.ensureConnectedAsync(peerDeviceId)
                }
                val chunkSize = if (isRelayRoute) RELAY_MEDIA_CHUNK_BYTES else MEDIA_CHUNK_BYTES
                val totalChunks = ((bytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
                val inlineBase64 = if (bytes.size <= 72 * 1024) {
                    Base64.encodeToString(bytes, Base64.NO_WRAP)
                } else {
                    ""
                }

                val startOk = sendPrivateOrSigned(
                    host = target.first,
                    port = target.second,
                    targetDeviceId = peerDeviceId,
                    targetPublicKey = target.third,
                    type = SignalType.AVATAR_SYNC_START,
                    profile = profile,
                    extra = JSONObject().apply {
                        put("avatarHash", myHash)
                        put("totalChunks", totalChunks)
                        put("listenPort", localPort)
                        if (inlineBase64.isNotBlank()) {
                            put("inlineData", inlineBase64)
                        }
                    }
                )
                if (!startOk) return@launch

                // If direct P2P DataChannel or LAN is open, also send chunk sequence for backwards
                // compatibility with peers running older versions that don't read inlineData.
                val hasDirectPath = p2pDataTransport.isChannelOpen(peerDeviceId) || !isRelayRoute
                if (inlineBase64.isBlank() || hasDirectPath) {
                    for (idx in 0 until totalChunks) {
                        val from = idx * chunkSize
                        val to = minOf(bytes.size, from + chunkSize)
                        val slice = bytes.copyOfRange(from, to)
                        val encoded = Base64.encodeToString(slice, Base64.NO_WRAP)
                        var ok = false
                        val attempts = if (isRelayRoute) 3 else 1
                        for (a in 1..attempts) {
                            ok = sendPrivateOrSigned(
                                host = target.first,
                                port = target.second,
                                targetDeviceId = peerDeviceId,
                                targetPublicKey = target.third,
                                type = SignalType.AVATAR_SYNC_CHUNK,
                                profile = profile,
                                extra = JSONObject().apply {
                                    put("avatarHash", myHash)
                                    put("index", idx)
                                    put("data", encoded)
                                }
                            )
                            if (ok) break
                            if (a < attempts) delay(250L * a)
                        }
                        if (!ok) {
                            if (inlineBase64.isNotBlank()) {
                                // Atomic inlineData in AVATAR_SYNC_START already delivered the avatar
                                syncedAvatarHashByPeer[peerDeviceId] = myHash
                            }
                            return@launch
                        }
                        if (isRelayRoute) delay(60L)
                    }

                    // Brief settle pause so older concurrent receivers finish decrypting final chunk before END
                    delay(120L)
                    val endOk = sendPrivateOrSigned(
                        host = target.first,
                        port = target.second,
                        targetDeviceId = peerDeviceId,
                        targetPublicKey = target.third,
                        type = SignalType.AVATAR_SYNC_END,
                        profile = profile,
                        extra = JSONObject().apply {
                            put("avatarHash", myHash)
                            put("listenPort", localPort)
                        }
                    )
                    if (endOk || inlineBase64.isNotBlank()) {
                        syncedAvatarHashByPeer[peerDeviceId] = myHash
                    }
                } else {
                    syncedAvatarHashByPeer[peerDeviceId] = myHash
                }
            } catch (_: Exception) {
            } finally {
                activeAvatarPushPeers.remove(peerDeviceId)
            }
        }
    }

    // =========================================================================
    // FRIEND REQUESTS, RECOVERY & CALL SIGNALING
    // =========================================================================

    fun triggerRecoveryScan() {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val peers = _discoveredPeers.value.values.toList()
            if (peers.isEmpty()) {
                _toastEvents.tryEmit("No online peers detected on local network yet. Ensure both phones are on the same Wi-Fi/hotspot.")
                return@launch
            }
            peers.forEach { peer ->
                sendSignedEnvelope(
                    host = peer.hostAddress,
                    port = peer.port,
                    type = SignalType.RECOVERY_PROBE,
                    profile = profile,
                    extra = JSONObject().apply { put("listenPort", localPort) }
                )
            }
            _toastEvents.tryEmit("Sent encrypted device recovery probe to ${peers.size} online peer(s).")
        }
    }

    fun sendFriendRequest(peer: DiscoveredPeer) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val sent = sendSignedEnvelope(
                host = peer.hostAddress,
                port = peer.port,
                type = SignalType.FRIEND_REQUEST,
                profile = profile,
                extra = JSONObject().apply { put("listenPort", localPort) }
            )
            if (sent) {
                _toastEvents.tryEmit("Add request sent to ${peer.username}")
            } else {
                _toastEvents.tryEmit("${peer.username} appears offline right now")
            }
        }
    }

    fun acceptFriendRequest(request: IncomingFriendRequest) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            repository.upsertFriend(
                friendDeviceId = request.fromDeviceId,
                username = request.fromUsername,
                peerPublicKeyBase64 = request.fromPublicKeyBase64,
                hostAddress = request.hostAddress,
                port = request.port,
                pairingSource = "Local Network"
            )
            _incomingFriendRequests.update { list ->
                list.filterNot { it.fromDeviceId == request.fromDeviceId }
            }
            sendSignedEnvelope(
                host = request.hostAddress,
                port = request.port,
                type = SignalType.FRIEND_ACCEPT,
                profile = profile,
                extra = JSONObject().apply { put("listenPort", localPort) }
            )
            _toastEvents.tryEmit("Connected with ${request.fromUsername} (E2EE Verified)")
        }
    }

    fun rejectFriendRequest(request: IncomingFriendRequest) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            _incomingFriendRequests.update { list ->
                list.filterNot { it.fromDeviceId == request.fromDeviceId }
            }
            sendSignedEnvelope(
                host = request.hostAddress,
                port = request.port,
                type = SignalType.FRIEND_REJECT,
                profile = profile,
                extra = JSONObject()
            )
        }
    }

    fun sendCallOffer(
        host: String,
        port: Int,
        callId: String,
        callType: CallType,
        offerSdp: String,
        targetDeviceId: String = "",
        targetPublicKey: String = "",
        isRejoin: Boolean = false
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            sendPrivateOrSigned(
                host = host,
                port = port,
                targetDeviceId = targetDeviceId,
                targetPublicKey = targetPublicKey,
                type = SignalType.CALL_OFFER,
                profile = profile,
                extra = JSONObject().apply {
                    put("callId", callId)
                    put("callType", callType.name)
                    put("sdp", offerSdp)
                    put("dtlsFp", CryptoManager.extractDtlsFingerprint(offerSdp))
                    put("listenPort", localPort)
                    put("isRejoin", isRejoin)
                }
            )
        }
    }

    fun sendCallAnswer(
        host: String,
        port: Int,
        callId: String,
        answerSdp: String,
        targetDeviceId: String = "",
        targetPublicKey: String = ""
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            sendPrivateOrSigned(
                host = host,
                port = port,
                targetDeviceId = targetDeviceId,
                targetPublicKey = targetPublicKey,
                type = SignalType.CALL_ANSWER,
                profile = profile,
                extra = JSONObject().apply {
                    put("callId", callId)
                    put("sdp", answerSdp)
                    put("dtlsFp", CryptoManager.extractDtlsFingerprint(answerSdp))
                }
            )
        }
    }

    fun sendIceCandidate(
        host: String,
        port: Int,
        callId: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidateSdp: String,
        targetDeviceId: String = "",
        targetPublicKey: String = ""
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            sendPrivateOrSigned(
                host = host,
                port = port,
                targetDeviceId = targetDeviceId,
                targetPublicKey = targetPublicKey,
                type = SignalType.CALL_ICE,
                profile = profile,
                extra = JSONObject().apply {
                    put("callId", callId)
                    put("sdpMid", sdpMid)
                    put("sdpMLineIndex", sdpMLineIndex)
                    put("candidate", candidateSdp)
                }
            )
        }
    }

    fun sendCallEnd(
        host: String,
        port: Int,
        callId: String,
        rejected: Boolean = false,
        busy: Boolean = false,
        targetDeviceId: String = "",
        targetPublicKey: String = ""
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            sendPrivateOrSigned(
                host = host,
                port = port,
                targetDeviceId = targetDeviceId,
                targetPublicKey = targetPublicKey,
                type = if (rejected || busy) SignalType.CALL_REJECT else SignalType.CALL_END,
                profile = profile,
                extra = JSONObject().apply {
                    put("callId", callId)
                    put("reason", if (busy) "BUSY" else if (rejected) "REJECTED" else "ENDED")
                    put("senderUsername", profile.username)
                }
            )
        }
    }

    /**
     * Wraps private peer traffic inside a per-connection ECDH + AES-256-GCM encrypted envelope
     * bound with AAD (`senderId|targetId|envelopeId`) when the peer's pinned public key is known.
     */
    private suspend fun sendPrivateOrSigned(
        host: String,
        port: Int,
        targetDeviceId: String,
        targetPublicKey: String,
        type: SignalType,
        profile: LocalProfileEntity,
        extra: JSONObject
    ): Boolean {
        val resolvedPeerKey = targetPublicKey.ifBlank {
            if (targetDeviceId.isNotBlank()) repository.getFriendByDeviceId(targetDeviceId)?.publicKeyBase64.orEmpty() else ""
        }
        if (type in PRIVATE_ENCRYPTED_TYPES && targetDeviceId.isNotBlank() && resolvedPeerKey.isNotBlank()) {
            return try {
                val envelopeId = UUID.randomUUID().toString()
                val inner = JSONObject().apply {
                    put("innerType", type.name)
                    put("innerPayload", extra.toString())
                }.toString()
                val aad = "${profile.deviceId}|$targetDeviceId|$envelopeId"
                val ciphertext = CryptoManager.encryptForPeer(
                    myPrivateKeyBase64 = profile.privateKeyBase64,
                    peerPublicKeyBase64 = resolvedPeerKey,
                    plaintext = inner,
                    aad = aad
                )
                sendSignedEnvelope(
                    host = host,
                    port = port,
                    type = SignalType.ENCRYPTED_ENVELOPE,
                    profile = profile,
                    extra = JSONObject().apply {
                        put("envelopeId", envelopeId)
                        put("targetId", targetDeviceId)
                        put("ciphertext", ciphertext)
                        put("listenPort", localPort)
                    },
                    targetDeviceId = targetDeviceId,
                    logicalType = type
                )
            } catch (e: Exception) {
                AppDiagnosticsLogger.logError("E2EE", "Envelope encryption failed for ${type.name}", e)
                false
            }
        }
        return sendSignedEnvelope(
            host = host,
            port = port,
            type = type,
            profile = profile,
            extra = extra,
            targetDeviceId = targetDeviceId,
            logicalType = type
        )
    }

    private fun buildSignedEnvelopeJson(
        type: SignalType,
        profile: LocalProfileEntity,
        extra: JSONObject
    ): String {
        val payloadStr = extra.toString()
        val canonical = "${type.name}|${profile.deviceId}|${profile.username}|$payloadStr"
        val signature = CryptoManager.signPayload(profile.privateKeyBase64, canonical)
        return JSONObject().apply {
            put("type", type.name)
            put("deviceId", profile.deviceId)
            put("username", profile.username)
            put("publicKey", profile.publicKeyBase64)
            put("payload", payloadStr)
            put("signature", signature)
        }.toString()
    }

    private fun publishRoomEnvelope(
        roomCode: String,
        type: SignalType,
        profile: LocalProfileEntity,
        extra: JSONObject
    ): Boolean {
        return try {
            val json = buildSignedEnvelopeJson(type, profile, extra)
            internetRelay.publishToRoom(roomCode, json)
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun sendSignedEnvelope(
        host: String,
        port: Int,
        type: SignalType,
        profile: LocalProfileEntity,
        extra: JSONObject,
        targetDeviceId: String = "",
        preferRelayAlso: Boolean = false,
        logicalType: SignalType = type
    ): Boolean {
        val envelopeJson = try {
            buildSignedEnvelopeJson(type, profile, extra)
        } catch (e: Exception) {
            Log.d(TAG, "Build ${type.name} envelope failed: ${e.message}")
            return false
        }

        val isHandshakeSignal = logicalType in HANDSHAKE_RELAY_TYPES

        // 1. Fastest zero-Firebase route for chat, media, typing, and receipts:
        //    if an encrypted direct WebRTC P2P DataChannel is already open, send directly phone-to-phone.
        //    (Ephemeral pairing/call/P2P handshakes bypass this so a backgrounded chat channel never stalls call ringing.)
        if (targetDeviceId.isNotBlank() && !isHandshakeSignal && !preferRelayAlso &&
            p2pDataTransport.isChannelOpen(targetDeviceId)
        ) {
            if (p2pDataTransport.sendIfAlreadyOpen(targetDeviceId, envelopeJson)) {
                return true
            }
        }

        // 2. Direct same-Wi-Fi / hotspot LAN TCP route (0 internet, 0 Firebase)
        var lanSent = false
        val canTryLan = host.isNotBlank() && host != RELAY_HOST && host != "127.0.0.1" && port > 0
        if (canTryLan) {
            lanSent = try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), LAN_CONNECT_TIMEOUT_MS)
                    socket.soTimeout = SOCKET_TIMEOUT_MS
                    OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8).use { writer ->
                        writer.write(envelopeJson)
                        writer.write("\n")
                        writer.flush()
                    }
                }
                true
            } catch (e: Exception) {
                Log.d(TAG, "LAN send ${logicalType.name} to $host:$port failed: ${e.message}")
                if (targetDeviceId.isNotBlank()) {
                    invalidateStaleLanRoute(targetDeviceId, host)
                }
                false
            }
        }

        if (lanSent && !preferRelayAlso) {
            return true
        }

        if (targetDeviceId.isBlank()) {
            return lanSent
        }

        // 3. Hybrid P2P-first + Firebase offline delivery:
        //    - If both users are online on a connected P2P handshake, send directly P2P (ZERO Firebase!).
        //    - If the peer is offline or the direct P2P handshake isn't open, store the E2EE encrypted
        //      message in Firebase /inbox (persistent for offline chat/location) — the recipient gets it
        //      immediately in the background or the instant they come online, and it auto-deletes from Firebase!
        val isOfflineCapableChat = logicalType == SignalType.CHAT_TEXT ||
            logicalType == SignalType.CHAT_DELIVERED ||
            logicalType == SignalType.CHAT_READ ||
            logicalType == SignalType.CHAT_REACTION ||
            logicalType == SignalType.CHAT_LOCATION ||
            logicalType == SignalType.LIVE_LOCATION_UPDATE
        val isPeerOnlineNow = _discoveredPeers.value.containsKey(targetDeviceId) ||
            rtdbOnlinePeers[targetDeviceId] == true

        val crossNetworkSent = if (logicalType in HANDSHAKE_RELAY_TYPES) {
            if (logicalType == SignalType.CALL_OFFER) {
                internetRelay.publishToDevice(
                    targetDeviceId = targetDeviceId,
                    rawEnvelopeJson = envelopeJson,
                    persistForOffline = false,
                    customTtlMs = 45_000L,
                    attachOnDisconnectRemove = false
                )
            } else {
                internetRelay.publishToDevice(targetDeviceId, envelopeJson)
            }
        } else if (logicalType == SignalType.TYPING_STATUS) {
            p2pDataTransport.sendIfAlreadyOpen(targetDeviceId, envelopeJson)
        } else if (logicalType == SignalType.HELLO || logicalType == SignalType.HELLO_ACK) {
            false
        } else if (logicalType in AVATAR_RELAY_FALLBACK_TYPES) {
            p2pDataTransport.sendDirectOrConnect(targetDeviceId, envelopeJson, waitForConnectMs = 4_500L) ||
                internetRelay.publishToDevice(targetDeviceId, envelopeJson)
        } else if (isOfflineCapableChat) {
            // Do NOT block chat texts/receipts/location for 10-30s inside WebRTC DataChannel ICE negotiation.
            // Open P2P DataChannel already sent via fast-path above; otherwise warm it asynchronously and
            // deliver immediately via E2EE RTDB /inbox so messages leave SENDING (clock icon) in <300ms.
            if (isPeerOnlineNow && logicalType != SignalType.LIVE_LOCATION_UPDATE) {
                p2pDataTransport.ensureConnectedAsync(targetDeviceId)
            }
            internetRelay.publishToDevice(
                targetDeviceId = targetDeviceId,
                rawEnvelopeJson = envelopeJson,
                persistForOffline = (logicalType != SignalType.LIVE_LOCATION_UPDATE)
            )
        } else {
            p2pDataTransport.sendDirectOrConnect(targetDeviceId, envelopeJson)
        }
        return lanSent || crossNetworkSent
    }

    private fun invalidateStaleLanRoute(peerDeviceId: String, deadHost: String) {
        _discoveredPeers.update { current ->
            val existing = current[peerDeviceId] ?: return@update current
            if (existing.hostAddress == deadHost) {
                if (rtdbOnlinePeers[peerDeviceId] == true) {
                    current + (peerDeviceId to existing.copy(hostAddress = RELAY_HOST, port = 0))
                } else {
                    current - peerDeviceId
                }
            } else {
                current
            }
        }
        scope.launch {
            runCatching {
                val friend = repository.getFriendByDeviceId(peerDeviceId)
                if (friend != null && friend.lastHostAddress == deadHost) {
                    repository.updateFriendEndpoint(peerDeviceId, RELAY_HOST, 0)
                }
            }
        }
    }

    private suspend fun handleIncomingClient(client: Socket) {
        try {
            client.soTimeout = SOCKET_TIMEOUT_MS
            val remoteHost = client.inetAddress?.hostAddress ?: return
            val line = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8)).readLine()
                ?: return
            processRawEnvelopeLine(line, remoteHost)
        } catch (e: Exception) {
            Log.d(TAG, "Incoming client read error: ${e.message}")
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun processRawEnvelopeLine(line: String, remoteHost: String) {
        try {
            val obj = JSONObject(line)
            val outerTypeName = obj.getString("type")
            val outerType = SignalType.entries.firstOrNull { it.name == outerTypeName } ?: return
            val senderDeviceId = obj.getString("deviceId")
            val senderUsername = obj.getString("username")
            val senderPublicKey = obj.getString("publicKey")
            val outerPayloadStr = obj.getString("payload")
            val signature = obj.getString("signature")

            val canonical = "$outerTypeName|$senderDeviceId|$senderUsername|$outerPayloadStr"
            if (!CryptoManager.verifySignature(senderPublicKey, canonical, signature)) {
                Log.w(TAG, "Dropped forged/unverified signaling packet from $remoteHost")
                return
            }

            // Deduplicate packets that arrive via both LAN TCP and Internet Relay
            val dedupKey = "${outerTypeName}_${senderDeviceId}_${signature.take(36)}"
            val nowMs = System.currentTimeMillis()
            val prevSeen = seenEnvelopeSignatures.putIfAbsent(dedupKey, nowMs)
            if (prevSeen != null && nowMs - prevSeen < 60_000L) {
                return
            }
            seenEnvelopeSignatures[dedupKey] = nowMs

            val myProfile = repository.getProfileOnce() ?: return
            if (senderDeviceId == myProfile.deviceId) return

            val outerPayload = JSONObject(outerPayloadStr)
            var existingFriend = repository.getFriendByDeviceId(senderDeviceId)

            // Unwrap E2EE ENCRYPTED_ENVELOPE if present, verifying against pinned friend key & AAD
            val type: SignalType
            val payload: JSONObject
            val senderPort: Int

            if (outerType == SignalType.ENCRYPTED_ENVELOPE) {
                val targetId = outerPayload.optString("targetId", "")
                val envelopeId = outerPayload.optString("envelopeId", "")
                val ciphertext = outerPayload.optString("ciphertext", "")
                if (targetId != myProfile.deviceId || ciphertext.isBlank()) return

                // Enforce pinned-key isolation for known friends, with automatic RTDB same-device
                // key refresh when a friend legitimately reinstalled on the exact same phone.
                var effectivePinnedKey = existingFriend?.publicKeyBase64?.takeIf { it.isNotBlank() }
                if (effectivePinnedKey != null && effectivePinnedKey != senderPublicKey) {
                    val verifiedDir = existingFriend?.username?.let {
                        internetRelay.lookupPeerByUsername(it)
                    }
                    if (verifiedDir != null &&
                        verifiedDir.deviceId == senderDeviceId &&
                        verifiedDir.publicKeyBase64 == senderPublicKey
                    ) {
                        repository.updateFriendPublicKey(senderDeviceId, senderPublicKey)
                        existingFriend = repository.getFriendByDeviceId(senderDeviceId)
                        pendingRecoveryPeers.add(senderDeviceId)
                        effectivePinnedKey = senderPublicKey
                    } else {
                        Log.w(TAG, "Dropped encrypted envelope: pinned key mismatch for $senderDeviceId")
                        AppDiagnosticsLogger.logError("E2EE", "Pinned key mismatch from $senderUsername", details = "Rejected packet from $remoteHost")
                        return
                    }
                }
                val aad = "$senderDeviceId|${myProfile.deviceId}|$envelopeId"
                val decrypted = CryptoManager.decryptFromPeer(
                    myPrivateKeyBase64 = myProfile.privateKeyBase64,
                    peerPublicKeyBase64 = effectivePinnedKey ?: senderPublicKey,
                    encodedCiphertext = ciphertext,
                    aad = aad
                ) ?: run {
                    Log.w(TAG, "Failed to decrypt per-peer envelope from $senderUsername")
                    return
                }
                val innerObj = JSONObject(decrypted)
                val innerTypeName = innerObj.getString("innerType")
                type = SignalType.entries.firstOrNull { it.name == innerTypeName } ?: return
                payload = JSONObject(innerObj.getString("innerPayload"))
                senderPort = payload.optInt("listenPort", outerPayload.optInt("listenPort", 0))
            } else {
                type = outerType
                payload = outerPayload
                senderPort = payload.optInt("listenPort", 0)
            }

            val effectivePort = if (remoteHost == RELAY_HOST) 0 else senderPort
            if (existingFriend != null) {
                AvatarStore.registerPeerUsername(senderDeviceId, existingFriend.username)
                if (effectivePort > 0 || (remoteHost == RELAY_HOST && existingFriend.lastHostAddress.isNullOrBlank())) {
                    repository.updateFriendEndpoint(senderDeviceId, remoteHost, effectivePort)
                }
                // Any verified signed packet from a known friend proves they are online right now!
                if (type != SignalType.HELLO && type != SignalType.HELLO_ACK &&
                    type != SignalType.PAIR_HANDSHAKE && type != SignalType.PAIR_HANDSHAKE_ACK
                ) {
                    recordDiscoveredPeer(
                        deviceId = senderDeviceId,
                        username = existingFriend.username,
                        publicKey = existingFriend.publicKeyBase64.ifBlank { senderPublicKey },
                        host = remoteHost,
                        port = effectivePort,
                        publicDiscoverable = true
                    )
                }
            }

            when (type) {
                SignalType.ENCRYPTED_ENVELOPE -> return

                SignalType.HELLO -> {
                    val peerPublic = payload.optBoolean("publicDiscoverable", true)
                    val peerCode = payload.optString("pairCode", "")
                    val peerAppVersion = payload.optString("appVersion", "")
                    val peerAppVersionCode = payload.optInt("appVersionCode", 0)
                    val peerGithubRepo = payload.optString("githubRepo", "")
                    val peerAvatarHash = payload.optString("avatarHash", "")
                    if (peerPublic || existingFriend != null) {
                        recordDiscoveredPeer(
                            deviceId = senderDeviceId,
                            username = senderUsername,
                            publicKey = senderPublicKey,
                            host = remoteHost,
                            port = effectivePort,
                            publicDiscoverable = peerPublic,
                            pairCode = peerCode,
                            appVersion = peerAppVersion,
                            appVersionCode = peerAppVersionCode,
                            githubRepoSlug = peerGithubRepo
                        )
                    }
                    if (existingFriend != null && peerAvatarHash.isNotBlank() &&
                        AvatarStore.getPeerAvatarHash(context, senderDeviceId) != peerAvatarHash
                    ) {
                        sendPrivateOrSigned(
                            host = remoteHost,
                            port = effectivePort,
                            targetDeviceId = senderDeviceId,
                            targetPublicKey = senderPublicKey,
                            type = SignalType.AVATAR_REQUEST,
                            profile = myProfile,
                            extra = JSONObject().apply { put("listenPort", localPort) }
                        )
                    }
                    val mySettings = repository.settingsFlow.first()
                    val myRepoSlug = mySettings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
                    if ((mySettings.publicDiscoverable || existingFriend != null) && (senderPort > 0 || remoteHost == RELAY_HOST)) {
                        sendSignedEnvelope(
                            host = remoteHost,
                            port = effectivePort,
                            type = SignalType.HELLO_ACK,
                            profile = myProfile,
                            extra = JSONObject().apply {
                                put("listenPort", localPort)
                                put("publicDiscoverable", mySettings.publicDiscoverable)
                                put("pairCode", _myPairCode.value)
                                put("appVersion", BuildConfig.VERSION_NAME)
                                put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
                                put("githubRepo", myRepoSlug)
                                put("avatarHash", AvatarStore.getMyAvatarHash(context))
                            },
                            targetDeviceId = senderDeviceId
                        )
                    }
                }

                SignalType.HELLO_ACK -> {
                    val peerPublic = payload.optBoolean("publicDiscoverable", true)
                    val peerCode = payload.optString("pairCode", "")
                    val peerAppVersion = payload.optString("appVersion", "")
                    val peerAppVersionCode = payload.optInt("appVersionCode", 0)
                    val peerGithubRepo = payload.optString("githubRepo", "")
                    val peerAvatarHash = payload.optString("avatarHash", "")
                    if (peerPublic || existingFriend != null) {
                        recordDiscoveredPeer(
                            deviceId = senderDeviceId,
                            username = senderUsername,
                            publicKey = senderPublicKey,
                            host = remoteHost,
                            port = effectivePort,
                            publicDiscoverable = peerPublic,
                            pairCode = peerCode,
                            appVersion = peerAppVersion,
                            appVersionCode = peerAppVersionCode,
                            githubRepoSlug = peerGithubRepo
                        )
                    }
                    if (existingFriend != null && peerAvatarHash.isNotBlank() &&
                        AvatarStore.getPeerAvatarHash(context, senderDeviceId) != peerAvatarHash
                    ) {
                        sendPrivateOrSigned(
                            host = remoteHost,
                            port = effectivePort,
                            targetDeviceId = senderDeviceId,
                            targetPublicKey = senderPublicKey,
                            type = SignalType.AVATAR_REQUEST,
                            profile = myProfile,
                            extra = JSONObject().apply { put("listenPort", localPort) }
                        )
                    }
                }

                SignalType.PAIR_HANDSHAKE -> {
                    val existingByUsername = if (existingFriend == null) {
                        repository.getFriendByUsername(senderUsername)
                    } else {
                        null
                    }
                    val deviceIdMigrated = existingByUsername != null &&
                        existingByUsername.friendDeviceId != senderDeviceId
                    val alreadyPaired = existingFriend != null || existingByUsername != null
                    val peerReinstalled = deviceIdMigrated || (
                        existingFriend != null &&
                            existingFriend.publicKeyBase64.isNotBlank() &&
                            existingFriend.publicKeyBase64 != senderPublicKey
                        )
                    if (deviceIdMigrated) {
                        val oldId = existingByUsername!!.friendDeviceId
                        repository.migrateFriendDeviceId(
                            oldFriend = existingByUsername,
                            newDeviceId = senderDeviceId,
                            newUsername = senderUsername,
                            newPublicKeyBase64 = senderPublicKey,
                            pairingSource = PENDING_RECOVERY_PAIR_SOURCE
                        )
                        pendingRecoveryPeers.remove(oldId)
                        rtdbOnlinePeers.remove(oldId)
                        _discoveredPeers.update { it - oldId }
                        p2pDataTransport.closePeer(oldId)
                    }
                    val peerAppVersion = payload.optString("appVersion", "")
                    val peerAppVersionCode = payload.optInt("appVersionCode", 0)
                    val peerGithubRepo = payload.optString("githubRepo", "")
                    repository.upsertFriend(
                        friendDeviceId = senderDeviceId,
                        username = senderUsername,
                        peerPublicKeyBase64 = senderPublicKey,
                        hostAddress = remoteHost,
                        port = effectivePort,
                        pairingSource = if (peerReinstalled) PENDING_RECOVERY_PAIR_SOURCE else "Paired via QR / Code / @username"
                    )
                    rtdbOnlinePeers[senderDeviceId] = true
                    recordDiscoveredPeer(
                        deviceId = senderDeviceId,
                        username = senderUsername,
                        publicKey = senderPublicKey,
                        host = remoteHost,
                        port = effectivePort,
                        publicDiscoverable = true,
                        appVersion = peerAppVersion,
                        appVersionCode = peerAppVersionCode,
                        githubRepoSlug = peerGithubRepo
                    )
                    val mySettings = repository.settingsFlow.first()
                    val myRepoSlug = mySettings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
                    sendSignedEnvelope(
                        host = remoteHost,
                        port = effectivePort,
                        type = SignalType.PAIR_HANDSHAKE_ACK,
                        profile = myProfile,
                        extra = JSONObject().apply {
                            put("listenPort", localPort)
                            put("appVersion", BuildConfig.VERSION_NAME)
                            put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
                            put("githubRepo", myRepoSlug)
                        },
                        targetDeviceId = senderDeviceId,
                        preferRelayAlso = true
                    )
                    if (!alreadyPaired) {
                        _toastEvents.tryEmit("@$senderUsername paired with your device!")
                    }
                    if (peerReinstalled) {
                        pendingRecoveryPeers.add(senderDeviceId)
                        p2pDataTransport.closePeer(senderDeviceId)
                        scope.launch {
                            delay(1_000L)
                            sendRecoveryBundleToPeer(senderDeviceId)
                        }
                    }
                    if (remoteHost == RELAY_HOST) {
                        p2pDataTransport.ensureConnectedAsync(senderDeviceId)
                    }
                }

                SignalType.PAIR_HANDSHAKE_ACK -> {
                    ackedPairPeers.add(senderDeviceId)
                    val peerAppVersion = payload.optString("appVersion", "")
                    val peerAppVersionCode = payload.optInt("appVersionCode", 0)
                    val peerGithubRepo = payload.optString("githubRepo", "")
                    val wasPendingOffline = existingFriend?.pairingSource == PENDING_OFFLINE_PAIR_SOURCE
                    val needsRecovery = senderDeviceId in pendingRecoveryPeers ||
                        existingFriend?.pairingSource == PENDING_RECOVERY_PAIR_SOURCE
                    val nextSource = when {
                        needsRecovery -> PENDING_RECOVERY_PAIR_SOURCE
                        wasPendingOffline -> "Paired via @username"
                        else -> existingFriend?.pairingSource.orEmpty().ifBlank { "Paired via @username" }
                    }
                    repository.upsertFriend(
                        friendDeviceId = senderDeviceId,
                        username = senderUsername,
                        peerPublicKeyBase64 = senderPublicKey,
                        hostAddress = remoteHost,
                        port = effectivePort,
                        pairingSource = nextSource
                    )
                    rtdbOnlinePeers[senderDeviceId] = true
                    recordDiscoveredPeer(
                        deviceId = senderDeviceId,
                        username = senderUsername,
                        publicKey = senderPublicKey,
                        host = remoteHost,
                        port = effectivePort,
                        publicDiscoverable = true,
                        appVersion = peerAppVersion,
                        appVersionCode = peerAppVersionCode,
                        githubRepoSlug = peerGithubRepo
                    )
                    if (wasPendingOffline || existingFriend == null) {
                        _toastEvents.tryEmit("@$senderUsername is now connected on both devices!")
                    }
                    if (needsRecovery) {
                        scope.launch {
                            delay(600L)
                            sendRecoveryBundleToPeer(senderDeviceId)
                        }
                    }
                    if (remoteHost == RELAY_HOST) {
                        p2pDataTransport.ensureConnectedAsync(senderDeviceId)
                    }
                    flushPendingForPeer(senderDeviceId)
                }

                SignalType.P2P_OFFER -> {
                    if (existingFriend == null) return
                    val sdp = payload.optString("sdp", "")
                    if (sdp.isNotBlank()) {
                        p2pDataTransport.handleRemoteOffer(senderDeviceId, sdp)
                    }
                }

                SignalType.P2P_ANSWER -> {
                    if (existingFriend == null) return
                    val sdp = payload.optString("sdp", "")
                    if (sdp.isNotBlank()) {
                        p2pDataTransport.handleRemoteAnswer(senderDeviceId, sdp)
                    }
                }

                SignalType.P2P_ICE -> {
                    if (existingFriend == null) return
                    val sdpMid = payload.optString("sdpMid", "")
                    val sdpMLineIndex = payload.optInt("sdpMLineIndex", 0)
                    val candidate = payload.optString("candidate", "")
                    if (candidate.isNotBlank()) {
                        p2pDataTransport.handleRemoteIce(senderDeviceId, sdpMid, sdpMLineIndex, candidate)
                    }
                }

                SignalType.FRIEND_REQUEST -> {
                    val mySettings = repository.settingsFlow.first()
                    if (!mySettings.publicDiscoverable && existingFriend == null) {
                        if (senderPort > 0) {
                            sendSignedEnvelope(remoteHost, senderPort, SignalType.FRIEND_REJECT, myProfile, JSONObject())
                        }
                        return
                    }
                    if (existingFriend != null) {
                        if (senderPort > 0) {
                            sendSignedEnvelope(
                                remoteHost,
                                senderPort,
                                SignalType.FRIEND_ACCEPT,
                                myProfile,
                                JSONObject().apply { put("listenPort", localPort) }
                            )
                        }
                        return
                    }
                    val req = IncomingFriendRequest(
                        fromDeviceId = senderDeviceId,
                        fromUsername = senderUsername,
                        fromPublicKeyBase64 = senderPublicKey,
                        hostAddress = remoteHost,
                        port = senderPort
                    )
                    _incomingFriendRequests.update { list ->
                        list.filterNot { it.fromDeviceId == senderDeviceId } + req
                    }
                }

                SignalType.FRIEND_ACCEPT -> {
                    repository.upsertFriend(
                        friendDeviceId = senderDeviceId,
                        username = senderUsername,
                        peerPublicKeyBase64 = senderPublicKey,
                        hostAddress = remoteHost,
                        port = senderPort,
                        pairingSource = "Local Network"
                    )
                    _toastEvents.tryEmit("$senderUsername accepted your add request!")
                }

                SignalType.FRIEND_REJECT -> {
                    _toastEvents.tryEmit("$senderUsername declined your add request")
                }

                SignalType.ROOM_JOIN -> {
                    val roomCode = payload.optString("roomCode", "")
                    val current = _activeRoom.value ?: return
                    if (current.roomCode != roomCode) return
                    val joiner = RoomParticipant(
                        deviceId = senderDeviceId,
                        username = senderUsername,
                        publicKeyBase64 = senderPublicKey,
                        hostAddress = remoteHost,
                        port = senderPort
                    )
                    val updatedList = (current.participants.filterNot { it.deviceId == senderDeviceId } + joiner)
                    val updatedRoom = current.copy(participants = updatedList)
                    _activeRoom.value = updatedRoom

                    repository.upsertFriend(
                        friendDeviceId = senderDeviceId,
                        username = senderUsername,
                        peerPublicKeyBase64 = senderPublicKey,
                        hostAddress = remoteHost,
                        port = effectivePort,
                        pairingSource = "Joined Room"
                    )
                    recordDiscoveredPeer(
                        deviceId = senderDeviceId,
                        username = senderUsername,
                        publicKey = senderPublicKey,
                        host = remoteHost,
                        port = effectivePort,
                        publicDiscoverable = true
                    )

                    val rosterArr = JSONArray()
                    updatedList.forEach { p ->
                        rosterArr.put(
                            JSONObject().apply {
                                put("deviceId", p.deviceId)
                                put("username", p.username)
                                put("publicKey", p.publicKeyBase64)
                                put("host", p.hostAddress)
                                put("port", p.port)
                            }
                        )
                    }
                    sendSignedEnvelope(
                        host = remoteHost,
                        port = effectivePort,
                        type = SignalType.ROOM_ROSTER,
                        profile = myProfile,
                        extra = JSONObject().apply {
                            put("roomCode", roomCode)
                            put("roster", rosterArr)
                        },
                        targetDeviceId = senderDeviceId,
                        preferRelayAlso = true
                    )
                }

                SignalType.ROOM_ROSTER -> {
                    val roomCode = payload.optString("roomCode", "")
                    val current = _activeRoom.value ?: return
                    if (current.roomCode != roomCode) return
                    val arr = payload.optJSONArray("roster") ?: return
                    val merged = current.participants.associateBy { it.deviceId }.toMutableMap()
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        val p = RoomParticipant(
                            deviceId = item.getString("deviceId"),
                            username = item.getString("username"),
                            publicKeyBase64 = item.getString("publicKey"),
                            hostAddress = item.getString("host"),
                            port = item.getInt("port")
                        )
                        merged[p.deviceId] = p
                        if (p.deviceId != myProfile.deviceId) {
                            repository.upsertFriend(
                                friendDeviceId = p.deviceId,
                                username = p.username,
                                peerPublicKeyBase64 = p.publicKeyBase64,
                                hostAddress = p.hostAddress,
                                port = p.port,
                                pairingSource = "Joined Room"
                            )
                        }
                    }
                    _activeRoom.value = current.copy(participants = merged.values.toList())
                }

                SignalType.ROOM_LEAVE -> {
                    val roomCode = payload.optString("roomCode", "")
                    _activeRoom.update { cur ->
                        if (cur != null && cur.roomCode == roomCode) {
                            cur.copy(participants = cur.participants.filterNot { it.deviceId == senderDeviceId })
                        } else cur
                    }
                }

                SignalType.TYPING_STATUS -> {
                    val typing = payload.optBoolean("typing", false)
                    _typingPeers.update { current ->
                        if (typing) current + senderDeviceId else current - senderDeviceId
                    }
                    if (typing) {
                        scope.launch {
                            delay(5000L)
                            _typingPeers.update { it - senderDeviceId }
                        }
                    }
                }

                SignalType.CHAT_TEXT -> {
                    val msgId = payload.getString("messageId")
                    val text = payload.getString("text")
                    val createdAt = payload.optLong("createdAt", System.currentTimeMillis())
                    val replyId = payload.optString("replyToMessageId", "").takeIf { it.isNotBlank() }
                    val rawReplySender = if (replyId != null) payload.optString("replyToSender", "").takeIf { it.isNotBlank() } else null
                    val replySender = when {
                        rawReplySender == null -> null
                        rawReplySender.equals(myProfile.username, ignoreCase = true) -> "You"
                        else -> rawReplySender
                    }
                    val replyPreview = if (replyId != null) payload.optString("replyToPreview", "").takeIf { it.isNotBlank() } else null
                    val isChatCurrentlyOpen = isAppInForeground && activeOpenChatPeerId == senderDeviceId
                    val alreadyExists = repository.getChatMessageById(msgId) != null
                    if (!alreadyExists) {
                        val entity = ChatMessageEntity(
                            messageId = msgId,
                            peerDeviceId = senderDeviceId,
                            senderDeviceId = senderDeviceId,
                            isOutgoing = false,
                            messageType = ChatMessageType.TEXT.name,
                            textContent = text,
                            deliveryStatus = ChatDeliveryStatus.DELIVERED.name,
                            isUnread = !isChatCurrentlyOpen,
                            createdAt = createdAt,
                            replyToMessageId = replyId,
                            replyToSender = replySender,
                            replyToPreview = replyPreview
                        )
                        repository.saveChatMessage(entity)
                    }
                    _typingPeers.update { it - senderDeviceId }

                    if (senderPort > 0 || remoteHost == RELAY_HOST) {
                        sendPrivateOrSigned(
                            host = remoteHost,
                            port = effectivePort,
                            targetDeviceId = senderDeviceId,
                            targetPublicKey = senderPublicKey,
                            type = SignalType.CHAT_DELIVERED,
                            profile = myProfile,
                            extra = JSONObject().apply { put("messageId", msgId) }
                        )
                        if (isChatCurrentlyOpen) {
                            sendPrivateOrSigned(
                                host = remoteHost,
                                port = effectivePort,
                                targetDeviceId = senderDeviceId,
                                targetPublicKey = senderPublicKey,
                                type = SignalType.CHAT_READ,
                                profile = myProfile,
                                extra = JSONObject().apply { put("upToCreatedAt", maxOf(createdAt, System.currentTimeMillis())) }
                            )
                        }
                    }
                    if (!alreadyExists && !isChatCurrentlyOpen) {
                        val peerName = existingFriend?.username ?: senderUsername
                        CallNotificationManager.showChatMessageNotification(
                            context = context,
                            peerDeviceId = senderDeviceId,
                            peerUsername = peerName,
                            previewText = text
                        )
                        _incomingChatBanners.tryEmit(
                            IncomingChatBanner(
                                peerDeviceId = senderDeviceId,
                                peerUsername = peerName,
                                previewText = text
                            )
                        )
                    }
                }

                SignalType.CHAT_DELIVERED -> {
                    val msgId = payload.optString("messageId", "")
                    if (msgId.isNotBlank()) {
                        repository.markChatDeliveredIfNotRead(msgId)
                    }
                }

                SignalType.CHAT_READ -> {
                    val upToCreatedAt = payload.optLong("upToCreatedAt", System.currentTimeMillis())
                    if (upToCreatedAt > 0L) {
                        repository.markOutgoingMessagesReadUpTo(senderDeviceId, upToCreatedAt)
                    }
                }

                SignalType.CHAT_REACTION -> {
                    val msgId = payload.optString("messageId", "")
                    val emoji = payload.optString("emoji", "")
                    if (msgId.isNotBlank()) {
                        repository.applyPeerReaction(msgId, senderDeviceId, emoji)
                    }
                }

                SignalType.CHAT_LOCATION, SignalType.LIVE_LOCATION_UPDATE -> {
                    val msgId = payload.optString("messageId", "")
                    val locationJson = payload.optString("locationJson", "")
                    if (msgId.isBlank() || locationJson.isBlank()) return
                    val createdAt = payload.optLong("createdAt", System.currentTimeMillis())
                    val isLiveUpdate = type == SignalType.LIVE_LOCATION_UPDATE
                    val msgType = if (payload.optString("messageType") == ChatMessageType.LIVE_LOCATION.name || isLiveUpdate) {
                        ChatMessageType.LIVE_LOCATION.name
                    } else {
                        ChatMessageType.LOCATION.name
                    }
                    val isChatCurrentlyOpen = isAppInForeground && activeOpenChatPeerId == senderDeviceId
                    val existing = repository.getChatMessageById(msgId)
                    if (existing == null) {
                        val entity = ChatMessageEntity(
                            messageId = msgId,
                            peerDeviceId = senderDeviceId,
                            senderDeviceId = senderDeviceId,
                            isOutgoing = false,
                            messageType = msgType,
                            textContent = locationJson,
                            deliveryStatus = ChatDeliveryStatus.DELIVERED.name,
                            isUnread = !isChatCurrentlyOpen,
                            createdAt = createdAt
                        )
                        repository.saveChatMessage(entity)
                    } else {
                        // In-place live coordinate / stop-sharing update on the exact same chat bubble
                        repository.saveChatMessage(
                            existing.copy(
                                messageType = msgType,
                                textContent = locationJson,
                                deliveryStatus = ChatDeliveryStatus.DELIVERED.name
                            )
                        )
                    }

                    if (!isLiveUpdate && (senderPort > 0 || remoteHost == RELAY_HOST)) {
                        sendPrivateOrSigned(
                            host = remoteHost,
                            port = effectivePort,
                            targetDeviceId = senderDeviceId,
                            targetPublicKey = senderPublicKey,
                            type = SignalType.CHAT_DELIVERED,
                            profile = myProfile,
                            extra = JSONObject().apply { put("messageId", msgId) }
                        )
                        if (isChatCurrentlyOpen) {
                            sendPrivateOrSigned(
                                host = remoteHost,
                                port = effectivePort,
                                targetDeviceId = senderDeviceId,
                                targetPublicKey = senderPublicKey,
                                type = SignalType.CHAT_READ,
                                profile = myProfile,
                                extra = JSONObject().apply { put("upToCreatedAt", maxOf(createdAt, System.currentTimeMillis())) }
                            )
                        }
                    }
                    if (existing == null && !isChatCurrentlyOpen) {
                        val peerName = existingFriend?.username ?: senderUsername
                        val preview = if (msgType == ChatMessageType.LIVE_LOCATION.name) "Shared live location" else "Shared a location"
                        CallNotificationManager.showChatMessageNotification(
                            context = context,
                            peerDeviceId = senderDeviceId,
                            peerUsername = peerName,
                            previewText = preview
                        )
                        _incomingChatBanners.tryEmit(
                            IncomingChatBanner(
                                peerDeviceId = senderDeviceId,
                                peerUsername = peerName,
                                previewText = preview
                            )
                        )
                    }
                    if (msgType == ChatMessageType.LIVE_LOCATION.name) {
                        onIncomingLiveLocation?.invoke(
                            senderDeviceId,
                            existingFriend?.username ?: senderUsername,
                            locationJson,
                            isLiveUpdate
                        )
                    }
                }

                SignalType.MISSED_CALL_SYNC -> {
                    val callId = payload.optString("callId", "")
                    if (callId.isBlank()) return
                    val callType = CallType.entries.firstOrNull { it.name == payload.optString("callType") }
                        ?: CallType.VIDEO
                    val startedAt = payload.optLong("startedAt", System.currentTimeMillis())
                    val durationSeconds = payload.optLong("durationSeconds", 0L)
                    val logId = "call_log_$callId"
                    val alreadyExists = repository.getChatMessageById(logId) != null
                    if (!alreadyExists) {
                        val peerName = existingFriend?.username ?: senderUsername
                        val isChatCurrentlyOpen = isAppInForeground && activeOpenChatPeerId == senderDeviceId
                        repository.recordCall(
                            callId = callId,
                            friendDeviceId = senderDeviceId,
                            friendUsername = peerName,
                            callType = callType,
                            direction = CallDirection.INCOMING,
                            status = CallStatus.MISSED,
                            startedAt = startedAt,
                            durationSeconds = durationSeconds,
                            pendingPeerSync = false,
                            isUnreadLog = !isChatCurrentlyOpen
                        )
                        if (!isChatCurrentlyOpen) {
                            val preview = if (callType == CallType.VIDEO) "Missed video call" else "Missed voice call"
                            CallNotificationManager.showChatMessageNotification(
                                context = context,
                                peerDeviceId = senderDeviceId,
                                peerUsername = peerName,
                                previewText = preview
                            )
                            _incomingChatBanners.tryEmit(
                                IncomingChatBanner(
                                    peerDeviceId = senderDeviceId,
                                    peerUsername = peerName,
                                    previewText = preview
                                )
                            )
                        }
                    }
                }

                SignalType.CHAT_MEDIA_START -> {
                    val msgId = payload.getString("messageId")
                    val mType = ChatMessageType.entries.firstOrNull { it.name == payload.optString("messageType") }
                        ?: ChatMessageType.FILE
                    incomingMediaBuffers[msgId] = IncomingMediaBuffer(
                        messageId = msgId,
                        peerDeviceId = senderDeviceId,
                        senderUsername = existingFriend?.username ?: senderUsername,
                        messageType = mType,
                        caption = payload.optString("caption", ""),
                        fileName = payload.optString("fileName", "attachment"),
                        mime = payload.optString("mime", "application/octet-stream"),
                        totalChunks = payload.optInt("totalChunks", 1).coerceAtLeast(1),
                        durationSeconds = payload.optLong("durationSeconds", 0L),
                        isViewOnce = payload.optBoolean("isViewOnce", false),
                        viewOnceDurationSeconds = payload.optLong("viewOnceDurationSeconds", 0L),
                        isVoiceNote = payload.optBoolean("isVoiceNote", mType == ChatMessageType.VOICE_NOTE),
                        replyToMessageId = payload.optString("replyToMessageId", "").takeIf { it.isNotBlank() },
                        replyToSender = payload.optString("replyToSender", "").takeIf { it.isNotBlank() },
                        replyToPreview = payload.optString("replyToPreview", "").takeIf { it.isNotBlank() }
                    )
                    _transferProgress.update { it + (msgId to 0.05f) }
                }

                SignalType.CHAT_MEDIA_CHUNK -> {
                    val msgId = payload.getString("messageId")
                    val idx = payload.getInt("index")
                    val data = Base64.decode(payload.getString("data"), Base64.NO_WRAP)
                    val buffer = incomingMediaBuffers[msgId] ?: return
                    if (buffer.peerDeviceId != senderDeviceId) return
                    buffer.chunks[idx] = data
                    val pct = (buffer.chunks.size.toFloat() / buffer.totalChunks.toFloat()).coerceIn(0.05f, 0.98f)
                    _transferProgress.update { it + (msgId to pct) }
                }

                SignalType.CHAT_MEDIA_CANCEL -> {
                    val msgId = payload.optString("messageId", "")
                    incomingMediaBuffers.remove(msgId)
                    _transferProgress.update { it - msgId }
                }

                SignalType.CHAT_MEDIA_END -> {
                    val msgId = payload.getString("messageId")
                    val buffer = incomingMediaBuffers.remove(msgId) ?: return
                    if (buffer.peerDeviceId != senderDeviceId) return
                    _transferProgress.update { it - msgId }

                    val alreadyExists = repository.getChatMessageById(msgId) != null
                    if (!alreadyExists) {
                        val out = ByteArrayOutputStream()
                        for (i in 0 until buffer.totalChunks) {
                            buffer.chunks[i]?.let { out.write(it) }
                        }
                        val bytes = out.toByteArray()
                        val ext = when {
                            buffer.mime.equals("image/gif", ignoreCase = true) -> "gif"
                            buffer.messageType == ChatMessageType.IMAGE -> "jpg"
                            buffer.messageType == ChatMessageType.VIDEO -> "mp4"
                            buffer.messageType == ChatMessageType.VOICE_NOTE -> "m4a"
                            buffer.messageType == ChatMessageType.AUDIO -> "mp3"
                            else -> "bin"
                        }
                        // Strictly isolated per-peer subfolder!
                        val savedFile = ChatMediaStorage.saveBytesToPrivateFile(
                            context = context,
                            bytes = bytes,
                            fileName = buffer.fileName,
                            fallbackExt = ext,
                            peerId = senderDeviceId
                        )

                        val mySettings = repository.settingsFlow.first()
                        if (mySettings.saveChatMediaToGallery && !buffer.isViewOnce) {
                            ChatMediaStorage.saveFileToPublicGallery(context, savedFile, buffer.mime)
                        }

                        val isChatCurrentlyOpen = isAppInForeground && activeOpenChatPeerId == senderDeviceId
                        val entity = ChatMessageEntity(
                            messageId = msgId,
                            peerDeviceId = senderDeviceId,
                            senderDeviceId = senderDeviceId,
                            isOutgoing = false,
                            messageType = buffer.messageType.name,
                            textContent = buffer.caption,
                            mediaPath = savedFile.absolutePath,
                            mediaMime = buffer.mime,
                            fileName = buffer.fileName,
                            fileSizeBytes = savedFile.length(),
                            durationSeconds = buffer.durationSeconds,
                            isViewOnce = buffer.isViewOnce,
                            deliveryStatus = ChatDeliveryStatus.DELIVERED.name,
                            isUnread = !isChatCurrentlyOpen,
                            createdAt = System.currentTimeMillis(),
                            isVoiceNote = buffer.isVoiceNote,
                            viewOnceDurationSeconds = buffer.viewOnceDurationSeconds,
                            replyToMessageId = buffer.replyToMessageId,
                            replyToSender = buffer.replyToSender,
                            replyToPreview = buffer.replyToPreview
                        )
                        repository.saveChatMessage(entity)

                        if (!isChatCurrentlyOpen) {
                            val label = when {
                                buffer.isViewOnce && buffer.messageType == ChatMessageType.FILE -> "One-click file"
                                buffer.isViewOnce -> "View-once media"
                                buffer.mime.equals("image/gif", ignoreCase = true) -> "GIF"
                                buffer.messageType == ChatMessageType.IMAGE -> "Photo"
                                buffer.messageType == ChatMessageType.VIDEO -> "Video"
                                buffer.isVoiceNote || buffer.messageType == ChatMessageType.VOICE_NOTE -> "Voice note"
                                buffer.messageType == ChatMessageType.AUDIO -> "Audio track"
                                else -> "File: ${buffer.fileName}"
                            }
                            CallNotificationManager.showChatMessageNotification(
                                context = context,
                                peerDeviceId = senderDeviceId,
                                peerUsername = buffer.senderUsername,
                                previewText = label
                            )
                            _incomingChatBanners.tryEmit(
                                IncomingChatBanner(
                                    peerDeviceId = senderDeviceId,
                                    peerUsername = buffer.senderUsername,
                                    previewText = label
                                )
                            )
                        }
                    }

                    if (senderPort > 0 || remoteHost == RELAY_HOST) {
                        sendPrivateOrSigned(
                            host = remoteHost,
                            port = effectivePort,
                            targetDeviceId = senderDeviceId,
                            targetPublicKey = senderPublicKey,
                            type = SignalType.CHAT_DELIVERED,
                            profile = myProfile,
                            extra = JSONObject().apply { put("messageId", msgId) }
                        )
                        if (isAppInForeground && activeOpenChatPeerId == senderDeviceId) {
                            sendPrivateOrSigned(
                                host = remoteHost,
                                port = effectivePort,
                                targetDeviceId = senderDeviceId,
                                targetPublicKey = senderPublicKey,
                                type = SignalType.CHAT_READ,
                                profile = myProfile,
                                extra = JSONObject().apply { put("upToCreatedAt", System.currentTimeMillis()) }
                            )
                        }
                    }
                }

                SignalType.RECOVERY_PROBE -> {
                    val rawBundle = repository.buildRecoveryBundleIfMatched(
                        probeDeviceId = senderDeviceId,
                        probeUsername = senderUsername,
                        probeNewPublicKey = senderPublicKey
                    ) ?: return
                    if (senderPort > 0 || remoteHost == RELAY_HOST) {
                        val encryptedBundle = CryptoManager.encryptForPeer(
                            myPrivateKeyBase64 = myProfile.privateKeyBase64,
                            peerPublicKeyBase64 = senderPublicKey,
                            plaintext = rawBundle,
                            aad = "pulsecall-recovery"
                        )
                        val sent = sendSignedEnvelope(
                            host = remoteHost,
                            port = effectivePort,
                            type = SignalType.RECOVERY_BUNDLE,
                            profile = myProfile,
                            extra = JSONObject().apply {
                                put("ciphertext", encryptedBundle)
                                put("listenPort", localPort)
                            },
                            targetDeviceId = senderDeviceId,
                            preferRelayAlso = false
                        )
                        if (sent) {
                            syncMyAvatarToPeer(senderDeviceId, force = true)
                        }
                    }
                }

                SignalType.RECOVERY_BUNDLE -> {
                    val ciphertext = payload.optString("ciphertext", "")
                    if (ciphertext.isBlank()) return
                    val plaintext = CryptoManager.decryptFromPeer(
                        myPrivateKeyBase64 = myProfile.privateKeyBase64,
                        peerPublicKeyBase64 = senderPublicKey,
                        encodedCiphertext = ciphertext,
                        aad = "pulsecall-recovery"
                    ) ?: return
                    val restored = repository.ingestRecoveryBundleDetailed(plaintext, remoteHost, effectivePort)
                    if (restored != null) {
                        val friendName = restored.friendUsername
                        val callCount = restored.newCallCount
                        val msgCount = restored.newMsgCount
                        rtdbOnlinePeers[senderDeviceId] = true
                        recordDiscoveredPeer(
                            deviceId = senderDeviceId,
                            username = friendName,
                            publicKey = senderPublicKey,
                            host = remoteHost,
                            port = effectivePort,
                            publicDiscoverable = true
                        )
                        // Pull the friend's profile photo AND push our restored/current avatar back
                        if (senderPort > 0 || remoteHost == RELAY_HOST) {
                            sendPrivateOrSigned(
                                host = remoteHost,
                                port = effectivePort,
                                targetDeviceId = senderDeviceId,
                                targetPublicKey = senderPublicKey,
                                type = SignalType.AVATAR_REQUEST,
                                profile = myProfile,
                                extra = JSONObject().apply { put("listenPort", localPort) }
                            )
                        }
                        syncMyAvatarToPeer(senderDeviceId, force = true)
                        val avatarRestored = restored.myAvatarBytes != null && restored.myAvatarBytes.isNotEmpty()
                        if (msgCount > 0 || callCount > 0 || avatarRestored) {
                            val parts = mutableListOf<String>()
                            if (msgCount > 0) parts.add("$msgCount messages")
                            if (callCount > 0) parts.add("$callCount calls")
                            if (avatarRestored) parts.add("profile photo")
                            _toastEvents.tryEmit("Restored @$friendName (${parts.joinToString(", ")})")
                        }
                    }
                }

                SignalType.CALL_OFFER -> {
                    if (existingFriend == null) {
                        if (senderPort > 0 || remoteHost == RELAY_HOST) {
                            sendSignedEnvelope(
                                host = remoteHost,
                                port = effectivePort,
                                type = SignalType.CALL_REJECT,
                                profile = myProfile,
                                extra = JSONObject().apply {
                                    put("callId", payload.optString("callId"))
                                    put("reason", "REJECTED")
                                    put("senderUsername", myProfile.username)
                                },
                                targetDeviceId = senderDeviceId
                            )
                        }
                        return
                    }
                    if (existingFriend.publicKeyBase64.isNotBlank() &&
                        existingFriend.publicKeyBase64 != senderPublicKey
                    ) {
                        val verifiedDir = internetRelay.lookupPeerByUsername(existingFriend.username)
                        if (verifiedDir != null &&
                            verifiedDir.deviceId == senderDeviceId &&
                            verifiedDir.publicKeyBase64 == senderPublicKey
                        ) {
                            repository.updateFriendPublicKey(senderDeviceId, senderPublicKey)
                            existingFriend = repository.getFriendByDeviceId(senderDeviceId) ?: existingFriend
                            pendingRecoveryPeers.add(senderDeviceId)
                        } else {
                            Log.w(TAG, "Rejected call offer: public key mismatch for ${existingFriend.username}")
                            return
                        }
                    }
                    val callId = payload.getString("callId")
                    val callType = CallType.entries.firstOrNull { it.name == payload.optString("callType") }
                        ?: CallType.VIDEO
                    val sdp = payload.getString("sdp")
                    val dtlsFp = payload.optString("dtlsFp", CryptoManager.extractDtlsFingerprint(sdp))
                    val isRejoin = payload.optBoolean("isRejoin", false)
                    _incomingCallOffers.tryEmit(
                        IncomingLanCallOffer(
                            callId = callId,
                            callType = callType,
                            callerDeviceId = senderDeviceId,
                            callerUsername = existingFriend.username,
                            callerPublicKeyBase64 = senderPublicKey,
                            callerHost = remoteHost,
                            callerPort = effectivePort,
                            offerSdp = sdp,
                            dtlsFingerprint = dtlsFp,
                            isRejoin = isRejoin
                        )
                    )
                }

                SignalType.CALL_ANSWER -> {
                    val callId = payload.getString("callId")
                    val sdp = payload.getString("sdp")
                    _remoteCallAnswers.tryEmit(callId to sdp)
                }

                SignalType.CALL_ICE -> {
                    val callId = payload.getString("callId")
                    val sdpMid = payload.getString("sdpMid")
                    val sdpMLineIndex = payload.getInt("sdpMLineIndex")
                    val candidate = payload.getString("candidate")
                    _remoteIceCandidates.tryEmit(Triple("$callId|$sdpMid", candidate, sdpMLineIndex))
                }

                SignalType.CALL_REJECT -> {
                    val reason = payload.optString("reason", "REJECTED")
                    val endedBy = payload.optString("senderUsername", existingFriend?.username ?: senderUsername)
                    _remoteCallEnded.tryEmit(payload.optString("callId") to "$reason|$endedBy")
                }

                SignalType.CALL_END -> {
                    val endedBy = payload.optString("senderUsername", existingFriend?.username ?: senderUsername)
                    _remoteCallEnded.tryEmit(payload.optString("callId") to "ENDED|$endedBy")
                }

                SignalType.AVATAR_REQUEST -> {
                    if (existingFriend != null) {
                        syncMyAvatarToPeer(senderDeviceId, force = true)
                    }
                }

                SignalType.AVATAR_SYNC_START -> {
                    if (existingFriend == null) return
                    val isRemoved = payload.optBoolean("removed", false)
                    val rawTotal = payload.optInt("totalChunks", 1)
                    if (isRemoved || rawTotal <= 0) {
                        incomingAvatarBuffers.remove(senderDeviceId)
                        AvatarStore.clearPeerAvatar(context, senderDeviceId)
                        return
                    }
                    val hash = payload.optString("avatarHash", "")
                    if (hash.isNotBlank() && AvatarStore.getPeerAvatarHash(context, senderDeviceId) == hash) {
                        incomingAvatarBuffers.remove(senderDeviceId)
                        return
                    }
                    // Fast atomic 1-packet path: apply inlineData immediately if present!
                    val inlineData = payload.optString("inlineData", "")
                    if (inlineData.isNotBlank()) {
                        val decodedBytes = runCatching { Base64.decode(inlineData, Base64.NO_WRAP) }.getOrNull()
                        if (decodedBytes != null && decodedBytes.isNotEmpty()) {
                            incomingAvatarBuffers.remove(senderDeviceId)
                            AvatarStore.savePeerAvatarBytes(
                                context = context,
                                peerDeviceId = senderDeviceId,
                                expectedHash = hash,
                                bytes = decodedBytes
                            )
                            return
                        }
                    }
                    val total = rawTotal.coerceIn(1, 256)
                    val existing = incomingAvatarBuffers[senderDeviceId]
                    if (existing == null || existing.avatarHash != hash || existing.totalChunks != total) {
                        incomingAvatarBuffers[senderDeviceId] = IncomingAvatarBuffer(
                            peerDeviceId = senderDeviceId,
                            avatarHash = hash,
                            totalChunks = total
                        )
                    }
                }

                SignalType.AVATAR_SYNC_CHUNK -> {
                    val hash = payload.optString("avatarHash", "")
                    if (hash.isNotBlank() && AvatarStore.getPeerAvatarHash(context, senderDeviceId) == hash) {
                        incomingAvatarBuffers.remove(senderDeviceId)
                        return
                    }
                    val buf = incomingAvatarBuffers[senderDeviceId] ?: return
                    if (buf.avatarHash.isNotBlank() && hash != buf.avatarHash) return
                    val idx = payload.optInt("index", -1)
                    if (idx !in 0 until buf.totalChunks) return
                    val data = Base64.decode(payload.optString("data", ""), Base64.NO_WRAP)
                    buf.chunks[idx] = data
                    if (buf.chunks.size >= buf.totalChunks) {
                        finalizeIncomingAvatarBuffer(senderDeviceId, buf)
                    }
                }

                SignalType.AVATAR_SYNC_END -> {
                    val buf = incomingAvatarBuffers[senderDeviceId] ?: return
                    buf.endReceived = true
                    if (buf.chunks.size >= buf.totalChunks) {
                        finalizeIncomingAvatarBuffer(senderDeviceId, buf)
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Failed to process incoming packet: ${e.message}")
        }
    }

    private fun finalizeIncomingAvatarBuffer(senderDeviceId: String, buf: IncomingAvatarBuffer) {
        if (buf.chunks.size < buf.totalChunks) return
        if (!incomingAvatarBuffers.remove(senderDeviceId, buf)) return
        val out = ByteArrayOutputStream()
        for (i in 0 until buf.totalChunks) {
            val part = buf.chunks[i] ?: return
            out.write(part)
        }
        AvatarStore.savePeerAvatarBytes(
            context = context,
            peerDeviceId = senderDeviceId,
            expectedHash = buf.avatarHash,
            bytes = out.toByteArray()
        )
    }

    private fun recordDiscoveredPeer(
        deviceId: String,
        username: String,
        publicKey: String,
        host: String,
        port: Int,
        publicDiscoverable: Boolean,
        pairCode: String = "",
        appVersion: String = "",
        appVersionCode: Int = 0,
        githubRepoSlug: String = "",
        presenceState: PeerPresenceState? = null
    ) {
        val isRelay = host == RELAY_HOST
        if (!isRelay && port <= 0) return
        val now = System.currentTimeMillis()
        AvatarStore.registerPeerUsername(deviceId, username)
        _discoveredPeers.update { current ->
            val prev = current[deviceId]
            // Prefer keeping a fresh direct LAN IP over a relay route when both are available
            val keepPrevLan = isRelay && prev != null && prev.hostAddress != RELAY_HOST &&
                prev.port > 0 && (now - prev.lastSeenAt) < 12_000L
            current + (deviceId to DiscoveredPeer(
                deviceId = deviceId,
                username = username,
                publicKeyBase64 = publicKey,
                hostAddress = if (keepPrevLan) prev!!.hostAddress else host,
                port = if (keepPrevLan) prev!!.port else port,
                publicDiscoverable = publicDiscoverable,
                pairCode = pairCode.ifBlank { prev?.pairCode.orEmpty() },
                lastSeenAt = now,
                appVersion = appVersion.ifBlank { prev?.appVersion.orEmpty() },
                appVersionCode = if (appVersionCode > 0) appVersionCode else (prev?.appVersionCode ?: 0),
                githubRepoSlug = githubRepoSlug.ifBlank { prev?.githubRepoSlug.orEmpty() },
                presenceState = presenceState ?: prev?.presenceState ?: PeerPresenceState.ONLINE
            ))
        }
        // Immediately flush any queued offline messages, media/files, missed calls, and profile photo to this peer!
        flushPendingForPeer(deviceId)
        syncMyAvatarToPeer(deviceId)
    }
}
