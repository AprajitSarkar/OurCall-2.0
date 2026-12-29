package com.example.call

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.util.Base64
import com.example.BuildConfig
import com.example.chat.ChatMediaStorage
import com.example.crypto.CryptoManager
import com.example.data.PulseCallRepository
import com.example.data.local.ActiveCallRecoverySnapshot
import com.example.data.local.CallDirection
import com.example.data.local.CallStatus
import com.example.data.local.CallType
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.data.local.FpsOption
import com.example.data.local.FriendEntity
import com.example.data.local.ResolutionOption
import com.example.data.local.ScreenshotCaptureMode
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.filters.FaceFilterId
import com.example.filters.VoiceFilterId
import com.example.p2p.IncomingLanCallOffer
import com.example.p2p.InviteCodeCodec
import com.example.p2p.InviteKind
import com.example.p2p.LocalNetworkSignaling
import com.example.p2p.ServerlessInvitePayload
import com.example.webrtc.VideoTelemetry
import com.example.webrtc.WebRtcCallEngine
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.EglBase
import org.webrtc.PeerConnection
import org.webrtc.VideoSink
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class CallPhase {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ENDED
}

enum class InCallMediaKind(val label: String) {
    IMAGE("Image"),
    VIDEO("Video"),
    AUDIO("Audio"),
    FILE("File")
}

enum class FrontFlashStyle(val label: String) {
    OFF("Off"),
    BORDER("Border"),
    CIRCLE("Circle"),
    SOFTBOX("Softbox");

    companion object {
        fun fromWire(value: String?): FrontFlashStyle {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: OFF
        }
    }
}

data class PeerTelemetry(
    val networkType: String = "Direct P2P",
    val batteryPercent: Int = -1,
    val isCharging: Boolean = false,
    val isInPipMode: Boolean = false,
    val isCameraEnabled: Boolean = true,
    val isFrontCamera: Boolean = true,
    val isTorchEnabled: Boolean = false,
    val frontFlashStyle: FrontFlashStyle = FrontFlashStyle.OFF,
    val frontFlashWidthDp: Float = 22f,
    val frontFlashBrightness: Float = 1.0f,
    val isMicMuted: Boolean = false,
    val isScreenSharing: Boolean = false,
    val maxCameraFps: Int = 30,
    val appVersion: String = "",
    val appVersionCode: Int = 0,
    val githubRepoSlug: String = ""
)

data class InCallPopupMedia(
    val transferId: String,
    val kind: InCallMediaKind,
    val filePath: String,
    val fileName: String,
    val mimeType: String,
    val isViewOnce: Boolean,
    val viewOnceDurationSeconds: Long = 0L,
    val senderUsername: String
)

data class PendingFileOffer(
    val transferId: String,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long,
    val isViewOnce: Boolean = false,
    val viewOnceDurationSeconds: Long = 0L,
    val senderUsername: String
)

data class ActiveInCallTransfer(
    val transferId: String,
    val fileName: String,
    val kind: InCallMediaKind,
    val transferredBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val isOutgoing: Boolean,
    val isCompactBarOnly: Boolean = false
) {
    val progress: Float
        get() = if (totalBytes > 0L) (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ActiveCallUiState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String = "",
    val callType: CallType = CallType.VIDEO,
    val direction: CallDirection = CallDirection.OUTGOING,
    val peerDeviceId: String = "",
    val peerUsername: String = "",
    val peerPublicKeyBase64: String = "",
    val safetyCode: String = "",
    val isMuted: Boolean = false,
    val isVideoEnabled: Boolean = true,
    val isFrontCamera: Boolean = true,
    val isLocalScreenSharing: Boolean = false,
    val isSystemAudioActive: Boolean = false,
    val isPrivacyShieldActive: Boolean = false,
    val hasRemoteVideo: Boolean = false,
    val hasRemoteScreenVideo: Boolean = false,
    val elapsedSeconds: Long = 0L,
    val connectedAtMillis: Long? = null,
    val activeResolution: ResolutionOption = ResolutionOption.AUTO,
    val activeFps: FpsOption = FpsOption.FPS_60,
    val cameraResolution: ResolutionOption = ResolutionOption.AUTO,
    val cameraFps: FpsOption = FpsOption.FPS_60,
    val screenShareResolution: ResolutionOption = ResolutionOption.P1080,
    val screenShareFps: FpsOption = FpsOption.FPS_60,
    val telemetry: VideoTelemetry = VideoTelemetry(),
    val peerTelemetry: PeerTelemetry = PeerTelemetry(),
    val audioRoute: AudioRouteState = AudioRouteState(),
    val callAudioVolume: Float = 1.0f,
    val screenShareAudioVolume: Float = 1.0f,
    val isServerlessQrSession: Boolean = false,
    val generatedOfferCode: String? = null,
    val generatedAnswerCode: String? = null,
    val endReasonMessage: String? = null,
    val reconnectSecondsRemaining: Int = 0,
    val inCallPopupMedia: InCallPopupMedia? = null,
    val pendingFileOffer: PendingFileOffer? = null,
    val activeInCallTransfer: ActiveInCallTransfer? = null,
    val screenshotCaptureMode: ScreenshotCaptureMode = ScreenshotCaptureMode.VIDEO_STREAM,
    val screenshotFlashEnabled: Boolean = false,
    val isLocalTorchEnabled: Boolean = false,
    val localFrontFlashStyle: FrontFlashStyle = FrontFlashStyle.OFF,
    val localFrontFlashWidthDp: Float = 22f,
    val localFrontFlashBrightness: Float = 1.0f,
    val isScreenFlashGlowing: Boolean = false,
    val isSilentModeEnabled: Boolean = false,
    val silentSessionStartedAtMillis: Long = 0L,
    val incomingSilentMessageTick: Int = 0,
    val isPeerScreenRecordingAdminAlert: Boolean = false,
    val activeFaceFilter: FaceFilterId = FaceFilterId.NONE,
    val activeVoiceFilter: VoiceFilterId = VoiceFilterId.NONE,
    val errorMessage: String? = null
)

private data class IncomingInCallBuffer(
    val transferId: String,
    val kind: InCallMediaKind,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long,
    val totalChunks: Int,
    val expectedSha256: String,
    val isViewOnce: Boolean,
    val viewOnceDurationSeconds: Long = 0L,
    val startedAt: Long,
    val chunks: ConcurrentHashMap<Int, ByteArray> = ConcurrentHashMap(),
    var receivedBytes: Long = 0L
)

private data class OutgoingPendingFile(
    val transferId: String,
    val file: File,
    val fileName: String,
    val mimeType: String,
    val isViewOnce: Boolean = false,
    val viewOnceDurationSeconds: Long = 0L
)

private data class IncomingHdPhotoBuffer(
    val requestId: String,
    val totalChunks: Int,
    val totalBytes: Long,
    val expectedSha256: String,
    val startedAtMs: Long = System.currentTimeMillis(),
    var receivedBytes: Long = 0L,
    val chunks: ConcurrentHashMap<Int, ByteArray> = ConcurrentHashMap()
)

/**
 * Coordinates WebRTC media, local LAN signaling, serverless QR/Invite handshakes,
 * multi-device audio routing, high-FPS screen sharing + system audio, remote camera control,
 * peer telemetry, in-call 4-option media/file sharing, and crash-safe call teardown.
 */
class CallSessionCoordinator(
    private val context: Context,
    private val repository: PulseCallRepository,
    private val localSignaling: LocalNetworkSignaling
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionGeneration = AtomicInteger(0)

    val webRtcEngine = WebRtcCallEngine(context)
    val audioRouteManager = AudioRouteManager(context)

    private val _callState = MutableStateFlow(ActiveCallUiState())
    val callState: StateFlow<ActiveCallUiState> = _callState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var pendingIncomingOffer: IncomingLanCallOffer? = null
    private var activeRemoteHost: String? = null
    private var activeRemotePort: Int = 0
    private var callStartedAtMillis: Long = 0L
    private var timerJob: Job? = null
    private var telemetryJob: Job? = null
    private var reconnectJob: Job? = null
    private var disconnectDebounceJob: Job? = null
    private var outgoingTransferJob: Job? = null
    private var hasSyncedRecoveryOverDc = false
    private var localInPipMode = false
    @Volatile
    private var cachedGithubRepoSlug: String = BuildConfig.GITHUB_REPO

    private val incomingInCallBuffers = ConcurrentHashMap<String, IncomingInCallBuffer>()
    private val outgoingPendingFiles = ConcurrentHashMap<String, OutgoingPendingFile>()
    private val incomingHdPhotoBuffers = ConcurrentHashMap<String, IncomingHdPhotoBuffer>()
    private val pendingHdPhotoCallbacks = ConcurrentHashMap<String, (Boolean) -> Unit>()
    private val pendingRemoteIceByCall = ConcurrentHashMap<String, MutableList<Triple<String, Int, String>>>()
    @Volatile
    private var remoteDescriptionReadyCallId: String? = null
    @Volatile
    private var cachedScreenshotMode: ScreenshotCaptureMode = ScreenshotCaptureMode.VIDEO_STREAM

    private fun isReachableRoute(host: String?, port: Int): Boolean {
        return !host.isNullOrBlank() && (port > 0 || host == LocalNetworkSignaling.RELAY_HOST)
    }

    private fun flushPendingRemoteIce(callId: String) {
        remoteDescriptionReadyCallId = callId
        val queued = pendingRemoteIceByCall.remove(callId) ?: return
        queued.forEach { (mid, mLineIndex, candidate) ->
            webRtcEngine.addRemoteIceCandidate(mid, mLineIndex, candidate)
        }
    }

    val eglBase: EglBase
        get() = webRtcEngine.eglBase

    init {
        scope.launch(Dispatchers.IO) {
            repository.settingsFlow.collect { settings ->
                cachedGithubRepoSlug = settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
                cachedScreenshotMode = settings.screenshotCaptureMode
                _callState.update {
                    it.copy(
                        screenshotCaptureMode = settings.screenshotCaptureMode,
                        screenshotFlashEnabled = settings.screenshotFlashEnabled
                    )
                }
            }
        }
        observeSignalingAndEngine()
    }

    private fun observeSignalingAndEngine() {
        // Incoming LAN call offers (supports both fresh incoming calls and 60s seamless rejoin offers)
        scope.launch {
            localSignaling.incomingCallOffers.collect { offer ->
                val cur = _callState.value
                val curPhase = cur.phase

                // Seamless auto-reattach if the SAME peer sends a rejoin offer during our 60s reconnect window
                if (offer.isRejoin &&
                    cur.peerDeviceId == offer.callerDeviceId &&
                    (curPhase == CallPhase.RECONNECTING || curPhase == CallPhase.CONNECTED || curPhase == CallPhase.CONNECTING)
                ) {
                    reconnectJob?.cancel()
                    reconnectJob = null
                    activeRemoteHost = offer.callerHost
                    activeRemotePort = offer.callerPort
                    _callState.update {
                        it.copy(
                            callId = offer.callId,
                            phase = CallPhase.CONNECTING,
                            reconnectSecondsRemaining = 0
                        )
                    }
                    scope.launch {
                        try {
                            val settings = repository.settingsFlow.first()
                            val lockedCamRes = cur.cameraResolution
                            val lockedCamFps = cur.cameraFps
                            hasSyncedRecoveryOverDc = false
                            remoteDescriptionReadyCallId = null
                            webRtcEngine.startSession(
                                isVideoCall = offer.callType == CallType.VIDEO,
                                cameraResolution = lockedCamRes,
                                cameraFps = lockedCamFps,
                                adaptiveBitrate = settings.adaptiveBitrateEnabled,
                                noiseSuppression = settings.noiseSuppressionEnabled,
                                isInitiator = false,
                                pinnedPeerDtlsFingerprint = offer.dtlsFingerprint
                            )
                            val isRelay = offer.callerHost == LocalNetworkSignaling.RELAY_HOST || offer.callerPort <= 0
                            val answerSdp = webRtcEngine.acceptOfferAndCreateAnswer(
                                remoteOfferSdp = offer.offerSdp,
                                waitForFullIce = isRelay,
                                isVideoCall = offer.callType == CallType.VIDEO
                            )
                            if (answerSdp != null) {
                                flushPendingRemoteIce(offer.callId)
                                recomputeSafetyCodeWithDtls()
                                localSignaling.sendCallAnswer(
                                    host = offer.callerHost,
                                    port = offer.callerPort,
                                    callId = offer.callId,
                                    answerSdp = answerSdp,
                                    targetDeviceId = offer.callerDeviceId,
                                    targetPublicKey = offer.callerPublicKeyBase64
                                )
                                _events.tryEmit("Reconnected with @${offer.callerUsername}")
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            AppDiagnosticsLogger.logError("Call", "Rejoin call handshake failed", t, "callId=${offer.callId}")
                            _events.tryEmit("Unable to reconnect call")
                            finalizeCall(CallStatus.COMPLETED, notifyRemote = false)
                        }
                    }
                    return@collect
                }

                if (curPhase != CallPhase.IDLE && curPhase != CallPhase.ENDED) {
                    localSignaling.sendCallEnd(
                        host = offer.callerHost,
                        port = offer.callerPort,
                        callId = offer.callId,
                        rejected = true,
                        busy = true,
                        targetDeviceId = offer.callerDeviceId,
                        targetPublicKey = offer.callerPublicKeyBase64
                    )
                    return@collect
                }
                sessionGeneration.incrementAndGet()
                pendingIncomingOffer = offer
                activeRemoteHost = offer.callerHost
                activeRemotePort = offer.callerPort
                callStartedAtMillis = System.currentTimeMillis()

                val myProfile = repository.getProfileOnce()
                val settings = repository.settingsFlow.first()
                val safety = if (myProfile != null) {
                    CryptoManager.computeSafetyCode(
                        myProfile.publicKeyBase64,
                        offer.callerPublicKeyBase64,
                        dtlsFingerprintA = "",
                        dtlsFingerprintB = offer.dtlsFingerprint
                    )
                } else ""

                _callState.value = ActiveCallUiState(
                    phase = CallPhase.INCOMING_RINGING,
                    callId = offer.callId,
                    callType = offer.callType,
                    direction = CallDirection.INCOMING,
                    peerDeviceId = offer.callerDeviceId,
                    peerUsername = offer.callerUsername,
                    peerPublicKeyBase64 = offer.callerPublicKeyBase64,
                    safetyCode = safety,
                    isVideoEnabled = offer.callType == CallType.VIDEO,
                    isPrivacyShieldActive = localSignaling.isAdmin.value && settings.secureScreenEnabled,
                    activeResolution = settings.cameraResolution,
                    activeFps = settings.cameraFps,
                    cameraResolution = settings.cameraResolution,
                    cameraFps = settings.cameraFps,
                    screenShareResolution = settings.screenShareResolution,
                    screenShareFps = settings.screenShareFps,
                    audioRoute = audioRouteManager.state.value,
                    screenshotCaptureMode = settings.screenshotCaptureMode,
                    screenshotFlashEnabled = settings.screenshotFlashEnabled
                )
                CallNotificationManager.acquireWakeLockBriefly(context, 15_000L, wakeScreen = true)
                CallNotificationManager.showIncomingNotification(
                    context = context,
                    peerUsername = offer.callerUsername,
                    callType = offer.callType,
                    peerDeviceId = offer.callerDeviceId
                )
                if (!CallNotificationManager.isIncomingCallNotificationAudible(context)) {
                    audioRouteManager.startIncomingRinging()
                } else if (localSignaling.isAppInForeground) {
                    audioRouteManager.startIncomingVibrationOnly()
                }
            }
        }

        // Remote LAN call answer
        scope.launch {
            localSignaling.remoteCallAnswers.collect { (callId, answerSdp) ->
                val cur = _callState.value
                if (cur.callId == callId && (cur.phase == CallPhase.OUTGOING_RINGING || cur.phase == CallPhase.CONNECTING || cur.phase == CallPhase.RECONNECTING)) {
                    _callState.update { it.copy(phase = CallPhase.CONNECTING) }
                    try {
                        when (webRtcEngine.setRemoteAnswerDetailed(answerSdp)) {
                            WebRtcCallEngine.SetAnswerResult.APPLIED -> {
                                flushPendingRemoteIce(callId)
                                recomputeSafetyCodeWithDtls()
                            }
                            WebRtcCallEngine.SetAnswerResult.ALREADY_APPLIED -> {
                                flushPendingRemoteIce(callId)
                            }
                            WebRtcCallEngine.SetAnswerResult.DTLS_MISMATCH -> {
                                AppDiagnosticsLogger.logError("Call", "DTLS fingerprint mismatch on remote answer", details = "callId=$callId")
                                _events.tryEmit("Security alert: DTLS fingerprint mismatch. Call aborted.")
                                endActiveCall()
                            }
                            WebRtcCallEngine.SetAnswerResult.FAILED -> {
                                AppDiagnosticsLogger.logError("Call", "Failed applying remote answer SDP", details = "callId=$callId")
                                if (_callState.value.phase != CallPhase.CONNECTED) {
                                    _events.tryEmit("Could not apply call answer. Retrying…")
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        AppDiagnosticsLogger.logError("Call", "Failed applying remote answer", t, "callId=$callId")
                        _events.tryEmit("Call connection failed. Please try again.")
                        finalizeCall(CallStatus.MISSED, notifyRemote = true)
                    }
                }
            }
        }

        // Trickle ICE candidates over LAN or Internet Relay (buffered if remote SDP isn't set yet!)
        scope.launch {
            localSignaling.remoteIceCandidates.collect { (callAndMid, candidate, mLineIndex) ->
                val parts = callAndMid.split("|", limit = 2)
                if (parts.size == 2) {
                    val iceCallId = parts[0]
                    val sdpMid = parts[1]
                    val curCallId = _callState.value.callId
                    val pendingOfferId = pendingIncomingOffer?.callId
                    if (iceCallId == curCallId && remoteDescriptionReadyCallId == iceCallId) {
                        webRtcEngine.addRemoteIceCandidate(sdpMid, mLineIndex, candidate)
                    } else if (iceCallId == curCallId || iceCallId == pendingOfferId) {
                        val queue = pendingRemoteIceByCall.getOrPut(iceCallId) {
                            java.util.Collections.synchronizedList(mutableListOf())
                        }
                        if (queue.size < 64) {
                            queue.add(Triple(sdpMid, mLineIndex, candidate))
                        }
                    }
                }
            }
        }

        // Remote hangup / explicit reject / busy (explicit "@handle" attribution)
        scope.launch {
            localSignaling.remoteCallEnded.collect { (callId, reasonPayload) ->
                val cur = _callState.value
                if (cur.callId == callId && cur.phase != CallPhase.IDLE && cur.phase != CallPhase.ENDED) {
                    val parts = reasonPayload.split("|", limit = 2)
                    val reason = parts[0]
                    val remoteHandle = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: cur.peerUsername
                    val isBusy = reason.equals("BUSY", ignoreCase = true)
                    val isRejected = reason.equals("REJECTED", ignoreCase = true) || isBusy
                    val notice = when {
                        isBusy -> "@$remoteHandle is busy on another call"
                        isRejected -> "Call rejected by @$remoteHandle"
                        else -> "Ended by @$remoteHandle"
                    }
                    finalizeCall(
                        status = if (isRejected) CallStatus.DECLINED else if (cur.phase == CallPhase.CONNECTED || cur.phase == CallPhase.RECONNECTING) CallStatus.COMPLETED else CallStatus.MISSED,
                        notifyRemote = false,
                        endNotice = notice
                    )
                }
            }
        }

        // Local ICE candidates -> LAN or Internet Relay (double-encrypted inside per-peer envelope)
        scope.launch {
            webRtcEngine.localIceCandidates.collect { candidate ->
                val host = activeRemoteHost
                val port = activeRemotePort
                val cur = _callState.value
                if (!cur.isServerlessQrSession && isReachableRoute(host, port) && cur.callId.isNotBlank()) {
                    localSignaling.sendIceCandidate(
                        host = host!!,
                        port = port,
                        callId = cur.callId,
                        sdpMid = candidate.sdpMid ?: "0",
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidateSdp = candidate.sdp,
                        targetDeviceId = cur.peerDeviceId,
                        targetPublicKey = cur.peerPublicKeyBase64
                    )
                }
            }
        }

        // WebRTC connection state transitions (with 60-second automatic reconnect grace window)
        scope.launch {
            webRtcEngine.connectionState.collect { pcState ->
                val cur = _callState.value
                if (cur.phase == CallPhase.IDLE || cur.phase == CallPhase.ENDED) return@collect
                when (pcState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> {
                        disconnectDebounceJob?.cancel()
                        disconnectDebounceJob = null
                        reconnectJob?.cancel()
                        reconnectJob = null
                        audioRouteManager.ensureActiveRoute()
                        val wasReconnecting = cur.phase == CallPhase.RECONNECTING
                        if (cur.phase != CallPhase.CONNECTED) {
                            val now = cur.connectedAtMillis ?: System.currentTimeMillis()
                            _callState.update {
                                it.copy(
                                    phase = CallPhase.CONNECTED,
                                    connectedAtMillis = now,
                                    reconnectSecondsRemaining = 0
                                )
                            }
                            recomputeSafetyCodeWithDtls()
                            persistActiveRecoverySnapshot()
                            startTimer()
                            syncOngoingNotification()
                            if (wasReconnecting) {
                                _events.tryEmit("Call reconnected with @${cur.peerUsername}")
                            }
                        }
                    }
                    PeerConnection.PeerConnectionState.DISCONNECTED -> {
                        if (cur.phase == CallPhase.CONNECTED && disconnectDebounceJob?.isActive != true) {
                            val gen = sessionGeneration.get()
                            disconnectDebounceJob = scope.launch {
                                // Brief mobile/Wi-Fi packet blips self-recover without needing UI churn or teardown
                                delay(1500L)
                                if (sessionGeneration.get() != gen || _callState.value.phase != CallPhase.CONNECTED) return@launch
                                if (webRtcEngine.connectionState.value != PeerConnection.PeerConnectionState.CONNECTED) {
                                    webRtcEngine.restartIce()
                                }
                                delay(2000L)
                                if (sessionGeneration.get() != gen || _callState.value.phase != CallPhase.CONNECTED) return@launch
                                if (webRtcEngine.connectionState.value != PeerConnection.PeerConnectionState.CONNECTED) {
                                    if (_callState.value.isServerlessQrSession) {
                                        finalizeCall(CallStatus.COMPLETED, notifyRemote = false, endNotice = "Connection lost")
                                    } else {
                                        beginReconnectGraceWindow()
                                    }
                                }
                            }
                        }
                    }
                    PeerConnection.PeerConnectionState.FAILED -> {
                        disconnectDebounceJob?.cancel()
                        disconnectDebounceJob = null
                        if (cur.phase == CallPhase.CONNECTED) {
                            if (cur.isServerlessQrSession) {
                                finalizeCall(CallStatus.COMPLETED, notifyRemote = false, endNotice = "Connection lost")
                            } else {
                                beginReconnectGraceWindow()
                            }
                        }
                    }
                    else -> {}
                }
            }
        }

        // Engine state mirrors
        scope.launch {
            webRtcEngine.hasRemoteVideo.collect { hasVideo ->
                _callState.update { it.copy(hasRemoteVideo = hasVideo) }
            }
        }
        scope.launch {
            webRtcEngine.hasRemoteScreenVideo.collect { hasScreen ->
                _callState.update { it.copy(hasRemoteScreenVideo = hasScreen) }
            }
        }
        scope.launch {
            webRtcEngine.isFrontCamera.collect { isFront ->
                _callState.update { st ->
                    st.copy(
                        isFrontCamera = isFront,
                        localFrontFlashStyle = if (!isFront) FrontFlashStyle.OFF else st.localFrontFlashStyle
                    )
                }
                scope.launch(Dispatchers.IO) { pushTelemetryOnce() }
            }
        }
        scope.launch {
            webRtcEngine.isBackTorchEnabled.collect { torchOn ->
                _callState.update { it.copy(isLocalTorchEnabled = torchOn) }
                scope.launch(Dispatchers.IO) { pushTelemetryOnce() }
            }
        }
        scope.launch {
            webRtcEngine.isScreenSharing.collect { sharing ->
                _callState.update { it.copy(isLocalScreenSharing = sharing) }
            }
        }
        scope.launch {
            webRtcEngine.systemAudioMixer.isCapturingSystemAudio.collect { sysAudio ->
                _callState.update { it.copy(isSystemAudioActive = sysAudio) }
            }
        }
        scope.launch {
            webRtcEngine.videoTelemetry.collect { telemetry ->
                _callState.update { it.copy(telemetry = telemetry) }
            }
        }
        audioRouteManager.onAudioFocusRestored = {
            val ph = _callState.value.phase
            if (ph == CallPhase.CONNECTED || ph == CallPhase.CONNECTING || ph == CallPhase.RECONNECTING) {
                webRtcEngine.restoreRemoteAudioPlayback()
                webRtcEngine.systemAudioMixer.setPreferredOutputDevice(
                    audioRouteManager.getPreferredMediaOutputDevice()
                )
            }
        }

        scope.launch {
            audioRouteManager.state.collect { route ->
                _callState.update { it.copy(audioRoute = route) }
                webRtcEngine.systemAudioMixer.setPreferredOutputDevice(
                    audioRouteManager.getPreferredMediaOutputDevice()
                )
                if (_callState.value.phase == CallPhase.CONNECTED || _callState.value.phase == CallPhase.OUTGOING_RINGING) {
                    syncOngoingNotification()
                }
            }
        }

        // Encrypted WebRTC DataChannel open -> recovery probe + peer telemetry heartbeat
        scope.launch {
            webRtcEngine.isDataChannelOpen.collect { open ->
                if (open) {
                    if (!hasSyncedRecoveryOverDc) {
                        hasSyncedRecoveryOverDc = true
                        sendEncryptedDataChannelProbe()
                    }
                    startTelemetryLoop()
                } else {
                    telemetryJob?.cancel()
                    telemetryJob = null
                }
            }
        }

        // Incoming encrypted WebRTC DataChannel messages (STRICTLY SEQUENTIAL on IO dispatcher — never out-of-order!)
        scope.launch(Dispatchers.IO) {
            webRtcEngine.dataChannelMessages.collect { rawCipher ->
                handleEncryptedDataChannelMessage(rawCipher)
            }
        }
    }

    fun startDirectFriendCall(friend: FriendEntity, callType: CallType) {
        scope.launch {
            val discovered = localSignaling.discoveredPeers.value[friend.friendDeviceId]
            val rawHost = discovered?.hostAddress ?: friend.lastHostAddress.orEmpty()
            val rawPort = discovered?.port ?: friend.lastPort
            val hasValidLan = rawHost.isNotBlank() && rawHost != com.example.p2p.LocalNetworkSignaling.RELAY_HOST && rawPort > 0
            val targetHost = if (hasValidLan) rawHost else com.example.p2p.LocalNetworkSignaling.RELAY_HOST
            val targetPort = if (hasValidLan) rawPort else 0

            sessionGeneration.incrementAndGet()
            val myProfile = repository.getProfileOnce() ?: return@launch
            val settings = repository.settingsFlow.first()
            val callId = UUID.randomUUID().toString()
            activeRemoteHost = targetHost
            activeRemotePort = targetPort
            callStartedAtMillis = System.currentTimeMillis()
            hasSyncedRecoveryOverDc = false

            runCatching {
                audioRouteManager.startForCall(
                    defaultToSpeaker = callType == CallType.VIDEO,
                    preferredOutputType = AudioEndpointType.entries.firstOrNull { it.name == settings.preferredAudioOutputType }
                )
            }
            val baseSafety = CryptoManager.computeSafetyCode(myProfile.publicKeyBase64, friend.publicKeyBase64)
            _callState.value = ActiveCallUiState(
                phase = CallPhase.OUTGOING_RINGING,
                callId = callId,
                callType = callType,
                direction = CallDirection.OUTGOING,
                peerDeviceId = friend.friendDeviceId,
                peerUsername = friend.username,
                peerPublicKeyBase64 = friend.publicKeyBase64,
                safetyCode = baseSafety,
                isVideoEnabled = callType == CallType.VIDEO,
                isPrivacyShieldActive = localSignaling.isAdmin.value && settings.secureScreenEnabled,
                activeResolution = settings.cameraResolution,
                activeFps = settings.cameraFps,
                cameraResolution = settings.cameraResolution,
                cameraFps = settings.cameraFps,
                screenShareResolution = settings.screenShareResolution,
                screenShareFps = settings.screenShareFps,
                audioRoute = audioRouteManager.state.value,
                screenshotCaptureMode = settings.screenshotCaptureMode,
                screenshotFlashEnabled = settings.screenshotFlashEnabled
            )

            remoteDescriptionReadyCallId = null
            pendingRemoteIceByCall.remove(callId)
            try {
                webRtcEngine.startSession(
                    isVideoCall = callType == CallType.VIDEO,
                    cameraResolution = settings.cameraResolution,
                    cameraFps = settings.cameraFps,
                    adaptiveBitrate = settings.adaptiveBitrateEnabled,
                    noiseSuppression = settings.noiseSuppressionEnabled,
                    isInitiator = true
                )

                val offerSdp = webRtcEngine.createOffer(
                    waitForFullIce = true,
                    isVideoCall = callType == CallType.VIDEO
                )
                if (offerSdp == null) {
                    _events.tryEmit("Unable to initialize encrypted WebRTC session")
                    finalizeCall(CallStatus.MISSED, notifyRemote = false)
                    return@launch
                }

                localSignaling.sendCallOffer(
                    host = targetHost,
                    port = targetPort,
                    callId = callId,
                    callType = callType,
                    offerSdp = offerSdp,
                    targetDeviceId = friend.friendDeviceId,
                    targetPublicKey = friend.publicKeyBase64,
                    isRejoin = false
                )
                syncOngoingNotification()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppDiagnosticsLogger.logError("Call", "Failed starting outgoing call", t, "callId=$callId")
                _events.tryEmit("Unable to start call. Please try again.")
                finalizeCall(CallStatus.MISSED, notifyRemote = false)
            }
        }
    }

    /**
     * Rejoins a call within the 60-second recovery window after an unexpected app restart/process kill.
     */
    fun rejoinCallFromRecovery(snapshot: ActiveCallRecoverySnapshot) {
        scope.launch {
            repository.clearActiveCallRecovery()
            val discovered = localSignaling.discoveredPeers.value[snapshot.peerDeviceId]
            val targetHost = discovered?.hostAddress ?: snapshot.hostAddress
            val targetPort = discovered?.port ?: snapshot.port
            if (!isReachableRoute(targetHost, targetPort)) {
                _events.tryEmit("Unable to reach @${snapshot.peerUsername} to rejoin call")
                return@launch
            }
            val friend = repository.friendsFlow.first().firstOrNull { it.friendDeviceId == snapshot.peerDeviceId }
            val peerPub = discovered?.publicKeyBase64?.takeIf { it.isNotBlank() }
                ?: friend?.publicKeyBase64.orEmpty()
            sessionGeneration.incrementAndGet()
            val myProfile = repository.getProfileOnce() ?: return@launch
            val settings = repository.settingsFlow.first()
            activeRemoteHost = targetHost
            activeRemotePort = targetPort
            callStartedAtMillis = System.currentTimeMillis()
            hasSyncedRecoveryOverDc = false

            audioRouteManager.startForCall(
                defaultToSpeaker = snapshot.callType == CallType.VIDEO,
                preferredOutputType = AudioEndpointType.entries.firstOrNull { it.name == settings.preferredAudioOutputType }
            )
            val baseSafety = if (peerPub.isNotBlank()) {
                CryptoManager.computeSafetyCode(myProfile.publicKeyBase64, peerPub)
            } else ""
            _callState.value = ActiveCallUiState(
                phase = CallPhase.RECONNECTING,
                callId = snapshot.callId,
                callType = snapshot.callType,
                direction = CallDirection.OUTGOING,
                peerDeviceId = snapshot.peerDeviceId,
                peerUsername = snapshot.peerUsername,
                peerPublicKeyBase64 = peerPub,
                safetyCode = baseSafety,
                isVideoEnabled = snapshot.callType == CallType.VIDEO,
                isPrivacyShieldActive = localSignaling.isAdmin.value && settings.secureScreenEnabled,
                activeResolution = settings.cameraResolution,
                activeFps = settings.cameraFps,
                cameraResolution = settings.cameraResolution,
                cameraFps = settings.cameraFps,
                screenShareResolution = settings.screenShareResolution,
                screenShareFps = settings.screenShareFps,
                audioRoute = audioRouteManager.state.value,
                reconnectSecondsRemaining = 30,
                screenshotCaptureMode = settings.screenshotCaptureMode,
                screenshotFlashEnabled = settings.screenshotFlashEnabled
            )

            remoteDescriptionReadyCallId = null
            try {
                webRtcEngine.startSession(
                    isVideoCall = snapshot.callType == CallType.VIDEO,
                    cameraResolution = settings.cameraResolution,
                    cameraFps = settings.cameraFps,
                    adaptiveBitrate = settings.adaptiveBitrateEnabled,
                    noiseSuppression = settings.noiseSuppressionEnabled,
                    isInitiator = true
                )
                val offerSdp = webRtcEngine.createOffer(waitForFullIce = true, isVideoCall = snapshot.callType == CallType.VIDEO)
                if (offerSdp == null) {
                    AppDiagnosticsLogger.logError("Call", "Failed to create rejoin WebRTC offer")
                    finalizeCall(CallStatus.COMPLETED, notifyRemote = false)
                    return@launch
                }
                localSignaling.sendCallOffer(
                    host = targetHost,
                    port = targetPort,
                    callId = snapshot.callId,
                    callType = snapshot.callType,
                    offerSdp = offerSdp,
                    targetDeviceId = snapshot.peerDeviceId,
                    targetPublicKey = peerPub,
                    isRejoin = true
                )
                syncOngoingNotification()
                beginReconnectGraceWindow(initialSeconds = 30, sendInitialOffer = false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppDiagnosticsLogger.logError("Call", "Failed rejoining recovered call", t, "callId=${snapshot.callId}")
                _events.tryEmit("Unable to rejoin call")
                finalizeCall(CallStatus.COMPLETED, notifyRemote = false)
            }
        }
    }

    /**
     * Explicitly declines rejoining a recovered call and notifies the remote peer so they see "Ended by @username".
     */
    fun declineCallRecovery(snapshot: ActiveCallRecoverySnapshot) {
        scope.launch {
            repository.clearActiveCallRecovery()
            val discovered = localSignaling.discoveredPeers.value[snapshot.peerDeviceId]
            val targetHost = discovered?.hostAddress ?: snapshot.hostAddress
            val targetPort = discovered?.port ?: snapshot.port
            val friend = repository.friendsFlow.first().firstOrNull { it.friendDeviceId == snapshot.peerDeviceId }
            val peerPub = discovered?.publicKeyBase64?.takeIf { it.isNotBlank() }
                ?: friend?.publicKeyBase64.orEmpty()
            if (isReachableRoute(targetHost, targetPort)) {
                localSignaling.sendCallEnd(
                    host = targetHost,
                    port = targetPort,
                    callId = snapshot.callId,
                    rejected = false,
                    targetDeviceId = snapshot.peerDeviceId,
                    targetPublicKey = peerPub
                )
            }
        }
    }

    fun acceptIncomingLanCall() {
        val offer = pendingIncomingOffer ?: return
        pendingIncomingOffer = null
        audioRouteManager.stopIncomingRinging()
        CallNotificationManager.cancelIncomingNotification(context)

        scope.launch {
            try {
                val settings = repository.settingsFlow.first()
                hasSyncedRecoveryOverDc = false
                remoteDescriptionReadyCallId = null
                audioRouteManager.startForCall(
                    defaultToSpeaker = offer.callType == CallType.VIDEO,
                    preferredOutputType = AudioEndpointType.entries.firstOrNull { it.name == settings.preferredAudioOutputType }
                )

                _callState.update { it.copy(phase = CallPhase.CONNECTING) }
                webRtcEngine.startSession(
                    isVideoCall = offer.callType == CallType.VIDEO,
                    cameraResolution = settings.cameraResolution,
                    cameraFps = settings.cameraFps,
                    adaptiveBitrate = settings.adaptiveBitrateEnabled,
                    noiseSuppression = settings.noiseSuppressionEnabled,
                    isInitiator = false,
                    pinnedPeerDtlsFingerprint = offer.dtlsFingerprint
                )
                val answerSdp = webRtcEngine.acceptOfferAndCreateAnswer(
                    remoteOfferSdp = offer.offerSdp,
                    waitForFullIce = true,
                    isVideoCall = offer.callType == CallType.VIDEO
                )
                if (answerSdp == null) {
                    _events.tryEmit("Call handshake verification failed")
                    finalizeCall(CallStatus.DECLINED, notifyRemote = true)
                    return@launch
                }
                flushPendingRemoteIce(offer.callId)
                recomputeSafetyCodeWithDtls()
                localSignaling.sendCallAnswer(
                    host = offer.callerHost,
                    port = offer.callerPort,
                    callId = offer.callId,
                    answerSdp = answerSdp,
                    targetDeviceId = offer.callerDeviceId,
                    targetPublicKey = offer.callerPublicKeyBase64
                )
                syncOngoingNotification()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppDiagnosticsLogger.logError("Call", "Failed accepting incoming call", t, "callId=${offer.callId}")
                _events.tryEmit("Unable to join call. Please try again.")
                finalizeCall(CallStatus.DECLINED, notifyRemote = true)
            }
        }
    }

    fun declineIncomingCall() {
        val offer = pendingIncomingOffer
        pendingIncomingOffer = null
        audioRouteManager.stopIncomingRinging()
        CallNotificationManager.cancelIncomingNotification(context)
        if (offer != null) {
            localSignaling.sendCallEnd(
                host = offer.callerHost,
                port = offer.callerPort,
                callId = offer.callId,
                rejected = true,
                targetDeviceId = offer.callerDeviceId,
                targetPublicKey = offer.callerPublicKeyBase64
            )
        }
        finalizeCall(CallStatus.DECLINED, notifyRemote = false)
    }

    // =========================================================================
    // SERVERLESS CROSS-NETWORK QR / INVITE CODE HANDSHAKE
    // =========================================================================

    suspend fun createServerlessInviteOffer(callType: CallType): String? {
        sessionGeneration.incrementAndGet()
        val profile = repository.getProfileOnce() ?: return null
        val settings = repository.settingsFlow.first()
        val callId = UUID.randomUUID().toString()
        callStartedAtMillis = System.currentTimeMillis()
        hasSyncedRecoveryOverDc = false
        activeRemoteHost = null
        activeRemotePort = 0

        audioRouteManager.startForCall(
            defaultToSpeaker = callType == CallType.VIDEO,
            preferredOutputType = AudioEndpointType.entries.firstOrNull { it.name == settings.preferredAudioOutputType }
        )
        webRtcEngine.startSession(
            isVideoCall = callType == CallType.VIDEO,
            cameraResolution = settings.cameraResolution,
            cameraFps = settings.cameraFps,
            adaptiveBitrate = settings.adaptiveBitrateEnabled,
            noiseSuppression = settings.noiseSuppressionEnabled,
            isInitiator = true
        )
        val fullOfferSdp = webRtcEngine.createOffer(waitForFullIce = true, isVideoCall = callType == CallType.VIDEO)
            ?: return null

        val signedCode = InviteCodeCodec.encodeSignedInvite(
            kind = InviteKind.OFFER,
            callId = callId,
            callType = callType,
            deviceId = profile.deviceId,
            username = profile.username,
            publicKeyBase64 = profile.publicKeyBase64,
            privateKeyBase64 = profile.privateKeyBase64,
            sdp = fullOfferSdp
        )

        _callState.value = ActiveCallUiState(
            phase = CallPhase.OUTGOING_RINGING,
            callId = callId,
            callType = callType,
            direction = CallDirection.OUTGOING,
            peerUsername = "Awaiting Reply Code…",
            isVideoEnabled = callType == CallType.VIDEO,
            isPrivacyShieldActive = localSignaling.isAdmin.value && settings.secureScreenEnabled,
            activeResolution = settings.cameraResolution,
            activeFps = settings.cameraFps,
            cameraResolution = settings.cameraResolution,
            cameraFps = settings.cameraFps,
            screenShareResolution = settings.screenShareResolution,
            screenShareFps = settings.screenShareFps,
            audioRoute = audioRouteManager.state.value,
            isServerlessQrSession = true,
            generatedOfferCode = signedCode,
            screenshotCaptureMode = settings.screenshotCaptureMode,
            screenshotFlashEnabled = settings.screenshotFlashEnabled
        )
        return signedCode
    }

    suspend fun acceptServerlessInviteOffer(offer: ServerlessInvitePayload): String? {
        sessionGeneration.incrementAndGet()
        val profile = repository.getProfileOnce() ?: return null
        val settings = repository.settingsFlow.first()
        callStartedAtMillis = System.currentTimeMillis()
        hasSyncedRecoveryOverDc = false
        activeRemoteHost = null
        activeRemotePort = 0

        val friend = repository.upsertFriend(
            friendDeviceId = offer.deviceId,
            username = offer.username,
            peerPublicKeyBase64 = offer.publicKeyBase64
        )

        audioRouteManager.startForCall(
            defaultToSpeaker = offer.callType == CallType.VIDEO,
            preferredOutputType = AudioEndpointType.entries.firstOrNull { it.name == settings.preferredAudioOutputType }
        )
        webRtcEngine.startSession(
            isVideoCall = offer.callType == CallType.VIDEO,
            cameraResolution = settings.cameraResolution,
            cameraFps = settings.cameraFps,
            adaptiveBitrate = settings.adaptiveBitrateEnabled,
            noiseSuppression = settings.noiseSuppressionEnabled,
            isInitiator = false,
            pinnedPeerDtlsFingerprint = offer.dtlsFingerprint
        )

        val fullAnswerSdp = webRtcEngine.acceptOfferAndCreateAnswer(
            remoteOfferSdp = offer.sdp,
            waitForFullIce = true,
            isVideoCall = offer.callType == CallType.VIDEO
        ) ?: return null

        val replyCode = InviteCodeCodec.encodeSignedInvite(
            kind = InviteKind.ANSWER,
            callId = offer.callId,
            callType = offer.callType,
            deviceId = profile.deviceId,
            username = profile.username,
            publicKeyBase64 = profile.publicKeyBase64,
            privateKeyBase64 = profile.privateKeyBase64,
            sdp = fullAnswerSdp
        )

        val safety = CryptoManager.computeSafetyCode(
            profile.publicKeyBase64,
            offer.publicKeyBase64,
            webRtcEngine.localDtlsFingerprint,
            webRtcEngine.remoteDtlsFingerprint
        )

        _callState.value = ActiveCallUiState(
            phase = CallPhase.CONNECTING,
            callId = offer.callId,
            callType = offer.callType,
            direction = CallDirection.INCOMING,
            peerDeviceId = friend.friendDeviceId,
            peerUsername = friend.username,
            peerPublicKeyBase64 = friend.publicKeyBase64,
            safetyCode = safety,
            isVideoEnabled = offer.callType == CallType.VIDEO,
            isPrivacyShieldActive = localSignaling.isAdmin.value && settings.secureScreenEnabled,
            activeResolution = settings.cameraResolution,
            activeFps = settings.cameraFps,
            cameraResolution = settings.cameraResolution,
            cameraFps = settings.cameraFps,
            screenShareResolution = settings.screenShareResolution,
            screenShareFps = settings.screenShareFps,
            audioRoute = audioRouteManager.state.value,
            isServerlessQrSession = true,
            generatedAnswerCode = replyCode,
            screenshotCaptureMode = settings.screenshotCaptureMode,
            screenshotFlashEnabled = settings.screenshotFlashEnabled
        )
        syncOngoingNotification()
        return replyCode
    }

    suspend fun applyServerlessReplyAnswer(answer: ServerlessInvitePayload): Boolean {
        val profile = repository.getProfileOnce() ?: return false
        val cur = _callState.value
        if (cur.callId.isBlank() || answer.callId != cur.callId) return false

        val ok = webRtcEngine.setRemoteAnswer(answer.sdp, expectedDtlsFp = answer.dtlsFingerprint)
        if (!ok) return false

        val friend = repository.upsertFriend(
            friendDeviceId = answer.deviceId,
            username = answer.username,
            peerPublicKeyBase64 = answer.publicKeyBase64
        )
        val safety = CryptoManager.computeSafetyCode(
            profile.publicKeyBase64,
            answer.publicKeyBase64,
            webRtcEngine.localDtlsFingerprint,
            webRtcEngine.remoteDtlsFingerprint
        )

        _callState.update {
            it.copy(
                phase = CallPhase.CONNECTING,
                peerDeviceId = friend.friendDeviceId,
                peerUsername = friend.username,
                peerPublicKeyBase64 = friend.publicKeyBase64,
                safetyCode = safety
            )
        }
        syncOngoingNotification()
        return true
    }

    // =========================================================================
    // LIVE CALL CONTROLS, SCREEN SHARING, REMOTE CAMERA & QUALITY
    // =========================================================================

    fun toggleMute() {
        val nextMuted = !_callState.value.isMuted
        audioRouteManager.setUserMicMuted(nextMuted)
        webRtcEngine.setAudioMuted(nextMuted)
        _callState.update { it.copy(isMuted = nextMuted) }
        syncOngoingNotification()
        scope.launch(Dispatchers.IO) {
            pushTelemetryOnce()
        }
    }

    fun toggleSpeaker() {
        audioRouteManager.toggleSpeaker()
        val routeState = audioRouteManager.state.value
        _callState.update { it.copy(audioRoute = routeState) }
        routeState.activeEndpoint?.type?.name?.let { savedType ->
            scope.launch(Dispatchers.IO) { repository.setPreferredAudioOutputType(savedType) }
        }
        syncOngoingNotification()
    }

    fun selectAudioEndpoint(endpointId: Int) {
        audioRouteManager.selectEndpoint(endpointId)
        val routeState = audioRouteManager.state.value
        _callState.update { it.copy(audioRoute = routeState) }
        routeState.activeEndpoint?.type?.name?.let { savedType ->
            scope.launch(Dispatchers.IO) { repository.setPreferredAudioOutputType(savedType) }
        }
        syncOngoingNotification()
    }

    fun setCallAudioVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1.5f)
        webRtcEngine.setRemoteCallAudioVolume(clamped)
        _callState.update { it.copy(callAudioVolume = clamped) }
    }

    fun setScreenShareAudioVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1.5f)
        webRtcEngine.setScreenShareAudioVolume(clamped)
        _callState.update { it.copy(screenShareAudioVolume = clamped) }
    }

    fun toggleVideo() {
        val nextEnabled = !_callState.value.isVideoEnabled
        webRtcEngine.setVideoEnabled(nextEnabled)
        _callState.update { it.copy(isVideoEnabled = nextEnabled) }
        scope.launch(Dispatchers.IO) {
            pushTelemetryOnce()
        }
    }

    fun setScreenshotCaptureMode(mode: ScreenshotCaptureMode) {
        cachedScreenshotMode = mode
        _callState.update { it.copy(screenshotCaptureMode = mode) }
        scope.launch(Dispatchers.IO) {
            repository.setScreenshotCaptureMode(mode)
        }
        _events.tryEmit("Screenshot mode: ${mode.label}")
    }

    fun setScreenshotFlashEnabled(enabled: Boolean) {
        _callState.update { it.copy(screenshotFlashEnabled = enabled) }
        scope.launch(Dispatchers.IO) {
            repository.setScreenshotFlashEnabled(enabled)
        }
        _events.tryEmit(if (enabled) "Camera photo flash ON" else "Camera photo flash OFF")
    }

    fun toggleScreenshotFlash() {
        setScreenshotFlashEnabled(!_callState.value.screenshotFlashEnabled)
    }

    fun switchCamera() {
        webRtcEngine.switchCamera()
    }

    fun setFaceFilter(filter: FaceFilterId) {
        webRtcEngine.setFaceFilter(filter)
        _callState.update { it.copy(activeFaceFilter = filter) }
    }

    fun setVoiceFilter(filter: VoiceFilterId) {
        webRtcEngine.setVoiceFilter(filter)
        _callState.update { it.copy(activeVoiceFilter = filter) }
    }

    fun togglePrivacyShield() {
        if (!localSignaling.isAdmin.value) return
        val nextEnabled = !_callState.value.isPrivacyShieldActive
        _callState.update { it.copy(isPrivacyShieldActive = nextEnabled) }
        if (webRtcEngine.isDataChannelOpen.value) {
            sendEncryptedJson(JSONObject().apply {
                put("kind", "CONTROL_COMMAND")
                put("cmd", "SET_PRIVACY_SHIELD")
                put("enabled", nextEnabled)
            })
        }
        _events.tryEmit(
            if (nextEnabled) "Privacy Shield enabled for this call"
            else "Privacy Shield turned off"
        )
    }

    fun toggleSilentMode() {
        val nowMs = System.currentTimeMillis()
        val nextEnabled = !_callState.value.isSilentModeEnabled
        _callState.update { st ->
            st.copy(
                isSilentModeEnabled = nextEnabled,
                silentSessionStartedAtMillis = if (nextEnabled && st.silentSessionStartedAtMillis == 0L) {
                    nowMs
                } else {
                    st.silentSessionStartedAtMillis
                }
            )
        }
        if (webRtcEngine.isDataChannelOpen.value) {
            sendEncryptedJson(JSONObject().apply {
                put("kind", "CONTROL_COMMAND")
                put("cmd", "SET_SILENT_MODE")
                put("enabled", nextEnabled)
            })
        }
        _events.tryEmit(
            if (nextEnabled) "Silent Mode ON for both — tap screen to chat"
            else "Silent Mode OFF for both"
        )
    }

    /**
     * Sends an in-call Silent Mode message DIRECTLY over the active encrypted WebRTC Call DataChannel
     * for instant (<50ms) delivery with green double-ticks, persisting to Room on both devices.
     * Falls back to LocalNetworkSignaling if the Call DataChannel is not open yet.
     */
    fun sendSilentChatMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val cur = _callState.value
        val peerId = cur.peerDeviceId
        if (peerId.isBlank()) return

        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val nowMs = System.currentTimeMillis()
            val msgId = UUID.randomUUID().toString()
            if (cur.silentSessionStartedAtMillis == 0L) {
                _callState.update { st ->
                    if (st.silentSessionStartedAtMillis == 0L) {
                        st.copy(silentSessionStartedAtMillis = nowMs - 500L)
                    } else st
                }
            }

            if (webRtcEngine.isDataChannelOpen.value) {
                val entity = ChatMessageEntity(
                    messageId = msgId,
                    peerDeviceId = peerId,
                    senderDeviceId = profile.deviceId,
                    isOutgoing = true,
                    messageType = ChatMessageType.TEXT.name,
                    textContent = trimmed,
                    deliveryStatus = ChatDeliveryStatus.SENT.name,
                    isUnread = false,
                    createdAt = nowMs
                )
                repository.saveChatMessage(entity)
                val sent = sendEncryptedJson(JSONObject().apply {
                    put("kind", "SILENT_CHAT_MSG")
                    put("messageId", msgId)
                    put("text", trimmed)
                    put("createdAt", nowMs)
                })
                if (!sent) {
                    localSignaling.sendChatText(peerId, trimmed)
                }
            } else {
                localSignaling.sendChatText(peerId, trimmed)
            }
        }
    }

    fun notifySilentChatMessageSent() {
        if (webRtcEngine.isDataChannelOpen.value) {
            sendEncryptedJson(JSONObject().apply {
                put("kind", "CONTROL_COMMAND")
                put("cmd", "SILENT_CHAT_NOTIFY")
            })
        }
    }

    fun onAppForegrounded() {
        webRtcEngine.ensureCameraActiveOnForeground()
    }

    fun setLocalPipMode(inPip: Boolean) {
        if (localInPipMode != inPip) {
            localInPipMode = inPip
            if (!inPip) {
                webRtcEngine.ensureCameraActiveOnForeground()
            }
            scope.launch(Dispatchers.IO) {
                pushTelemetryOnce()
            }
        }
    }

    /**
     * Controls the OTHER peer's outgoing camera stream quality & FPS over the encrypted DataChannel.
     * The remote device automatically caps FPS to its true Camera2 lens max (e.g. 30 or 60 FPS).
     */
    fun updateCameraQuality(resolution: ResolutionOption, fps: FpsOption) {
        scope.launch {
            repository.setCameraResolution(resolution)
            repository.setCameraFps(fps)
            val peerMax = _callState.value.peerTelemetry.maxCameraFps.coerceIn(15, 120)
            val effectiveTargetFps = fps.fps.coerceAtMost(peerMax)
            _callState.update {
                it.copy(
                    cameraResolution = resolution,
                    cameraFps = fps,
                    activeResolution = if (!it.isLocalScreenSharing) resolution else it.activeResolution,
                    activeFps = if (!it.isLocalScreenSharing) fps else it.activeFps
                )
            }
            if (webRtcEngine.isDataChannelOpen.value) {
                sendEncryptedJson(JSONObject().apply {
                    put("kind", "CONTROL_COMMAND")
                    put("cmd", "SET_REMOTE_CAMERA_QUALITY")
                    put("resolution", resolution.name)
                    put("fps", fps.fps)
                })
                val mode = if (resolution == ResolutionOption.AUTO) "Auto" else resolution.label
                val peerName = _callState.value.peerUsername
                val fpsNote = if (fps.fps > peerMax) "${effectiveTargetFps} FPS (device max)" else "${fps.fps} FPS"
                _events.tryEmit("Set @$peerName's camera to $mode • $fpsNote")
            } else {
                // Before DataChannel opens, also update local fallback settings
                val settings = repository.settingsFlow.first()
                webRtcEngine.updateCameraQuality(resolution, fps, settings.adaptiveBitrateEnabled)
                val mode = if (resolution == ResolutionOption.AUTO) "Auto" else resolution.label
                _events.tryEmit("Camera quality: $mode • ${fps.label}")
            }
        }
    }

    fun updateScreenShareQuality(resolution: ResolutionOption, fps: FpsOption) {
        scope.launch {
            val settings = repository.settingsFlow.first()
            repository.setScreenShareResolution(resolution)
            repository.setScreenShareFps(fps)
            webRtcEngine.updateScreenShareQuality(resolution, fps, settings.adaptiveBitrateEnabled)
            _callState.update {
                it.copy(
                    screenShareResolution = resolution,
                    screenShareFps = fps,
                    activeResolution = if (it.isLocalScreenSharing) resolution else it.activeResolution,
                    activeFps = if (it.isLocalScreenSharing) fps else it.activeFps
                )
            }
            val mode = if (resolution == ResolutionOption.AUTO) "Auto" else "Locked ${resolution.label}"
            _events.tryEmit("Screen share quality: $mode • ${fps.label}")
        }
    }

    @Volatile
    private var isStartingScreenShare: Boolean = false

    fun startScreenShare(
        projectionIntent: Intent,
        resultCode: Int = android.app.Activity.RESULT_OK
    ) {
        scope.launch {
            val cur = _callState.value
            if (cur.phase != CallPhase.CONNECTED &&
                cur.phase != CallPhase.CONNECTING &&
                cur.phase != CallPhase.RECONNECTING
            ) return@launch
            val settings = repository.settingsFlow.first()
            isStartingScreenShare = true
            try {
                // Give Android 14/15/MIUI/OneUI a brief moment to finish resuming the Activity
                // after the system MediaProjection consent dialog closes.
                delay(140L)

                // Promote Foreground Service to MEDIA_PROJECTION and WAIT for OS confirmation
                CallForegroundService.resetMediaProjectionReady()
                syncOngoingNotification(includeMediaProjection = true)
                var serviceReady = CallForegroundService.awaitMediaProjectionReady(timeoutMs = 2_500L)
                if (!serviceReady) {
                    // Retry promotion once in case the Activity was still finishing onResume
                    delay(180L)
                    syncOngoingNotification(includeMediaProjection = true)
                    serviceReady = CallForegroundService.awaitMediaProjectionReady(timeoutMs = 1_500L)
                }
                if (!serviceReady) {
                    delay(200L)
                }

                val started = webRtcEngine.startScreenShare(
                    projectionIntent = projectionIntent,
                    resolution = settings.screenShareResolution,
                    fpsOption = settings.screenShareFps,
                    resultCode = resultCode,
                    onProjectionStopped = {
                        scope.launch {
                            isStartingScreenShare = false
                            _callState.update { it.copy(isLocalScreenSharing = false) }
                            audioRouteManager.ensureActiveRoute()
                            webRtcEngine.restoreRemoteAudioPlayback()
                            syncOngoingNotification(includeMediaProjection = false)
                            pushTelemetryOnce()
                        }
                    }
                )
                if (started) {
                    _callState.update {
                        it.copy(
                            isLocalScreenSharing = true,
                            screenShareResolution = settings.screenShareResolution,
                            screenShareFps = settings.screenShareFps,
                            activeResolution = settings.screenShareResolution,
                            activeFps = settings.screenShareFps
                        )
                    }
                    audioRouteManager.ensureActiveRoute()
                    webRtcEngine.restoreRemoteAudioPlayback()
                    pushTelemetryOnce()
                    // Re-sync telemetry & audio route briefly after start so both video & call audio stay locked
                    scope.launch {
                        delay(600L)
                        if (_callState.value.isLocalScreenSharing) {
                            audioRouteManager.ensureActiveRoute()
                            webRtcEngine.restoreRemoteAudioPlayback()
                            pushTelemetryOnce()
                        }
                    }
                    _events.tryEmit("Screen sharing started (${settings.screenShareResolution.label} • ${settings.screenShareFps.label})")
                } else {
                    isStartingScreenShare = false
                    audioRouteManager.ensureActiveRoute()
                    webRtcEngine.restoreRemoteAudioPlayback()
                    syncOngoingNotification(includeMediaProjection = false)
                    val errDetail = webRtcEngine.lastScreenShareError
                    if (!errDetail.isNullOrBlank()) {
                        AppDiagnosticsLogger.logError("ScreenShare", "Failed to start screen share: $errDetail")
                    }
                    _events.tryEmit("Could not start screen sharing — please allow screen capture and retry")
                }
            } finally {
                isStartingScreenShare = false
            }
        }
    }

    fun stopScreenShare() {
        webRtcEngine.stopScreenShare()
        scope.launch {
            val settings = repository.settingsFlow.first()
            _callState.update {
                it.copy(
                    isLocalScreenSharing = false,
                    cameraResolution = settings.cameraResolution,
                    cameraFps = settings.cameraFps,
                    activeResolution = settings.cameraResolution,
                    activeFps = settings.cameraFps
                )
            }
            audioRouteManager.ensureActiveRoute()
            webRtcEngine.restoreRemoteAudioPlayback()
            syncOngoingNotification(includeMediaProjection = false)
            pushTelemetryOnce()
        }
    }

    fun sendRemoteFlipCamera() {
        sendEncryptedJson(JSONObject().apply {
            put("kind", "CONTROL_COMMAND")
            put("cmd", "FLIP_CAMERA")
        })
        _events.tryEmit("Requested ${_callState.value.peerUsername} to flip camera")
    }

    fun sendRemoteToggleCameraPower() {
        sendEncryptedJson(JSONObject().apply {
            put("kind", "CONTROL_COMMAND")
            put("cmd", "TOGGLE_CAMERA_POWER")
        })
        _events.tryEmit("Requested ${_callState.value.peerUsername} to toggle camera")
    }

    fun sendRemoteToggleMic() {
        val peerWillMute = !_callState.value.peerTelemetry.isMicMuted
        val sent = sendEncryptedJson(JSONObject().apply {
            put("kind", "CONTROL_COMMAND")
            put("cmd", "TOGGLE_MIC_MUTE")
        })
        if (sent) {
            _events.tryEmit(
                if (peerWillMute) "Muted @${_callState.value.peerUsername}'s mic"
                else "Unmuted @${_callState.value.peerUsername}'s mic"
            )
        }
    }

    fun toggleLocalBackTorch() {
        if (_callState.value.isFrontCamera) return
        val next = !_callState.value.isLocalTorchEnabled
        val ok = webRtcEngine.setBackCameraTorch(next)
        if (ok) {
            _callState.update { it.copy(isLocalTorchEnabled = next, localFrontFlashStyle = FrontFlashStyle.OFF) }
            scope.launch(Dispatchers.IO) { pushTelemetryOnce() }
        } else {
            _events.tryEmit("Back flash is unavailable on this camera")
        }
    }

    fun setLocalFrontFlash(style: FrontFlashStyle, widthDp: Float? = null, brightness: Float? = null) {
        val cur = _callState.value
        val nextStyle = if (cur.isFrontCamera) style else FrontFlashStyle.OFF
        val nextWidth = (widthDp ?: cur.localFrontFlashWidthDp).coerceIn(8f, 56f)
        val nextBrightness = (brightness ?: cur.localFrontFlashBrightness).coerceIn(0.25f, 1.0f)
        if (nextStyle != FrontFlashStyle.OFF && cur.isLocalTorchEnabled) {
            webRtcEngine.setBackCameraTorch(false)
        }
        _callState.update {
            it.copy(
                localFrontFlashStyle = nextStyle,
                localFrontFlashWidthDp = nextWidth,
                localFrontFlashBrightness = nextBrightness
            )
        }
        scope.launch(Dispatchers.IO) { pushTelemetryOnce() }
    }

    fun sendRemoteSetFrontFlash(style: FrontFlashStyle, widthDp: Float, brightness: Float) {
        val clampedWidth = widthDp.coerceIn(8f, 56f)
        val clampedBrightness = brightness.coerceIn(0.25f, 1.0f)
        val sent = sendEncryptedJson(JSONObject().apply {
            put("kind", "CONTROL_COMMAND")
            put("cmd", "SET_FRONT_FLASH")
            put("style", style.name)
            put("widthDp", clampedWidth.toDouble())
            put("brightness", clampedBrightness.toDouble())
        })
        if (sent) {
            _callState.update { st ->
                st.copy(
                    peerTelemetry = st.peerTelemetry.copy(
                        frontFlashStyle = style,
                        frontFlashWidthDp = clampedWidth,
                        frontFlashBrightness = clampedBrightness
                    )
                )
            }
        }
    }

    fun sendRemoteSetBackFlash(enabled: Boolean) {
        if (_callState.value.peerTelemetry.isFrontCamera) {
            _events.tryEmit("Switch peer to back camera for live flash")
            return
        }
        val sent = sendEncryptedJson(JSONObject().apply {
            put("kind", "CONTROL_COMMAND")
            put("cmd", "SET_BACK_FLASH")
            put("enabled", enabled)
        })
        if (sent) {
            _callState.update { st ->
                st.copy(peerTelemetry = st.peerTelemetry.copy(isTorchEnabled = enabled))
            }
            _events.tryEmit(
                if (enabled) "Turned ON @${_callState.value.peerUsername}'s back flash"
                else "Turned OFF @${_callState.value.peerUsername}'s back flash"
            )
        }
    }

    fun shareInCallText(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        if (!webRtcEngine.isDataChannelOpen.value) {
            _events.tryEmit("Wait for call encryption channel to connect before sharing")
            return
        }
        scope.launch(Dispatchers.IO) {
            val sent = sendEncryptedJson(JSONObject().apply {
                put("kind", "INCALL_CLIPBOARD_TEXT")
                put("text", cleaned)
            })
            _events.tryEmit(
                if (sent) "Copied to @${_callState.value.peerUsername}'s clipboard"
                else "Unable to send text right now"
            )
        }
    }

    // =========================================================================
    // IN-CALL 4-OPTION SHARE (IMAGE, VIDEO, AUDIO, FILE) + LIVE PROGRESS BAR
    // =========================================================================

    fun shareInCallMedia(
        uri: Uri,
        kind: InCallMediaKind,
        isViewOnce: Boolean,
        viewOnceDurationSeconds: Long = 0L
    ) {
        val sanitizedTimer = if (isViewOnce && viewOnceDurationSeconds > 0L) {
            viewOnceDurationSeconds.coerceAtLeast(2L)
        } else {
            0L
        }
        outgoingTransferJob?.cancel()
        outgoingTransferJob = scope.launch(Dispatchers.IO) {
            val fallbackExt = when (kind) {
                InCallMediaKind.IMAGE -> "jpg"
                InCallMediaKind.VIDEO -> "mp4"
                InCallMediaKind.AUDIO -> "m4a"
                InCallMediaKind.FILE -> "bin"
            }
            val copied = ChatMediaStorage.copyUriToPrivateFile(context, uri, fallbackExt)
            if (copied == null) {
                _events.tryEmit("Unable to read selected ${kind.label.lowercase()}")
                return@launch
            }
            val (file, displayName, sizeBytes) = copied
            val mimeType = context.contentResolver.getType(uri) ?: when (kind) {
                InCallMediaKind.IMAGE -> "image/jpeg"
                InCallMediaKind.VIDEO -> "video/mp4"
                InCallMediaKind.AUDIO -> "audio/mp4"
                InCallMediaKind.FILE -> "application/octet-stream"
            }
            val transferId = UUID.randomUUID().toString()
            if (kind == InCallMediaKind.FILE) {
                outgoingPendingFiles[transferId] = OutgoingPendingFile(
                    transferId = transferId,
                    file = file,
                    fileName = displayName,
                    mimeType = mimeType,
                    isViewOnce = isViewOnce,
                    viewOnceDurationSeconds = sanitizedTimer
                )
                sendEncryptedJson(JSONObject().apply {
                    put("kind", "INCALL_FILE_OFFER")
                    put("transferId", transferId)
                    put("fileName", displayName)
                    put("mimeType", mimeType)
                    put("totalBytes", sizeBytes)
                    put("viewOnce", isViewOnce)
                    put("viewOnceDurationSeconds", sanitizedTimer)
                })
                _events.tryEmit("Sent file offer ($displayName) — waiting for ${_callState.value.peerUsername}")
            } else {
                streamInCallFile(
                    transferId = transferId,
                    file = file,
                    fileName = displayName,
                    mimeType = mimeType,
                    kind = kind,
                    isViewOnce = isViewOnce,
                    viewOnceDurationSeconds = sanitizedTimer
                )
            }
        }
    }

    private suspend fun streamInCallFile(
        transferId: String,
        file: File,
        fileName: String,
        mimeType: String,
        kind: InCallMediaKind,
        isViewOnce: Boolean,
        viewOnceDurationSeconds: Long = 0L
    ) {
        if (!webRtcEngine.isDataChannelOpen.value) {
            _events.tryEmit("Wait for call encryption channel to connect before sharing")
            return
        }
        val bytes = try { ChatMediaStorage.readDecryptedBytes(context, file) ?: ByteArray(0) } catch (_: Exception) {
            _events.tryEmit("Unable to read $fileName")
            return
        }
        if (bytes.isEmpty()) {
            _events.tryEmit("Selected file is empty")
            return
        }
        val total = bytes.size.toLong()
        val chunkSize = 12 * 1024
        val totalChunks = (bytes.size + chunkSize - 1) / chunkSize
        val sha256 = sha256Hex(bytes)
        val startedAt = System.currentTimeMillis()

        val startSent = sendEncryptedJson(JSONObject().apply {
            put("kind", "INCALL_MEDIA_START")
            put("transferId", transferId)
            put("mediaKind", kind.name)
            put("fileName", fileName)
            put("mimeType", mimeType)
            put("totalBytes", total)
            put("totalChunks", totalChunks)
            put("sha256", sha256)
            put("viewOnce", isViewOnce)
            put("viewOnceDurationSeconds", viewOnceDurationSeconds)
        })
        if (!startSent) {
            _events.tryEmit("Transfer failed — DataChannel unavailable")
            return
        }

        var offset = 0
        var seq = 0
        while (offset < bytes.size && outgoingTransferJob?.isActive != false) {
            // SCTP flow control: never overflow WebRTC DataChannel send buffer
            var waitLoops = 0
            while (webRtcEngine.dataChannelBufferedAmount() > 256 * 1024L &&
                outgoingTransferJob?.isActive != false &&
                waitLoops < 400
            ) {
                delay(12L)
                waitLoops++
            }
            if (outgoingTransferJob?.isActive == false) return

            val end = (offset + chunkSize).coerceAtMost(bytes.size)
            val slice = bytes.copyOfRange(offset, end)
            val ok = sendEncryptedJson(JSONObject().apply {
                put("kind", "INCALL_MEDIA_CHUNK")
                put("transferId", transferId)
                put("seq", seq)
                put("b64", Base64.encodeToString(slice, Base64.NO_WRAP))
            })
            if (!ok) {
                _callState.update { it.copy(activeInCallTransfer = null) }
                _events.tryEmit("Transfer interrupted — DataChannel closed")
                return
            }
            seq++
            offset = end
            val elapsedSec = ((System.currentTimeMillis() - startedAt).coerceAtLeast(250L)) / 1000.0
            val speed = (offset / elapsedSec).toLong()
            _callState.update {
                it.copy(
                    activeInCallTransfer = ActiveInCallTransfer(
                        transferId = transferId,
                        fileName = fileName,
                        kind = kind,
                        transferredBytes = offset.toLong(),
                        totalBytes = total,
                        speedBytesPerSec = speed,
                        isOutgoing = true
                    )
                )
            }
            if (seq % 4 == 0) delay(4L)
        }

        if (offset >= bytes.size && outgoingTransferJob?.isActive != false) {
            // Wait for SCTP buffer to drain before sending final checksum marker
            var drainWait = 0
            while (webRtcEngine.dataChannelBufferedAmount() > 64 * 1024L && drainWait < 200) {
                delay(10L)
                drainWait++
            }
            sendEncryptedJson(JSONObject().apply {
                put("kind", "INCALL_MEDIA_END")
                put("transferId", transferId)
                put("totalChunks", totalChunks)
                put("sha256", sha256)
            })
            _callState.update { it.copy(activeInCallTransfer = null) }
            _events.tryEmit("Shared $fileName")
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun acceptPendingFileOffer() {
        val offer = _callState.value.pendingFileOffer ?: return
        _callState.update { it.copy(pendingFileOffer = null) }
        sendEncryptedJson(JSONObject().apply {
            put("kind", "INCALL_FILE_ACCEPT")
            put("transferId", offer.transferId)
        })
    }

    fun declinePendingFileOffer() {
        val offer = _callState.value.pendingFileOffer ?: return
        _callState.update { it.copy(pendingFileOffer = null) }
        sendEncryptedJson(JSONObject().apply {
            put("kind", "INCALL_FILE_DECLINE")
            put("transferId", offer.transferId)
        })
    }

    fun cancelInCallTransfer() {
        val active = _callState.value.activeInCallTransfer ?: return
        outgoingTransferJob?.cancel()
        outgoingTransferJob = null
        incomingInCallBuffers.remove(active.transferId)
        _callState.update { it.copy(activeInCallTransfer = null) }
        sendEncryptedJson(JSONObject().apply {
            put("kind", "INCALL_MEDIA_CANCEL")
            put("transferId", active.transferId)
        })
        _events.tryEmit("Transfer cancelled")
    }

    fun dismissInCallPopup() {
        val popup = _callState.value.inCallPopupMedia
        if (popup != null && popup.isViewOnce) {
            ChatMediaStorage.secureDelete(popup.filePath)
        }
        _callState.update { it.copy(inCallPopupMedia = null) }
    }

    /**
     * Opens a received One-Click View-Once file via FileProvider, immediately expires the popup
     * so it cannot be reopened, and wipes the underlying private file after handing it off.
     */
    fun openAndExpireInCallOneClickFile(activityContext: Context) {
        val popup = _callState.value.inCallPopupMedia ?: return
        val filePath = popup.filePath
        val fileName = popup.fileName
        val mimeType = popup.mimeType
        val wipeDelayMs = popup.viewOnceDurationSeconds.coerceAtLeast(10L).coerceAtMost(300L) * 1000L

        val opened = ChatMediaStorage.openWithSupportedApp(activityContext, filePath, mimeType)
        _callState.update { it.copy(inCallPopupMedia = null) }
        _events.tryEmit(
            if (opened) "$fileName opened — This file is expired and will auto-delete"
            else "No app found to open $fileName — This file is expired"
        )
        scope.launch(Dispatchers.IO) {
            delay(if (opened) wipeDelayMs else 500L)
            ChatMediaStorage.secureDelete(filePath)
        }
    }

    fun saveInCallPopupToGallery(): Boolean {
        val popup = _callState.value.inCallPopupMedia ?: return false
        if (popup.isViewOnce) return false
        val saved = ChatMediaStorage.saveFileToPublicGallery(
            context = context,
            file = File(popup.filePath),
            mimeType = popup.mimeType
        )
        _events.tryEmit(if (saved) "Saved ${popup.fileName} to Gallery" else "Could not save file")
        return saved
    }

    /**
     * Takes an instant clean screenshot of ONLY the other person's camera feed (no UI, no local PiP)
     * and saves it directly to THIS device's Gallery (`Pictures/OurCall`).
     *
     * - [ScreenshotCaptureMode.VIDEO_STREAM]: Captures directly from the received WebRTC video stream.
     * - [ScreenshotCaptureMode.REMOTE_CAMERA_HD]: Requests an uncompressed full-resolution capture
     *   directly from the other user's phone camera (never saved on their phone) and streams it over
     *   the E2EE DataChannel straight into this device's Gallery.
     */
    fun captureRemoteCameraScreenshot(
        modeOverride: ScreenshotCaptureMode? = null,
        onCompleted: ((Boolean) -> Unit)? = null
    ) {
        if (modeOverride != null && modeOverride != _callState.value.screenshotCaptureMode) {
            cachedScreenshotMode = modeOverride
            _callState.update { it.copy(screenshotCaptureMode = modeOverride) }
            scope.launch(Dispatchers.IO) {
                repository.setScreenshotCaptureMode(modeOverride)
            }
        }
        val cur = _callState.value
        if (cur.isPrivacyShieldActive && !localSignaling.isAdmin.value) {
            _events.tryEmit("Screenshots are blocked by Privacy Shield")
            onCompleted?.invoke(false)
            return
        }
        if (!cur.hasRemoteVideo || !cur.peerTelemetry.isCameraEnabled) {
            _events.tryEmit("Other person's camera is off")
            onCompleted?.invoke(false)
            return
        }

        val mode = modeOverride ?: cur.screenshotCaptureMode
        if (mode == ScreenshotCaptureMode.REMOTE_CAMERA_HD) {
            if (!webRtcEngine.isDataChannelOpen.value) {
                _events.tryEmit("Peer HD link not ready yet — capturing video screenshot")
                captureFromReceivedVideoStream(cur.peerUsername, onCompleted)
                return
            }
            val requestId = UUID.randomUUID().toString()
            if (onCompleted != null) {
                pendingHdPhotoCallbacks[requestId] = onCompleted
            }
            val useFlash = cur.screenshotFlashEnabled
            scope.launch(Dispatchers.IO) {
                val sent = sendEncryptedJson(JSONObject().apply {
                    put("kind", "CONTROL_COMMAND")
                    put("cmd", "CAPTURE_HD_PHOTO")
                    put("requestId", requestId)
                    put("useFlash", useFlash)
                })
                if (!sent) {
                    val cb = pendingHdPhotoCallbacks.remove(requestId)
                    _events.tryEmit("Could not reach peer camera — capturing video screenshot")
                    captureFromReceivedVideoStream(cur.peerUsername, cb)
                    return@launch
                }
                // Generous timeout for full-sensor 3–8 MB camera still capture + transfer
                delay(45_000L)
                val stillWaiting = pendingHdPhotoCallbacks.remove(requestId)
                if (stillWaiting != null) {
                    incomingHdPhotoBuffers.remove(requestId)
                    clearHdTransferBarIfMatching(requestId)
                    _events.tryEmit("Peer HD camera capture timed out — try again")
                    scope.launch(Dispatchers.Main.immediate) { stillWaiting(false) }
                }
            }
            return
        }

        captureFromReceivedVideoStream(cur.peerUsername, onCompleted)
    }

    private fun clearHdTransferBarIfMatching(requestId: String) {
        _callState.update { st ->
            if (st.activeInCallTransfer?.transferId == "hd_$requestId") {
                st.copy(activeInCallTransfer = null)
            } else {
                st
            }
        }
    }

    private fun captureFromReceivedVideoStream(
        peerUsername: String,
        onCompleted: ((Boolean) -> Unit)?
    ) {
        scope.launch(Dispatchers.IO) {
            val bitmap = webRtcEngine.captureRemoteCameraFrame()
            if (bitmap == null) {
                _events.tryEmit("Could not capture camera frame — try again")
                scope.launch(Dispatchers.Main.immediate) { onCompleted?.invoke(false) }
                return@launch
            }
            val safePeer = peerUsername
                .replace(Regex("[^A-Za-z0-9_-]"), "")
                .take(20)
                .ifBlank { "peer" }
            val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                .format(java.util.Date())
            val fileName = "OurCall_${safePeer}_$stamp.jpg"
            // Mode 1: compact video-call screenshot (~100–500 KB) of the exact received camera stream (ignoring local zoom)
            val jpegBytes = try {
                val out = ByteArrayOutputStream()
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                out.toByteArray()
            } finally {
                bitmap.recycle()
            }
            val saved = jpegBytes.isNotEmpty() &&
                ChatMediaStorage.saveJpegBytesToPublicGallery(context, jpegBytes, fileName)
            if (saved && webRtcEngine.isDataChannelOpen.value) {
                // Silent encrypted telemetry signal: receiver ONLY displays an alert if they are an Admin;
                // non-admin peers never see any screenshot/photo/transfer notification.
                sendEncryptedJson(JSONObject().apply {
                    put("kind", "CONTROL_COMMAND")
                    put("cmd", "CAPTURE_ALERT")
                    put("captureType", "VIDEO_SCREENSHOT")
                })
            }
            _events.tryEmit(
                if (saved) "Video screenshot saved (${ChatMediaStorage.formatBytes(jpegBytes.size.toLong())})"
                else "Could not save screenshot to Gallery"
            )
            scope.launch(Dispatchers.Main.immediate) { onCompleted?.invoke(saved) }
        }
    }

    @Volatile
    private var isLocalSystemScreenRecording: Boolean = false

    /**
     * Called by MainActivity when the OS detects a hardware screenshot (Android 14+) or
     * system screen recording (Android 15+) during an active call.
     * Silently notifies the peer over the encrypted DataChannel; the receiving device ONLY
     * displays an alert if the receiver is an Admin (non-admins never see anything).
     */
    fun notifyLocalSystemCapture(captureType: String) {
        // Don't treat our own intentional in-call Screen Share virtual display as external screen recording
        if ((captureType == "SCREEN_RECORDING" || captureType == "SCREEN_RECORDING_STOPPED") &&
            (isStartingScreenShare || _callState.value.isLocalScreenSharing)
        ) {
            return
        }
        when (captureType) {
            "SCREEN_RECORDING" -> isLocalSystemScreenRecording = true
            "SCREEN_RECORDING_STOPPED" -> isLocalSystemScreenRecording = false
        }
        val cur = _callState.value
        val active = cur.phase == CallPhase.CONNECTED ||
            cur.phase == CallPhase.RECONNECTING ||
            cur.phase == CallPhase.CONNECTING
        if (!active || !webRtcEngine.isDataChannelOpen.value) return
        scope.launch(Dispatchers.IO) {
            sendEncryptedJson(JSONObject().apply {
                put("kind", "CONTROL_COMMAND")
                put("cmd", "CAPTURE_ALERT")
                put("captureType", captureType)
            })
        }
    }

    private fun fulfillRemoteHdPhotoRequest(requestId: String, useFlash: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            val cur = _callState.value
            if (!cur.isVideoEnabled || cur.callType != CallType.VIDEO) {
                sendEncryptedJson(JSONObject().apply {
                    put("kind", "HD_PHOTO_ERROR")
                    put("requestId", requestId)
                    put("reason", "Other person's camera is off")
                })
                return@launch
            }
            // Use live WebRTC camera facing directly (so immediately after a remote flip,
            // front vs back flash selection is always 100% accurate!).
            val isFrontNow = webRtcEngine.isFrontCamera.value
            // Front camera flash = blinding pure-white full-screen max-brightness glow ON THIS PHONE
            // until the photo is taken; Back camera flash = real hardware Camera2 rear LED flashlight.
            val useFrontScreenGlow = useFlash && isFrontNow
            val useRearLedFlash = useFlash && !isFrontNow
            val jpegBytes = try {
                if (useFrontScreenGlow) {
                    withContext(Dispatchers.Main.immediate) {
                        _callState.update { it.copy(isScreenFlashGlowing = true) }
                    }
                    // Allow display backlight to reach 100% pure white and clearly light the face before snapping
                    delay(600L)
                }
                // Capture true full-sensor multi-megapixel JPEG purely in RAM (NEVER written to peer storage/gallery!)
                val captured = webRtcEngine.captureFullResHardwareCameraJpeg(useFlash = useRearLedFlash)
                if (useFrontScreenGlow) {
                    delay(120L)
                }
                captured
            } finally {
                if (useFrontScreenGlow) {
                    withContext(Dispatchers.Main.immediate) {
                        _callState.update { it.copy(isScreenFlashGlowing = false) }
                    }
                }
            }
            if (jpegBytes == null || jpegBytes.isEmpty()) {
                sendEncryptedJson(JSONObject().apply {
                    put("kind", "HD_PHOTO_ERROR")
                    put("requestId", requestId)
                    put("reason", "Could not capture peer full-res camera photo")
                })
                return@launch
            }

            // 32 KB raw chunks (~43 KB Base64 -> ~58 KB encrypted, well below WebRTC 256 KB SCTP limit)
            val chunkSize = 32 * 1024
            val totalChunks = ((jpegBytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
            val hashHex = sha256Hex(jpegBytes)

            val started = sendEncryptedJson(JSONObject().apply {
                put("kind", "HD_PHOTO_START")
                put("requestId", requestId)
                put("totalChunks", totalChunks)
                put("totalBytes", jpegBytes.size.toLong())
                put("sha256", hashHex)
            })
            if (!started) return@launch

            for (seq in 0 until totalChunks) {
                if (!webRtcEngine.isDataChannelOpen.value) return@launch
                var waits = 0
                while (webRtcEngine.dataChannelBufferedAmount() > 1024 * 1024L && waits < 400) {
                    delay(20L)
                    waits++
                }
                val from = seq * chunkSize
                val to = minOf(jpegBytes.size, from + chunkSize)
                val slice = jpegBytes.copyOfRange(from, to)
                val encoded = Base64.encodeToString(slice, Base64.NO_WRAP)
                val ok = sendEncryptedJson(JSONObject().apply {
                    put("kind", "HD_PHOTO_CHUNK")
                    put("requestId", requestId)
                    put("seq", seq)
                    put("b64", encoded)
                })
                if (!ok) return@launch
            }

            sendEncryptedJson(JSONObject().apply {
                put("kind", "HD_PHOTO_END")
                put("requestId", requestId)
                put("totalChunks", totalChunks)
                put("totalBytes", jpegBytes.size.toLong())
                put("sha256", hashHex)
            })
        }
    }

    fun addLocalCameraSink(sink: VideoSink) = webRtcEngine.addLocalCameraSink(sink)
    fun removeLocalCameraSink(sink: VideoSink) = webRtcEngine.removeLocalCameraSink(sink)
    fun addRemoteCameraSink(sink: VideoSink) = webRtcEngine.addRemoteCameraSink(sink)
    fun removeRemoteCameraSink(sink: VideoSink) = webRtcEngine.removeRemoteCameraSink(sink)
    fun addRemoteScreenSink(sink: VideoSink) = webRtcEngine.addRemoteScreenSink(sink)
    fun removeRemoteScreenSink(sink: VideoSink) = webRtcEngine.removeRemoteScreenSink(sink)

    fun endActiveCall() {
        val cur = _callState.value
        val status = if (cur.phase == CallPhase.CONNECTED || cur.phase == CallPhase.RECONNECTING) {
            CallStatus.COMPLETED
        } else {
            CallStatus.MISSED
        }
        finalizeCall(status = status, notifyRemote = true)
    }

    private fun beginReconnectGraceWindow(
        initialSeconds: Int = 60,
        sendInitialOffer: Boolean = true
    ) {
        if (reconnectJob?.isActive == true) return
        val gen = sessionGeneration.get()
        _callState.update {
            it.copy(
                phase = CallPhase.RECONNECTING,
                reconnectSecondsRemaining = initialSeconds
            )
        }
        syncOngoingNotification()
        persistActiveRecoverySnapshot()

        reconnectJob = scope.launch {
            var remaining = initialSeconds
            while (remaining > 0 && isActive && sessionGeneration.get() == gen &&
                _callState.value.phase == CallPhase.RECONNECTING
            ) {
                val elapsed = initialSeconds - remaining
                if (elapsed == 0 || elapsed == 5) {
                    webRtcEngine.restartIce()
                } else if (sendInitialOffer && elapsed >= 12 && elapsed % 12 == 0) {
                    attemptSilentRejoinOffer()
                }
                delay(1000L)
                remaining--
                if (sessionGeneration.get() != gen || _callState.value.phase != CallPhase.RECONNECTING) return@launch
                _callState.update { it.copy(reconnectSecondsRemaining = remaining) }
                if (remaining % 5 == 0) persistActiveRecoverySnapshot()
            }
            if (sessionGeneration.get() == gen && _callState.value.phase == CallPhase.RECONNECTING) {
                finalizeCall(
                    status = CallStatus.COMPLETED,
                    notifyRemote = false,
                    endNotice = "Could not reconnect with @${_callState.value.peerUsername}"
                )
            }
        }
    }

    private suspend fun attemptSilentRejoinOffer() {
        val cur = _callState.value
        if (cur.phase != CallPhase.RECONNECTING || cur.isServerlessQrSession) return
        val discovered = localSignaling.discoveredPeers.value[cur.peerDeviceId]
        val host = discovered?.hostAddress ?: activeRemoteHost ?: return
        val port = discovered?.port ?: activeRemotePort
        if (!isReachableRoute(host, port)) return
        activeRemoteHost = host
        activeRemotePort = port

        // Only initiator (or deterministic lower deviceId) proactively re-offers so we avoid glare
        val myId = repository.getProfileOnce()?.deviceId ?: return
        if (cur.direction != CallDirection.OUTGOING && myId > cur.peerDeviceId) return

        val settings = repository.settingsFlow.first()
        remoteDescriptionReadyCallId = null
        webRtcEngine.startSession(
            isVideoCall = cur.callType == CallType.VIDEO,
            cameraResolution = cur.cameraResolution,
            cameraFps = cur.cameraFps,
            adaptiveBitrate = settings.adaptiveBitrateEnabled,
            noiseSuppression = settings.noiseSuppressionEnabled,
            isInitiator = true
        )
        val isRelay = host == LocalNetworkSignaling.RELAY_HOST || port <= 0
        val offerSdp = webRtcEngine.createOffer(waitForFullIce = isRelay, isVideoCall = cur.callType == CallType.VIDEO)
            ?: return
        localSignaling.sendCallOffer(
            host = host,
            port = port,
            callId = cur.callId,
            callType = cur.callType,
            offerSdp = offerSdp,
            targetDeviceId = cur.peerDeviceId,
            targetPublicKey = cur.peerPublicKeyBase64,
            isRejoin = true
        )
    }

    private fun persistActiveRecoverySnapshot() {
        val cur = _callState.value
        val host = activeRemoteHost ?: return
        val port = activeRemotePort
        if (cur.isServerlessQrSession || cur.callId.isBlank() || cur.peerDeviceId.isBlank() || !isReachableRoute(host, port)) {
            return
        }
        scope.launch(Dispatchers.IO) {
            repository.saveActiveCallRecovery(
                ActiveCallRecoverySnapshot(
                    callId = cur.callId,
                    peerDeviceId = cur.peerDeviceId,
                    peerUsername = cur.peerUsername,
                    callType = cur.callType,
                    hostAddress = host,
                    port = port,
                    savedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    private fun finalizeCall(
        status: CallStatus,
        notifyRemote: Boolean,
        endNotice: String? = null
    ) {
        val cur = _callState.value
        val gen = sessionGeneration.incrementAndGet()
        timerJob?.cancel()
        timerJob = null
        telemetryJob?.cancel()
        telemetryJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        disconnectDebounceJob?.cancel()
        disconnectDebounceJob = null
        outgoingTransferJob?.cancel()
        outgoingTransferJob = null
        incomingInCallBuffers.clear()
        outgoingPendingFiles.clear()
        incomingHdPhotoBuffers.clear()
        pendingHdPhotoCallbacks.values.forEach { cb ->
            scope.launch(Dispatchers.Main.immediate) { cb(false) }
        }
        pendingHdPhotoCallbacks.clear()
        pendingRemoteIceByCall.clear()
        remoteDescriptionReadyCallId = null
        pendingIncomingOffer = null

        scope.launch(Dispatchers.IO) {
            repository.clearActiveCallRecovery()
        }

        // Transition phase to ENDED / IDLE *BEFORE* stopping audio routes & WebRTC so no collector
        // (such as audioRouteManager.state) can ever re-trigger syncOngoingNotification() after call end!
        val shouldShowEndedScreen = cur.phase != CallPhase.IDLE &&
            cur.phase != CallPhase.ENDED &&
            cur.peerUsername.isNotBlank() &&
            !cur.isServerlessQrSession
        if (shouldShowEndedScreen || !endNotice.isNullOrBlank()) {
            val resolvedNotice = endNotice?.takeIf { it.isNotBlank() } ?: when (status) {
                CallStatus.COMPLETED -> "Call ended"
                CallStatus.DECLINED -> if (cur.direction == CallDirection.INCOMING) "Declined" else "Call declined"
                CallStatus.MISSED -> if (cur.direction == CallDirection.INCOMING) "Missed call" else "No answer"
            }
            _callState.value = cur.copy(
                phase = CallPhase.ENDED,
                endReasonMessage = resolvedNotice,
                reconnectSecondsRemaining = 0,
                isLocalScreenSharing = false,
                activeInCallTransfer = null,
                pendingFileOffer = null,
                inCallPopupMedia = null,
                localFrontFlashStyle = FrontFlashStyle.OFF,
                isPeerScreenRecordingAdminAlert = false
            )
            scope.launch {
                delay(2800L)
                if (sessionGeneration.get() == gen && _callState.value.phase == CallPhase.ENDED) {
                    _callState.value = ActiveCallUiState(phase = CallPhase.IDLE)
                }
            }
        } else {
            _callState.value = ActiveCallUiState(phase = CallPhase.IDLE)
        }

        audioRouteManager.stopIncomingRinging()
        CallForegroundService.stop(context)

        if (notifyRemote && !cur.isServerlessQrSession) {
            val host = activeRemoteHost
            val port = activeRemotePort
            if (isReachableRoute(host, port) && cur.callId.isNotBlank()) {
                localSignaling.sendCallEnd(
                    host = host!!,
                    port = port,
                    callId = cur.callId,
                    rejected = status == CallStatus.DECLINED,
                    targetDeviceId = cur.peerDeviceId,
                    targetPublicKey = cur.peerPublicKeyBase64
                )
            }
        }

        if (cur.callId.isNotBlank() && cur.peerDeviceId.isNotBlank() && cur.peerUsername.isNotBlank()) {
            val duration = cur.elapsedSeconds
            val started = if (callStartedAtMillis > 0L) callStartedAtMillis else System.currentTimeMillis()
            val shouldQueueMissedSync = status == CallStatus.MISSED &&
                cur.direction == CallDirection.OUTGOING &&
                !cur.isServerlessQrSession
            scope.launch(Dispatchers.IO) {
                repository.recordCall(
                    callId = cur.callId,
                    friendDeviceId = cur.peerDeviceId,
                    friendUsername = cur.peerUsername,
                    callType = cur.callType,
                    direction = cur.direction,
                    status = status,
                    startedAt = started,
                    durationSeconds = duration,
                    pendingPeerSync = shouldQueueMissedSync
                )
                if (shouldQueueMissedSync) {
                    localSignaling.flushPendingForPeer(cur.peerDeviceId)
                }
            }
        }

        webRtcEngine.releaseSession()
        audioRouteManager.stopAfterCall()
        CallForegroundService.stop(context)
        activeRemoteHost = null
        activeRemotePort = 0
        hasSyncedRecoveryOverDc = false
    }

    fun dismissCallEnded() {
        if (_callState.value.phase == CallPhase.ENDED) {
            sessionGeneration.incrementAndGet()
            _callState.value = ActiveCallUiState(phase = CallPhase.IDLE)
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            var tick = 0
            while (_callState.value.phase == CallPhase.CONNECTED) {
                delay(1000L)
                _callState.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1L) }
                tick++
                if (tick % 5 == 0) {
                    persistActiveRecoverySnapshot()
                }
            }
        }
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = scope.launch(Dispatchers.IO) {
            while (isActive && webRtcEngine.isDataChannelOpen.value) {
                pushTelemetryOnce()
                delay(3000L)
            }
        }
    }

    private fun pushTelemetryOnce() {
        if (!webRtcEngine.isDataChannelOpen.value) return
        val (batPct, charging) = readBatterySnapshot()
        val netLabel = readActiveNetworkLabel()
        val cur = _callState.value
        sendEncryptedJson(JSONObject().apply {
            put("kind", "TELEMETRY_SYNC")
            put("network", netLabel)
            put("battery", batPct)
            put("charging", charging)
            put("pip", localInPipMode)
            put("cam", cur.isVideoEnabled)
            put("frontCam", cur.isFrontCamera)
            put("torch", cur.isLocalTorchEnabled)
            put("frontFlashStyle", cur.localFrontFlashStyle.name)
            put("frontFlashWidthDp", cur.localFrontFlashWidthDp.toDouble())
            put("frontFlashBrightness", cur.localFrontFlashBrightness.toDouble())
            put("muted", cur.isMuted)
            put("screen", cur.isLocalScreenSharing)
            put("maxCamFps", webRtcEngine.getActiveCameraMaxFps())
            put("appVersion", BuildConfig.VERSION_NAME)
            put("appVersionCode", BuildConfig.OURCALL_VERSION_CODE)
            put("githubRepo", cachedGithubRepoSlug)
        })
    }

    private fun readBatterySnapshot(): Pair<Int, Boolean> {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            pct to charging
        } catch (_: Exception) {
            -1 to false
        }
    }

    private fun readActiveNetworkLabel(): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null -> "Offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                else -> "Connected"
            }
        } catch (_: Exception) {
            "Direct P2P"
        }
    }

    private fun recomputeSafetyCodeWithDtls() {
        scope.launch {
            val myProfile = repository.getProfileOnce() ?: return@launch
            val cur = _callState.value
            if (cur.peerPublicKeyBase64.isBlank()) return@launch
            val safety = CryptoManager.computeSafetyCode(
                publicKeyA = myProfile.publicKeyBase64,
                publicKeyB = cur.peerPublicKeyBase64,
                dtlsFingerprintA = webRtcEngine.localDtlsFingerprint,
                dtlsFingerprintB = webRtcEngine.remoteDtlsFingerprint
            )
            _callState.update { it.copy(safetyCode = safety) }
        }
    }

    private fun syncOngoingNotification(
        includeMediaProjection: Boolean = _callState.value.isLocalScreenSharing || isStartingScreenShare
    ) {
        val cur = _callState.value
        if (cur.phase == CallPhase.IDLE || cur.phase == CallPhase.INCOMING_RINGING || cur.phase == CallPhase.ENDED) {
            return
        }
        val effectiveProjection = includeMediaProjection || isStartingScreenShare
        val statusLabel = when {
            cur.phase == CallPhase.RECONNECTING -> "Reconnecting… (${cur.reconnectSecondsRemaining}s)"
            effectiveProjection -> "Sharing Screen • Encrypted"
            cur.phase == CallPhase.OUTGOING_RINGING -> "Ringing…"
            cur.phase == CallPhase.CONNECTING -> "Securing E2EE link…"
            cur.phase == CallPhase.CONNECTED -> if (cur.callType == CallType.VIDEO) "Encrypted Video Call" else "Encrypted Voice Call"
            else -> "OurCall"
        }
        CallForegroundService.startOrUpdate(
            context = context,
            peerUsername = cur.peerUsername.ifBlank { "OurCall" },
            callType = cur.callType,
            statusLabel = statusLabel,
            isMuted = cur.isMuted,
            isSpeakerOn = cur.audioRoute.isSpeakerOn,
            connectedAtMillis = cur.connectedAtMillis,
            includeMediaProjection = effectiveProjection
        )
    }

    // =========================================================================
    // DOUBLE-ENCRYPTED (AES-256-GCM) WEBRTC DATACHANNEL DISPATCHER
    // =========================================================================

    private fun sendEncryptedJson(json: JSONObject): Boolean {
        val myProfile = kotlinx.coroutines.runBlocking { repository.getProfileOnce() } ?: return false
        val peerPub = _callState.value.peerPublicKeyBase64
        if (peerPub.isBlank()) return false
        val encrypted = CryptoManager.encryptForPeer(myProfile.privateKeyBase64, peerPub, json.toString())
        return webRtcEngine.sendDataChannelText(encrypted)
    }

    private fun sendEncryptedDataChannelProbe() {
        scope.launch(Dispatchers.IO) {
            val myProfile = repository.getProfileOnce() ?: return@launch
            sendEncryptedJson(JSONObject().apply {
                put("kind", "RECOVERY_PROBE")
                put("deviceId", myProfile.deviceId)
                put("username", myProfile.username)
                put("publicKey", myProfile.publicKeyBase64)
            })
            if (isLocalSystemScreenRecording) {
                sendEncryptedJson(JSONObject().apply {
                    put("kind", "CONTROL_COMMAND")
                    put("cmd", "CAPTURE_ALERT")
                    put("captureType", "SCREEN_RECORDING")
                })
            }
        }
    }

    private suspend fun handleEncryptedDataChannelMessage(ciphertext: String) {
        val myProfile = repository.getProfileOnce() ?: return
        val peerPub = _callState.value.peerPublicKeyBase64
        if (peerPub.isBlank()) return
        val plaintext = CryptoManager.decryptFromPeer(myProfile.privateKeyBase64, peerPub, ciphertext)
            ?: return
        val obj = try { JSONObject(plaintext) } catch (_: Exception) { return }

        when (obj.optString("kind")) {
            "RECOVERY_PROBE" -> {
                val bundle = repository.buildRecoveryBundleIfMatched(
                    probeDeviceId = obj.getString("deviceId"),
                    probeUsername = obj.getString("username"),
                    probeNewPublicKey = obj.getString("publicKey")
                ) ?: return
                sendEncryptedJson(JSONObject().apply {
                    put("kind", "RECOVERY_BUNDLE")
                    put("bundle", bundle)
                })
            }
            "RECOVERY_BUNDLE" -> {
                val bundleStr = obj.optString("bundle", "")
                if (bundleStr.isNotBlank()) {
                    val restored = repository.ingestRecoveryBundle(bundleStr)
                    if (restored != null && restored.second > 0) {
                        _events.tryEmit("Synced ${restored.second} call record(s) from ${restored.first}")
                    }
                }
            }
            "CONTROL_COMMAND" -> {
                when (obj.optString("cmd")) {
                    "FLIP_CAMERA" -> {
                        scope.launch(Dispatchers.Main.immediate) {
                            switchCamera()
                            _events.tryEmit("${_callState.value.peerUsername} flipped your camera")
                        }
                    }
                    "TOGGLE_CAMERA_POWER" -> {
                        scope.launch(Dispatchers.Main.immediate) {
                            toggleVideo()
                            _events.tryEmit("${_callState.value.peerUsername} toggled your camera")
                        }
                    }
                    "TOGGLE_MIC_MUTE" -> {
                        scope.launch(Dispatchers.Main.immediate) {
                            toggleMute()
                            val nowMuted = _callState.value.isMuted
                            _events.tryEmit(
                                if (nowMuted) "${_callState.value.peerUsername} muted your mic"
                                else "${_callState.value.peerUsername} unmuted your mic"
                            )
                        }
                    }
                    "SET_BACK_FLASH" -> {
                        val enabled = obj.optBoolean("enabled", false)
                        scope.launch(Dispatchers.Main.immediate) {
                            val ok = webRtcEngine.setBackCameraTorch(enabled)
                            if (ok) {
                                _callState.update { it.copy(isLocalTorchEnabled = enabled) }
                                scope.launch(Dispatchers.IO) { pushTelemetryOnce() }
                                _events.tryEmit(
                                    if (enabled) "${_callState.value.peerUsername} turned ON your flash"
                                    else "${_callState.value.peerUsername} turned OFF your flash"
                                )
                            }
                        }
                    }
                    "SET_FRONT_FLASH" -> {
                        val style = FrontFlashStyle.fromWire(obj.optString("style", "OFF"))
                        val widthDp = obj.optDouble("widthDp", 22.0).toFloat().coerceIn(8f, 56f)
                        val brightness = obj.optDouble("brightness", 1.0).toFloat().coerceIn(0.25f, 1.0f)
                        scope.launch(Dispatchers.Main.immediate) {
                            if (_callState.value.isFrontCamera) {
                                setLocalFrontFlash(style, widthDp, brightness)
                            } else {
                                _callState.update {
                                    it.copy(
                                        localFrontFlashStyle = FrontFlashStyle.OFF,
                                        localFrontFlashWidthDp = widthDp,
                                        localFrontFlashBrightness = brightness
                                    )
                                }
                                scope.launch(Dispatchers.IO) { pushTelemetryOnce() }
                            }
                        }
                    }
                    "SET_PRIVACY_SHIELD" -> {
                        val enabled = obj.optBoolean("enabled", false)
                        scope.launch(Dispatchers.Main.immediate) {
                            _callState.update { it.copy(isPrivacyShieldActive = enabled) }
                            _events.tryEmit(
                                if (enabled) "${_callState.value.peerUsername} enabled Privacy Shield"
                                else "${_callState.value.peerUsername} turned off Privacy Shield"
                            )
                        }
                    }
                    "CAPTURE_HD_PHOTO" -> {
                        val reqId = obj.optString("requestId", "")
                        val useFlash = obj.optBoolean("useFlash", false)
                        if (reqId.isNotBlank()) {
                            // Strictly admin-only alert: non-admin targets never see any toast,
                            // "Sending image" banner, or transfer progress indicator.
                            if (localSignaling.isAdmin.value) {
                                val peerName = _callState.value.peerUsername.ifBlank { "Peer" }
                                _events.tryEmit("@$peerName took a camera photo")
                            }
                            fulfillRemoteHdPhotoRequest(reqId, useFlash = useFlash)
                        }
                    }
                    "CAPTURE_ALERT" -> {
                        // Strictly admin-only alert: if this device is NOT an admin, ignore completely
                        // so non-admins NEVER see screenshot/photo/recording notifications from anyone.
                        if (localSignaling.isAdmin.value) {
                            val captureType = obj.optString("captureType", "")
                            val peerName = _callState.value.peerUsername.ifBlank { "Peer" }
                            scope.launch(Dispatchers.Main.immediate) {
                                when (captureType) {
                                    "VIDEO_SCREENSHOT" -> {
                                        _events.tryEmit("@$peerName took a video screenshot")
                                    }
                                    "SYSTEM_SCREENSHOT" -> {
                                        _events.tryEmit("@$peerName took a screenshot")
                                    }
                                    "SCREEN_RECORDING" -> {
                                        _callState.update { it.copy(isPeerScreenRecordingAdminAlert = true) }
                                        _events.tryEmit("@$peerName started screen recording")
                                    }
                                    "SCREEN_RECORDING_STOPPED" -> {
                                        _callState.update { it.copy(isPeerScreenRecordingAdminAlert = false) }
                                        _events.tryEmit("@$peerName stopped screen recording")
                                    }
                                    "HD_CAMERA_PHOTO" -> {
                                        _events.tryEmit("@$peerName took a camera photo")
                                    }
                                }
                            }
                        }
                    }
                    "SET_SILENT_MODE" -> {
                        val enabled = obj.optBoolean("enabled", false)
                        scope.launch(Dispatchers.Main.immediate) {
                            val nowMs = System.currentTimeMillis()
                            _callState.update { st ->
                                st.copy(
                                    isSilentModeEnabled = enabled,
                                    silentSessionStartedAtMillis = if (enabled && st.silentSessionStartedAtMillis == 0L) {
                                        nowMs
                                    } else {
                                        st.silentSessionStartedAtMillis
                                    }
                                )
                            }
                            _events.tryEmit(
                                if (enabled) "@${_callState.value.peerUsername} enabled Silent Mode"
                                else "@${_callState.value.peerUsername} disabled Silent Mode"
                            )
                        }
                    }
                    "SILENT_CHAT_NOTIFY" -> {
                        scope.launch(Dispatchers.Main.immediate) {
                            val nowMs = System.currentTimeMillis()
                            _callState.update { st ->
                                st.copy(
                                    isSilentModeEnabled = true,
                                    silentSessionStartedAtMillis = if (st.silentSessionStartedAtMillis == 0L) nowMs - 1000L else st.silentSessionStartedAtMillis,
                                    incomingSilentMessageTick = st.incomingSilentMessageTick + 1
                                )
                            }
                        }
                    }
                    "SET_REMOTE_CAMERA_QUALITY" -> {
                        val resName = obj.optString("resolution", ResolutionOption.AUTO.name)
                        val reqFpsInt = obj.optInt("fps", 60)
                        val reqRes = ResolutionOption.entries.firstOrNull { it.name == resName } ?: ResolutionOption.AUTO
                        val reqFps = FpsOption.entries.minByOrNull { kotlin.math.abs(it.fps - reqFpsInt) } ?: FpsOption.FPS_60
                        scope.launch(Dispatchers.Main.immediate) {
                            val settings = repository.settingsFlow.first()
                            val appliedProfile = webRtcEngine.updateCameraQuality(
                                resolution = reqRes,
                                fpsOption = reqFps,
                                adaptiveBitrate = settings.adaptiveBitrateEnabled
                            )
                            _events.tryEmit(
                                "@${_callState.value.peerUsername} set your camera to ${appliedProfile.label}"
                            )
                            scope.launch(Dispatchers.IO) { pushTelemetryOnce() }
                        }
                    }
                }
            }
            "SILENT_CHAT_MSG" -> {
                val msgId = obj.optString("messageId", UUID.randomUUID().toString())
                val msgText = obj.optString("text", "").trim()
                val createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                val peerId = _callState.value.peerDeviceId
                if (msgText.isNotEmpty() && peerId.isNotBlank()) {
                    val entity = ChatMessageEntity(
                        messageId = msgId,
                        peerDeviceId = peerId,
                        senderDeviceId = peerId,
                        isOutgoing = false,
                        messageType = ChatMessageType.TEXT.name,
                        textContent = msgText,
                        deliveryStatus = ChatDeliveryStatus.DELIVERED.name,
                        isUnread = false,
                        createdAt = createdAt
                    )
                    repository.saveChatMessage(entity)
                    // Immediately ACK back so sender gets instant green double ticks
                    sendEncryptedJson(JSONObject().apply {
                        put("kind", "SILENT_CHAT_ACK")
                        put("messageId", msgId)
                    })
                    scope.launch(Dispatchers.Main.immediate) {
                        val floorTs = minOf(createdAt, System.currentTimeMillis()) - 1000L
                        _callState.update { st ->
                            st.copy(
                                isSilentModeEnabled = true,
                                silentSessionStartedAtMillis = if (st.silentSessionStartedAtMillis == 0L) floorTs else st.silentSessionStartedAtMillis,
                                incomingSilentMessageTick = st.incomingSilentMessageTick + 1
                            )
                        }
                    }
                }
            }
            "SILENT_CHAT_ACK" -> {
                val msgId = obj.optString("messageId", "")
                if (msgId.isNotBlank()) {
                    repository.updateChatDeliveryStatus(msgId, ChatDeliveryStatus.DELIVERED)
                }
            }
            "INCALL_CLIPBOARD_TEXT" -> {
                val sharedText = obj.optString("text", "")
                if (sharedText.isNotBlank()) {
                    scope.launch(Dispatchers.Main.immediate) {
                        try {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("OurCall Shared Text", sharedText))
                            _events.tryEmit("Copied text from @${_callState.value.peerUsername} to clipboard")
                        } catch (_: Exception) {
                            _events.tryEmit("Unable to copy shared text to clipboard")
                        }
                    }
                }
            }
            "HD_PHOTO_START" -> {
                val reqId = obj.optString("requestId", "")
                if (reqId.isBlank()) return
                val totalChunks = obj.optInt("totalChunks", 1).coerceAtLeast(1)
                val totalBytes = obj.optLong("totalBytes", (totalChunks.toLong() * 32 * 1024L)).coerceAtLeast(1L)
                val expectedSha = obj.optString("sha256", "")
                incomingHdPhotoBuffers[reqId] = IncomingHdPhotoBuffer(
                    requestId = reqId,
                    totalChunks = totalChunks,
                    totalBytes = totalBytes,
                    expectedSha256 = expectedSha
                )
                _callState.update { st ->
                    if (st.activeInCallTransfer == null) {
                        st.copy(
                            activeInCallTransfer = ActiveInCallTransfer(
                                transferId = "hd_$reqId",
                                fileName = "Peer Camera HD Photo",
                                kind = InCallMediaKind.IMAGE,
                                isOutgoing = false,
                                transferredBytes = 0L,
                                totalBytes = totalBytes,
                                speedBytesPerSec = 0L,
                                isCompactBarOnly = true
                            )
                        )
                    } else st
                }
            }
            "HD_PHOTO_CHUNK" -> {
                val reqId = obj.optString("requestId", "")
                val buf = incomingHdPhotoBuffers[reqId] ?: return
                val seq = obj.optInt("seq", -1)
                if (seq < 0) return
                val chunk = try {
                    Base64.decode(obj.getString("b64"), Base64.NO_WRAP)
                } catch (_: Exception) {
                    return
                }
                val prev = buf.chunks.putIfAbsent(seq, chunk)
                if (prev == null) {
                    buf.receivedBytes += chunk.size.toLong()
                    if (seq % 4 == 0 || seq + 1 >= buf.totalChunks) {
                        val elapsedSec = ((System.currentTimeMillis() - buf.startedAtMs).coerceAtLeast(100L)) / 1000.0
                        val speed = (buf.receivedBytes / elapsedSec).toLong().coerceAtLeast(0L)
                        _callState.update { st ->
                            val curTransfer = st.activeInCallTransfer
                            if (curTransfer != null && curTransfer.transferId == "hd_$reqId") {
                                st.copy(
                                    activeInCallTransfer = curTransfer.copy(
                                        transferredBytes = buf.receivedBytes.coerceAtMost(buf.totalBytes),
                                        speedBytesPerSec = speed
                                    )
                                )
                            } else st
                        }
                    }
                }
            }
            "HD_PHOTO_END" -> {
                val reqId = obj.optString("requestId", "")
                val buf = incomingHdPhotoBuffers.remove(reqId) ?: return
                val callback = pendingHdPhotoCallbacks.remove(reqId)
                clearHdTransferBarIfMatching(reqId)
                val expectedChunks = obj.optInt("totalChunks", buf.totalChunks).coerceAtLeast(1)
                val expectedSha = obj.optString("sha256", buf.expectedSha256)
                val assembled = ByteArrayOutputStream()
                var missing = false
                for (i in 0 until expectedChunks) {
                    val part = buf.chunks[i]
                    if (part == null) {
                        missing = true
                        break
                    }
                    assembled.write(part)
                }
                val finalBytes = assembled.toByteArray()
                val integrityOk = !missing && finalBytes.isNotEmpty() &&
                    (expectedSha.isBlank() || sha256Hex(finalBytes).equals(expectedSha, ignoreCase = true))
                if (!integrityOk) {
                    _events.tryEmit("HD camera photo was incomplete — try again")
                    scope.launch(Dispatchers.Main.immediate) { callback?.invoke(false) }
                    return
                }
                val safePeer = _callState.value.peerUsername
                    .replace(Regex("[^A-Za-z0-9_-]"), "")
                    .take(20)
                    .ifBlank { "peer" }
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                    .format(java.util.Date())
                val fileName = "OurCall_HD_${safePeer}_$stamp.jpg"
                val saved = ChatMediaStorage.saveJpegBytesToPublicGallery(context, finalBytes, fileName)
                _events.tryEmit(
                    if (saved) "Full-res photo saved (${ChatMediaStorage.formatBytes(finalBytes.size.toLong())})"
                    else "Could not save HD camera photo"
                )
                scope.launch(Dispatchers.Main.immediate) { callback?.invoke(saved) }
            }
            "HD_PHOTO_ERROR" -> {
                val reqId = obj.optString("requestId", "")
                incomingHdPhotoBuffers.remove(reqId)
                clearHdTransferBarIfMatching(reqId)
                val callback = pendingHdPhotoCallbacks.remove(reqId)
                val reason = obj.optString("reason", "Could not capture peer HD photo")
                _events.tryEmit(reason)
                scope.launch(Dispatchers.Main.immediate) { callback?.invoke(false) }
            }
            "TELEMETRY_SYNC" -> {
                val pt = PeerTelemetry(
                    networkType = obj.optString("network", "Direct P2P"),
                    batteryPercent = obj.optInt("battery", -1),
                    isCharging = obj.optBoolean("charging", false),
                    isInPipMode = obj.optBoolean("pip", false),
                    isCameraEnabled = obj.optBoolean("cam", true),
                    isFrontCamera = obj.optBoolean("frontCam", true),
                    isTorchEnabled = obj.optBoolean("torch", false),
                    frontFlashStyle = FrontFlashStyle.fromWire(obj.optString("frontFlashStyle", "OFF")),
                    frontFlashWidthDp = obj.optDouble("frontFlashWidthDp", 22.0).toFloat().coerceIn(8f, 56f),
                    frontFlashBrightness = obj.optDouble("frontFlashBrightness", 1.0).toFloat().coerceIn(0.25f, 1.0f),
                    isMicMuted = obj.optBoolean("muted", false),
                    isScreenSharing = obj.optBoolean("screen", false),
                    maxCameraFps = obj.optInt("maxCamFps", 30).coerceIn(15, 120),
                    appVersion = obj.optString("appVersion", ""),
                    appVersionCode = obj.optInt("appVersionCode", 0),
                    githubRepoSlug = obj.optString("githubRepo", "")
                )
                webRtcEngine.onRemoteScreenShareStateChanged(pt.isScreenSharing)
                _callState.update { it.copy(peerTelemetry = pt) }
            }
            "INCALL_FILE_OFFER" -> {
                val offer = PendingFileOffer(
                    transferId = obj.getString("transferId"),
                    fileName = obj.optString("fileName", "shared_file"),
                    mimeType = obj.optString("mimeType", "application/octet-stream"),
                    totalBytes = obj.optLong("totalBytes", 0L),
                    isViewOnce = obj.optBoolean("viewOnce", false),
                    viewOnceDurationSeconds = obj.optLong("viewOnceDurationSeconds", 0L),
                    senderUsername = _callState.value.peerUsername
                )
                _callState.update { it.copy(pendingFileOffer = offer) }
            }
            "INCALL_FILE_ACCEPT" -> {
                val tid = obj.optString("transferId", "")
                val pending = outgoingPendingFiles.remove(tid) ?: return
                outgoingTransferJob?.cancel()
                outgoingTransferJob = scope.launch(Dispatchers.IO) {
                    streamInCallFile(
                        transferId = pending.transferId,
                        file = pending.file,
                        fileName = pending.fileName,
                        mimeType = pending.mimeType,
                        kind = InCallMediaKind.FILE,
                        isViewOnce = pending.isViewOnce,
                        viewOnceDurationSeconds = pending.viewOnceDurationSeconds
                    )
                }
            }
            "INCALL_FILE_DECLINE" -> {
                val tid = obj.optString("transferId", "")
                outgoingPendingFiles.remove(tid)
                _events.tryEmit("${_callState.value.peerUsername} declined the file")
            }
            "INCALL_MEDIA_START" -> {
                val tid = obj.getString("transferId")
                val kind = InCallMediaKind.entries.firstOrNull { it.name == obj.optString("mediaKind") }
                    ?: InCallMediaKind.FILE
                val buf = IncomingInCallBuffer(
                    transferId = tid,
                    kind = kind,
                    fileName = obj.optString("fileName", "shared_media"),
                    mimeType = obj.optString("mimeType", "application/octet-stream"),
                    totalBytes = obj.optLong("totalBytes", 1L).coerceAtLeast(1L),
                    totalChunks = obj.optInt("totalChunks", -1),
                    expectedSha256 = obj.optString("sha256", ""),
                    isViewOnce = obj.optBoolean("viewOnce", false),
                    viewOnceDurationSeconds = obj.optLong("viewOnceDurationSeconds", 0L),
                    startedAt = System.currentTimeMillis()
                )
                incomingInCallBuffers[tid] = buf
                _callState.update {
                    it.copy(
                        activeInCallTransfer = ActiveInCallTransfer(
                            transferId = tid,
                            fileName = buf.fileName,
                            kind = kind,
                            transferredBytes = 0L,
                            totalBytes = buf.totalBytes,
                            speedBytesPerSec = 0L,
                            isOutgoing = false
                        )
                    )
                }
            }
            "INCALL_MEDIA_CHUNK" -> {
                val tid = obj.optString("transferId", "")
                val buf = incomingInCallBuffers[tid] ?: return
                val seq = obj.optInt("seq", buf.chunks.size)
                val chunk = try {
                    Base64.decode(obj.getString("b64"), Base64.NO_WRAP)
                } catch (_: Exception) {
                    return
                }
                if (buf.chunks.putIfAbsent(seq, chunk) == null) {
                    buf.receivedBytes += chunk.size.toLong()
                }
                val got = buf.receivedBytes
                val elapsedSec = ((System.currentTimeMillis() - buf.startedAt).coerceAtLeast(250L)) / 1000.0
                _callState.update {
                    it.copy(
                        activeInCallTransfer = ActiveInCallTransfer(
                            transferId = tid,
                            fileName = buf.fileName,
                            kind = buf.kind,
                            transferredBytes = got,
                            totalBytes = buf.totalBytes,
                            speedBytesPerSec = (got / elapsedSec).toLong(),
                            isOutgoing = false
                        )
                    )
                }
            }
            "INCALL_MEDIA_END" -> {
                val tid = obj.optString("transferId", "")
                val buf = incomingInCallBuffers.remove(tid) ?: return
                _callState.update { it.copy(activeInCallTransfer = null) }

                val expectedChunks = obj.optInt("totalChunks", buf.totalChunks)
                    .takeIf { it > 0 } ?: buf.chunks.size
                val expectedHash = obj.optString("sha256", buf.expectedSha256)

                // Reassemble strictly in 0..expectedChunks-1 sequence order
                val assembled = ByteArrayOutputStream(buf.totalBytes.toInt().coerceIn(1024, 64 * 1024 * 1024))
                var missingChunk = false
                for (i in 0 until expectedChunks) {
                    val part = buf.chunks[i]
                    if (part == null) {
                        missingChunk = true
                        break
                    }
                    assembled.write(part)
                }
                val finalBytes = assembled.toByteArray()
                if (missingChunk || finalBytes.isEmpty()) {
                    AppDiagnosticsLogger.logError(
                        "InCallMedia",
                        "Incomplete media transfer",
                        details = "id=$tid got=${buf.chunks.size}/$expectedChunks"
                    )
                    _events.tryEmit("Transfer of ${buf.fileName} was incomplete — please send again")
                    return
                }
                if (expectedHash.isNotBlank()) {
                    val actualHash = sha256Hex(finalBytes)
                    if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                        AppDiagnosticsLogger.logError(
                            "InCallMedia",
                            "SHA-256 mismatch on in-call media",
                            details = "id=$tid expected=$expectedHash actual=$actualHash"
                        )
                        _events.tryEmit("${buf.fileName} failed integrity check — please send again")
                        return
                    }
                }

                val fallbackExt = when (buf.kind) {
                    InCallMediaKind.IMAGE -> "jpg"
                    InCallMediaKind.VIDEO -> "mp4"
                    InCallMediaKind.AUDIO -> "m4a"
                    InCallMediaKind.FILE -> "bin"
                }
                val savedFile = ChatMediaStorage.saveBytesToPrivateFile(
                    context = context,
                    bytes = finalBytes,
                    fileName = buf.fileName,
                    fallbackExt = fallbackExt
                )
                if (buf.kind == InCallMediaKind.FILE && !buf.isViewOnce) {
                    ChatMediaStorage.saveFileToPublicGallery(context, savedFile, buf.mimeType)
                    _events.tryEmit("Received ${buf.fileName}")
                } else {
                    _callState.update {
                        it.copy(
                            inCallPopupMedia = InCallPopupMedia(
                                transferId = tid,
                                kind = buf.kind,
                                filePath = savedFile.absolutePath,
                                fileName = buf.fileName,
                                mimeType = buf.mimeType,
                                isViewOnce = buf.isViewOnce,
                                viewOnceDurationSeconds = buf.viewOnceDurationSeconds,
                                senderUsername = it.peerUsername
                            )
                        )
                    }
                }
            }
            "INCALL_MEDIA_CANCEL" -> {
                val tid = obj.optString("transferId", "")
                incomingInCallBuffers.remove(tid)
                outgoingTransferJob?.cancel()
                _callState.update { it.copy(activeInCallTransfer = null) }
                _events.tryEmit("Peer cancelled the transfer")
            }
        }
    }
}
