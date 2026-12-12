package com.example.p2p

import android.content.Context
import android.util.Log
import com.example.diagnostics.AppDiagnosticsLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct Peer-to-Peer Encrypted WebRTC DataChannel Transport for OurCall chat, typing,
 * delivery receipts, voice notes, photos, files, and avatar sync across any network
 * (Wi-Fi ↔ 5G / Mobile Data / NAT).
 *
 * - Uses Firebase Realtime Database ONLY for the initial SDP/ICE handshake (which is
 *   deleted immediately upon arrival).
 * - Once the DTLS/SCTP WebRTC DataChannel opens, 100% of chat texts, media, typing,
 *   and receipts flow directly phone-to-phone with ZERO database writes.
 * - Uses a data-only PeerConnectionFactory (no audio/video devices) so it never
 *   conflicts with active voice/video calls in WebRtcCallEngine.
 */
class PeerP2pDataTransport(
    context: Context,
    private val scope: CoroutineScope,
    private val myDeviceIdProvider: suspend () -> String,
    private val sendHandshakeSignal: suspend (peerDeviceId: String, type: SignalType, extra: JSONObject) -> Boolean,
    private val onChannelMessageReceived: suspend (peerDeviceId: String, rawEnvelopeJson: String) -> Unit,
    private val onChannelOpened: (peerDeviceId: String) -> Unit
) {
    companion object {
        private const val TAG = "PeerP2pData"
        private const val CHANNEL_LABEL = "ourcall-p2p-chat-v1"
        private const val MAX_BUFFERED_BYTES = 1_500_000L
        private const val ICE_GATHER_CAP_MS = 2_200L
        private const val OFFER_COOLDOWN_MS = 2_500L
        private const val STALE_CONNECTING_MS = 14_000L

        private val webRtcInitialized = AtomicBoolean(false)
        private val STUN_SERVERS = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun3.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun4.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
            PeerConnection.IceServer.builder("stun:global.stun.twilio.com:3478").createIceServer()
        )
    }

    private val appContext = context.applicationContext
    private val factoryLock = Any()

    @Volatile
    private var factory: PeerConnectionFactory? = null

    private class PeerSession(
        val peerDeviceId: String,
        val isInitiator: Boolean,
        val createdAtMs: Long = System.currentTimeMillis()
    ) {
        val mutex = Mutex()
        @Volatile var pc: PeerConnection? = null
        @Volatile var dc: DataChannel? = null
        @Volatile var isOpen: Boolean = false
        @Volatile var isClosed: Boolean = false
        @Volatile var remoteDescSet: Boolean = false
        @Volatile var localSdpSent: Boolean = false
        val openedNotified = AtomicBoolean(false)
        val openDeferred = CompletableDeferred<Boolean>()
        val iceGatherDeferred = CompletableDeferred<Unit>()
        val pendingRemoteIce = CopyOnWriteArrayList<IceCandidate>()
        val incomingFrames = Channel<String>(Channel.UNLIMITED)
        val framePumpStarted = AtomicBoolean(false)
    }

    private val sessions = ConcurrentHashMap<String, PeerSession>()
    private val peerMutexes = ConcurrentHashMap<String, Mutex>()
    private val lastOfferSentAt = ConcurrentHashMap<String, Long>()

    private fun mutexForPeer(peerDeviceId: String): Mutex =
        peerMutexes.computeIfAbsent(peerDeviceId) { Mutex() }

    private fun ensureFactory(): PeerConnectionFactory? {
        factory?.let { return it }
        return synchronized(factoryLock) {
            factory?.let { return it }
            try {
                if (webRtcInitialized.compareAndSet(false, true)) {
                    val initOptions = PeerConnectionFactory.InitializationOptions
                        .builder(appContext)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions()
                    PeerConnectionFactory.initialize(initOptions)
                }
                PeerConnectionFactory.builder()
                    .createPeerConnectionFactory()
                    .also { factory = it }
            } catch (t: Throwable) {
                Log.w(TAG, "Data-only PeerConnectionFactory unavailable: ${t.message}")
                null
            }
        }
    }

    fun isChannelOpen(peerDeviceId: String): Boolean {
        val session = sessions[peerDeviceId] ?: return false
        val dc = session.dc ?: return false
        return !session.isClosed && session.isOpen && dc.state() == DataChannel.State.OPEN
    }

    /**
     * Proactively initiates a direct P2P WebRTC DataChannel handshake in the background
     * if no open or actively connecting channel exists for [peerDeviceId].
     */
    fun ensureConnectedAsync(peerDeviceId: String) {
        if (peerDeviceId.isBlank()) return
        if (isChannelOpen(peerDeviceId)) return
        scope.launch(Dispatchers.IO) {
            ensureSessionInitiated(peerDeviceId)
        }
    }

    /**
     * Sends [rawEnvelopeJson] directly over the peer's encrypted WebRTC DataChannel.
     * If the channel is not open yet, initiates the ephemeral P2P handshake and waits
     * up to [waitForConnectMs] for the direct channel to open before sending.
     */
    suspend fun sendDirectOrConnect(
        peerDeviceId: String,
        rawEnvelopeJson: String,
        waitForConnectMs: Long = 7_500L
    ): Boolean {
        if (peerDeviceId.isBlank() || rawEnvelopeJson.isEmpty()) return false

        // Fast path: already open direct P2P channel (~1ms, zero Firebase!)
        if (sendOverOpenChannel(peerDeviceId, rawEnvelopeJson)) {
            return true
        }

        // Initiate or await in-flight direct P2P handshake (with 1 clean recovery retry on glare/timeout)
        repeat(2) { attempt ->
            val session = ensureSessionInitiated(peerDeviceId)
            if (session != null) {
                val timeout = if (attempt == 0) waitForConnectMs else 5_500L
                val opened = withTimeoutOrNull(timeout) {
                    session.openDeferred.await()
                } == true
                if (opened && sendOverOpenChannel(peerDeviceId, rawEnvelopeJson)) {
                    return true
                }
                if (attempt == 0 && !session.isOpen) {
                    // Clean up stuck/glared handshake before retrying fresh
                    handleSessionDropped(session)
                    lastOfferSentAt.remove(peerDeviceId)
                    delay(250L)
                }
            } else if (attempt == 0) {
                lastOfferSentAt.remove(peerDeviceId)
                delay(250L)
            }
        }
        return false
    }

    /**
     * Sends immediately only if an open direct P2P channel already exists (used for
     * ephemeral typing indicators so typing never triggers a new handshake).
     */
    suspend fun sendIfAlreadyOpen(peerDeviceId: String, rawEnvelopeJson: String): Boolean {
        if (!isChannelOpen(peerDeviceId)) return false
        return sendOverOpenChannel(peerDeviceId, rawEnvelopeJson)
    }

    private suspend fun sendOverOpenChannel(peerDeviceId: String, rawEnvelopeJson: String): Boolean {
        val session = sessions[peerDeviceId] ?: return false
        val dc = session.dc ?: return false
        if (session.isClosed || dc.state() != DataChannel.State.OPEN) return false

        // SCTP backpressure guard so rapid media chunks never overflow the DataChannel buffer
        var waits = 0
        while (dc.state() == DataChannel.State.OPEN && dc.bufferedAmount() > MAX_BUFFERED_BYTES && waits < 80) {
            delay(25L)
            waits++
        }
        if (dc.state() != DataChannel.State.OPEN) return false

        return try {
            val bytes = rawEnvelopeJson.toByteArray(Charsets.UTF_8)
            val sent = dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
            if (!sent) {
                handleSessionDropped(session)
            }
            sent
        } catch (t: Throwable) {
            Log.w(TAG, "Direct P2P DataChannel send failed for $peerDeviceId: ${t.message}")
            handleSessionDropped(session)
            false
        }
    }

    private suspend fun ensureSessionInitiated(peerDeviceId: String): PeerSession? {
        return mutexForPeer(peerDeviceId).withLock {
            val existing = sessions[peerDeviceId]
            val now = System.currentTimeMillis()
            if (existing != null && !existing.isClosed) {
                if (existing.isOpen && existing.dc?.state() == DataChannel.State.OPEN) {
                    return@withLock existing
                }
                if (!existing.openDeferred.isCompleted && (now - existing.createdAtMs) < STALE_CONNECTING_MS) {
                    return@withLock existing
                }
                // Stale failed/timed-out handshake -> clean up and create fresh session
                teardownSession(existing)
                sessions.remove(peerDeviceId, existing)
            }

            val lastSent = lastOfferSentAt[peerDeviceId] ?: 0L
            if (now - lastSent < OFFER_COOLDOWN_MS) {
                return@withLock sessions[peerDeviceId]
            }

            val pcf = ensureFactory() ?: return@withLock null
            val session = PeerSession(peerDeviceId = peerDeviceId, isInitiator = true)
            val pc = createPeerConnection(pcf, session) ?: return@withLock null
            session.pc = pc

            val dcInit = DataChannel.Init().apply {
                ordered = true
                maxRetransmits = -1
            }
            val dc = pc.createDataChannel(CHANNEL_LABEL, dcInit)
            if (dc == null) {
                teardownSession(session)
                return@withLock null
            }
            attachDataChannel(session, dc)
            sessions[peerDeviceId] = session
            lastOfferSentAt[peerDeviceId] = now

            val offerSdp = createAndSetLocalOffer(pc, session)
            if (offerSdp.isNullOrBlank()) {
                teardownSession(session)
                sessions.remove(peerDeviceId, session)
                return@withLock null
            }

            val sent = sendHandshakeSignal(
                peerDeviceId,
                SignalType.P2P_OFFER,
                JSONObject().apply { put("sdp", offerSdp) }
            )
            if (!sent) {
                teardownSession(session)
                sessions.remove(peerDeviceId, session)
                return@withLock null
            }
            session.localSdpSent = true
            session
        }
    }

    suspend fun handleRemoteOffer(peerDeviceId: String, remoteSdp: String) {
        if (peerDeviceId.isBlank() || remoteSdp.isBlank()) return
        mutexForPeer(peerDeviceId).withLock {
            val existing = sessions[peerDeviceId]
            val myId = runCatching { myDeviceIdProvider() }.getOrDefault("")
            // Deterministic glare resolution if both peers simultaneously started an offer
            if (existing != null && !existing.isClosed && existing.isInitiator && !existing.isOpen && !existing.openDeferred.isCompleted) {
                val ageMs = System.currentTimeMillis() - existing.createdAtMs
                val iAmImpolite = myId.isNotBlank() && myId > peerDeviceId
                if (iAmImpolite && ageMs < 6_000L) {
                    Log.d(TAG, "Glare with $peerDeviceId: keeping our in-flight P2P offer")
                    return@withLock
                }
            }
            if (existing != null) {
                teardownSession(existing)
                sessions.remove(peerDeviceId, existing)
            }

            val pcf = ensureFactory() ?: return@withLock
            val session = PeerSession(peerDeviceId = peerDeviceId, isInitiator = false)
            val pc = createPeerConnection(pcf, session) ?: return@withLock
            session.pc = pc
            sessions[peerDeviceId] = session

            val answerSdp = acceptOfferAndCreateAnswer(pc, session, remoteSdp)
            if (answerSdp.isNullOrBlank()) {
                teardownSession(session)
                sessions.remove(peerDeviceId, session)
                return@withLock
            }

            val answerSent = sendHandshakeSignal(
                peerDeviceId,
                SignalType.P2P_ANSWER,
                JSONObject().apply { put("sdp", answerSdp) }
            )
            if (answerSent) {
                session.localSdpSent = true
            }
        }
    }

    suspend fun handleRemoteAnswer(peerDeviceId: String, remoteSdp: String) {
        if (peerDeviceId.isBlank() || remoteSdp.isBlank()) return
        val session = sessions[peerDeviceId] ?: return
        if (session.isClosed || !session.isInitiator) return
        val pc = session.pc ?: return

        session.mutex.withLock {
            if (session.isClosed || session.remoteDescSet) return@withLock
            val setOk = setRemoteDescriptionAsync(pc, SessionDescription(SessionDescription.Type.ANSWER, remoteSdp))
            if (setOk) {
                session.remoteDescSet = true
                flushPendingIce(session)
            }
        }
    }

    fun handleRemoteIce(peerDeviceId: String, sdpMid: String, sdpMLineIndex: Int, candidateSdp: String) {
        if (peerDeviceId.isBlank() || candidateSdp.isBlank()) return
        val session = sessions[peerDeviceId] ?: return
        if (session.isClosed) return
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidateSdp)
        if (session.remoteDescSet) {
            runCatching { session.pc?.addIceCandidate(ice) }
        } else {
            session.pendingRemoteIce.add(ice)
        }
    }

    fun closePeer(peerDeviceId: String) {
        sessions.remove(peerDeviceId)?.let { teardownSession(it) }
    }

    fun stopAll() {
        val all = sessions.values.toList()
        sessions.clear()
        all.forEach { teardownSession(it) }
        synchronized(factoryLock) {
            runCatching { factory?.dispose() }
            factory = null
        }
    }

    private fun createPeerConnection(
        pcf: PeerConnectionFactory,
        session: PeerSession
    ): PeerConnection? {
        val rtcConfig = PeerConnection.RTCConfiguration(STUN_SERVERS).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }

        return pcf.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (state == PeerConnection.IceConnectionState.FAILED ||
                    state == PeerConnection.IceConnectionState.CLOSED
                ) {
                    handleSessionDropped(session)
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (newState == PeerConnection.PeerConnectionState.FAILED ||
                    newState == PeerConnection.PeerConnectionState.CLOSED
                ) {
                    handleSessionDropped(session)
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) {
                    session.iceGatherDeferred.complete(Unit)
                }
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null || session.isClosed) return
                // Candidates gathered before SDP send are already embedded in P2P_OFFER/P2P_ANSWER.
                // Only trickle late candidates after local SDP has been sent and while still connecting.
                if (session.localSdpSent && !session.isOpen) {
                    scope.launch(Dispatchers.IO) {
                        if (!session.isClosed && session.localSdpSent && !session.isOpen) {
                            sendHandshakeSignal(
                                session.peerDeviceId,
                                SignalType.P2P_ICE,
                                JSONObject().apply {
                                    put("sdpMid", candidate.sdpMid ?: "")
                                    put("sdpMLineIndex", candidate.sdpMLineIndex)
                                    put("candidate", candidate.sdp)
                                }
                            )
                        }
                    }
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) = Unit

            override fun onDataChannel(channel: DataChannel?) {
                if (channel != null && !session.isClosed) {
                    attachDataChannel(session, channel)
                }
            }
        })
    }

    private fun attachDataChannel(session: PeerSession, channel: DataChannel) {
        session.dc = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                when (channel.state()) {
                    DataChannel.State.OPEN -> {
                        if (!session.isClosed) {
                            session.isOpen = true
                            session.openDeferred.complete(true)
                            if (session.openedNotified.compareAndSet(false, true)) {
                                scope.launch(Dispatchers.IO) {
                                    runCatching { onChannelOpened(session.peerDeviceId) }
                                }
                            }
                        }
                    }
                    DataChannel.State.CLOSING,
                    DataChannel.State.CLOSED -> {
                        handleSessionDropped(session)
                    }
                    else -> Unit
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                if (session.isClosed) return
                try {
                    val data = buffer.data
                    val bytes = ByteArray(data.remaining())
                    data.get(bytes)
                    val text = String(bytes, Charsets.UTF_8)
                    if (text.isNotBlank()) {
                        if (session.framePumpStarted.compareAndSet(false, true)) {
                            scope.launch(Dispatchers.IO) {
                                for (frame in session.incomingFrames) {
                                    if (session.isClosed) break
                                    runCatching { onChannelMessageReceived(session.peerDeviceId, frame) }
                                }
                            }
                        }
                        session.incomingFrames.trySend(text)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Error decoding P2P DataChannel frame: ${t.message}")
                }
            }
        })
        if (channel.state() == DataChannel.State.OPEN && !session.isClosed) {
            session.isOpen = true
            session.openDeferred.complete(true)
            if (session.openedNotified.compareAndSet(false, true)) {
                scope.launch(Dispatchers.IO) {
                    runCatching { onChannelOpened(session.peerDeviceId) }
                }
            }
        }
    }

    private fun handleSessionDropped(session: PeerSession) {
        if (session.isClosed) return
        session.isOpen = false
        session.openDeferred.complete(false)
        if (sessions.remove(session.peerDeviceId, session)) {
            teardownSession(session)
        }
    }

    private fun teardownSession(session: PeerSession) {
        if (session.isClosed) return
        session.isClosed = true
        session.isOpen = false
        session.openDeferred.complete(false)
        session.iceGatherDeferred.complete(Unit)
        runCatching { session.incomingFrames.close() }
        val dc = session.dc
        val pc = session.pc
        session.dc = null
        session.pc = null
        runCatching { dc?.unregisterObserver() }
        runCatching { dc?.close() }
        runCatching { dc?.dispose() }
        runCatching { pc?.close() }
        runCatching { pc?.dispose() }
    }

    private suspend fun createAndSetLocalOffer(
        pc: PeerConnection,
        session: PeerSession
    ): String? {
        val created = CompletableDeferred<SessionDescription?>()
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) { created.complete(sdp) }
            override fun onCreateFailure(error: String?) {
                AppDiagnosticsLogger.logError("P2PData", "createOffer failed: $error")
                created.complete(null)
            }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())

        val offer = withTimeoutOrNull(4_000L) { created.await() } ?: return null
        if (!setLocalDescriptionAsync(pc, offer)) return null
        withTimeoutOrNull(ICE_GATHER_CAP_MS) { session.iceGatherDeferred.await() }
        return pc.localDescription?.description ?: offer.description
    }

    private suspend fun acceptOfferAndCreateAnswer(
        pc: PeerConnection,
        session: PeerSession,
        remoteSdp: String
    ): String? {
        val remoteOk = setRemoteDescriptionAsync(pc, SessionDescription(SessionDescription.Type.OFFER, remoteSdp))
        if (!remoteOk) return null
        session.remoteDescSet = true
        flushPendingIce(session)

        val created = CompletableDeferred<SessionDescription?>()
        pc.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) { created.complete(sdp) }
            override fun onCreateFailure(error: String?) {
                AppDiagnosticsLogger.logError("P2PData", "createAnswer failed: $error")
                created.complete(null)
            }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())

        val answer = withTimeoutOrNull(4_000L) { created.await() } ?: return null
        if (!setLocalDescriptionAsync(pc, answer)) return null
        withTimeoutOrNull(ICE_GATHER_CAP_MS) { session.iceGatherDeferred.await() }
        return pc.localDescription?.description ?: answer.description
    }

    private suspend fun setLocalDescriptionAsync(pc: PeerConnection, sdp: SessionDescription): Boolean {
        val done = CompletableDeferred<Boolean>()
        pc.setLocalDescription(object : SdpObserver {
            override fun onSetSuccess() { done.complete(true) }
            override fun onSetFailure(error: String?) { done.complete(false) }
            override fun onCreateSuccess(p0: SessionDescription?) = Unit
            override fun onCreateFailure(p0: String?) = Unit
        }, sdp)
        return withTimeoutOrNull(4_000L) { done.await() } == true
    }

    private suspend fun setRemoteDescriptionAsync(pc: PeerConnection, sdp: SessionDescription): Boolean {
        val done = CompletableDeferred<Boolean>()
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() { done.complete(true) }
            override fun onSetFailure(error: String?) { done.complete(false) }
            override fun onCreateSuccess(p0: SessionDescription?) = Unit
            override fun onCreateFailure(p0: String?) = Unit
        }, sdp)
        return withTimeoutOrNull(4_000L) { done.await() } == true
    }

    private fun flushPendingIce(session: PeerSession) {
        val pc = session.pc ?: return
        val queued = session.pendingRemoteIce.toList()
        session.pendingRemoteIce.clear()
        queued.forEach { ice ->
            runCatching { pc.addIceCandidate(ice) }
        }
    }
}
