package com.example.webrtc

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.AudioAttributes
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Range
import android.view.Surface
import com.example.crypto.CryptoManager
import com.example.data.local.FpsOption
import com.example.data.local.ResolutionOption
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.filters.FaceFilterId
import com.example.filters.VoiceFilterId
import com.example.filters.VoiceFilterProcessor
import com.example.filters.WebRtcFaceFilterProcessor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.ExternalAudioProcessingFactory
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class VideoTelemetry(
    val captureLabel: String = "1080p • 30fps",
    val actualResolution: String = "",
    val actualFps: Int = 0,
    val remoteCaptureLabel: String = "",
    val remoteActualResolution: String = "",
    val remoteActualFps: Int = 0,
    val localMaxCameraFps: Int = 30,
    val pingRttMs: Int = -1,
    val isScreenSharing: Boolean = false,
    val connectionQuality: String = "E2EE DTLS-SRTP"
)

/**
 * High-bitrate, crash-safe peer-to-peer WebRTC engine supporting:
 * - Simultaneous DUAL video streams: Camera Face (Video Transceiver #0) + Screen Share (Video Transceiver #1)
 *   so BOTH users can always see the sharer's face AND screen simultaneously!
 * - Forced exact resolution/FPS locking when a specific target is chosen vs dynamic BALANCED scaling on Auto
 * - Dedicated low-latency 48kHz IMA-ADPCM DataChannel ("ourcall-screen-audio") for Android 10+ system audio
 * - Reference-counted per-instance VideoSink sets so System PiP transitions never detach active renderers
 * - Unlimited ordered Channel for control & in-call media transfers (zero dropped chunks)
 */
class WebRtcCallEngine(private val context: Context) {

    companion object {
        private const val TAG = "WebRtcCallEngine"
        private const val DATA_CHANNEL_LABEL = "pulsecall-e2ee-sync"
        private const val SCREEN_AUDIO_CHANNEL_LABEL = "ourcall-screen-audio"
        private val STUN_SERVERS = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun3.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun4.l.google.com:19302").createIceServer()
        )
    }

    val eglBase: EglBase = EglBase.create()
    val systemAudioMixer = SystemAudioMixer()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionSeq = AtomicInteger(0)

    private val factoryLock = Any()
    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var externalAudioProcessingFactory: ExternalAudioProcessingFactory? = null
    private val voiceFilterProcessor = VoiceFilterProcessor(48_000)
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var screenAudioChannel: DataChannel? = null

    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var remoteAudioTrack: AudioTrack? = null

    private var cameraVideoSource: VideoSource? = null
    private var cameraVideoTrack: VideoTrack? = null
    private var cameraCapturer: CameraVideoCapturer? = null
    private var cameraTextureHelper: SurfaceTextureHelper? = null
    private var cameraFilterProcessor: WebRtcFaceFilterProcessor? = null
    private var lastCameraProfile: CameraCaptureProfile? = null
    private var cameraEnumeratorForRecovery: CameraEnumerator? = null
    private var cameraAvailabilityCallback: CameraManager.AvailabilityCallback? = null
    private var cameraRestartJob: kotlinx.coroutines.Job? = null
    private val cameraRestartMutex = Mutex()
    @Volatile
    private var isCameraInterrupted = false
    @Volatile
    private var isUserCameraEnabled = true
    @Volatile
    private var lastCameraFrameAtMs = 0L
    @Volatile
    private var lastCameraRestartAtMs = 0L
    private val localCameraFrameHeartbeatSink = VideoSink { _: VideoFrame ->
        lastCameraFrameAtMs = System.currentTimeMillis()
        isCameraInterrupted = false
    }

    private var screenVideoSource: VideoSource? = null
    private var screenVideoTrack: VideoTrack? = null
    private var placeholderScreenSource: VideoSource? = null
    private var placeholderScreenTrack: VideoTrack? = null
    private var screenCapturer: SafeScreenCapturer? = null
    private var screenTextureHelper: SurfaceTextureHelper? = null
    @Volatile
    var lastScreenShareError: String? = null
        private set

    private var cameraTransceiver: RtpTransceiver? = null
    private var screenTransceiver: RtpTransceiver? = null
    private var cameraTransceiverMid: String? = null
    private var screenTransceiverMid: String? = null
    private var cameraSender: RtpSender? = null
    private var screenSender: RtpSender? = null
    private var usingLegacySingleSenderForScreen = false
    private var currentIsVideoCall = true

    private val localCameraSinks = CopyOnWriteArraySet<VideoSink>()
    private val remoteCameraSinks = CopyOnWriteArraySet<VideoSink>()
    private val remoteScreenSinks = CopyOnWriteArraySet<VideoSink>()

    private var remoteCameraVideoTrack: VideoTrack? = null
    private var remoteScreenVideoTrack: VideoTrack? = null

    private val remoteScreenFrameWatcher = VideoSink { _: VideoFrame ->
        if (!_hasRemoteScreenVideo.value) {
            _hasRemoteScreenVideo.value = true
        }
    }

    private var activeCameraId: String? = null
    private var currentIsFrontCamera = true
    private var currentAdaptiveBitrate = true
    private var currentCameraResolution = ResolutionOption.AUTO
    private var currentCameraFps = FpsOption.FPS_60
    private var currentScreenResolution = ResolutionOption.P1080
    private var currentScreenFps = FpsOption.FPS_60
    @Volatile
    private var remoteCallAudioVolume: Float = 1.0f
    private var iceGatheringDeferred: CompletableDeferred<Unit>? = null
    private var statsPollingActive = false
    private val hdStillCaptureMutex = Mutex()

    private val _connectionState = MutableStateFlow(PeerConnection.PeerConnectionState.NEW)
    val connectionState: StateFlow<PeerConnection.PeerConnectionState> = _connectionState.asStateFlow()

    private val _hasRemoteVideo = MutableStateFlow(false)
    val hasRemoteVideo: StateFlow<Boolean> = _hasRemoteVideo.asStateFlow()

    private val _hasRemoteScreenVideo = MutableStateFlow(false)
    val hasRemoteScreenVideo: StateFlow<Boolean> = _hasRemoteScreenVideo.asStateFlow()

    private val _isFrontCamera = MutableStateFlow(true)
    val isFrontCamera: StateFlow<Boolean> = _isFrontCamera.asStateFlow()

    private val _activeFaceFilter = MutableStateFlow(FaceFilterId.NONE)
    val activeFaceFilter: StateFlow<FaceFilterId> = _activeFaceFilter.asStateFlow()

    fun setFaceFilter(filter: FaceFilterId) {
        _activeFaceFilter.value = filter
    }

    private val _activeVoiceFilter = MutableStateFlow(VoiceFilterId.NONE)
    val activeVoiceFilter: StateFlow<VoiceFilterId> = _activeVoiceFilter.asStateFlow()

    private var lastVoiceFilterErrorLogged: String? = null

    fun setVoiceFilter(filter: VoiceFilterId) {
        _activeVoiceFilter.value = filter
        voiceFilterProcessor.activeFilter = filter
        val apm = externalAudioProcessingFactory
        if (apm == null) {
            AppDiagnosticsLogger.logError("VoiceFilter", "ExternalAudioProcessingFactory is null when selecting $filter")
            return
        }
        try {
            // Keep native capture-post hook permanently active and short-circuit NONE in Kotlin
            // so dynamic bypass flag toggles never stall or drop the live voice changer on WebRTC's audio thread.
            apm.setBypassFlagForCapturePost(false)
            AppDiagnosticsLogger.logEvent(
                "VoiceFilter",
                "Filter updated",
                "filter=$filter framesProcessed=${voiceFilterProcessor.processedFrameCount} fmt=${voiceFilterProcessor.detectedFormat}"
            )
        } catch (e: Throwable) {
            Log.w(TAG, "Voice filter bypass keep-alive warning: ${e.message}")
            AppDiagnosticsLogger.logError("VoiceFilter", "Failed activating capture post hook for $filter", e)
        }
    }

    private val _isBackTorchEnabled = MutableStateFlow(false)
    val isBackTorchEnabled: StateFlow<Boolean> = _isBackTorchEnabled.asStateFlow()

    private val _isScreenSharing = MutableStateFlow(false)
    val isScreenSharing: StateFlow<Boolean> = _isScreenSharing.asStateFlow()

    private val _videoTelemetry = MutableStateFlow(VideoTelemetry())
    val videoTelemetry: StateFlow<VideoTelemetry> = _videoTelemetry.asStateFlow()

    private val _localIceCandidates = MutableSharedFlow<IceCandidate>(extraBufferCapacity = 64)
    val localIceCandidates: SharedFlow<IceCandidate> = _localIceCandidates.asSharedFlow()

    // Unlimited FIFO channel prevents silent chunk drops during large in-call media transfers
    private val _dataChannelMessages = Channel<String>(Channel.UNLIMITED)
    val dataChannelMessages: Flow<String> = _dataChannelMessages.receiveAsFlow()

    private val _isDataChannelOpen = MutableStateFlow(false)
    val isDataChannelOpen: StateFlow<Boolean> = _isDataChannelOpen.asStateFlow()

    enum class SetAnswerResult {
        APPLIED,
        ALREADY_APPLIED,
        DTLS_MISMATCH,
        FAILED
    }

    private val hasAppliedRemoteAnswer = AtomicBoolean(false)
    private var expectedPeerDtlsFingerprint: String? = null
    var localDtlsFingerprint: String = ""
        private set
    var remoteDtlsFingerprint: String = ""
        private set

    private fun ensureFactory(noiseSuppression: Boolean) = synchronized(factoryLock) {
        if (factory != null) return@synchronized
        val initOptions = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
            .setEnableInternalTracer(false)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(initOptions)

        val useHwAec = noiseSuppression && JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported()
        val useHwNs = noiseSuppression && JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported()
        val voiceAudioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val audioModule = JavaAudioDeviceModule.builder(context.applicationContext)
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioAttributes(voiceAudioAttrs)
            .setUseHardwareAcousticEchoCanceler(useHwAec)
            .setUseHardwareNoiseSuppressor(useHwNs)
            .setUseStereoInput(false)
            .setUseStereoOutput(false)
            .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                override fun onWebRtcAudioRecordInitError(errorMessage: String?) {
                    AppDiagnosticsLogger.logError("Audio", "AudioRecord init error: $errorMessage")
                }
                override fun onWebRtcAudioRecordStartError(
                    errorCode: JavaAudioDeviceModule.AudioRecordStartErrorCode?,
                    errorMessage: String?
                ) {
                    AppDiagnosticsLogger.logError("Audio", "AudioRecord start error ($errorCode): $errorMessage")
                }
                override fun onWebRtcAudioRecordError(errorMessage: String?) {
                    AppDiagnosticsLogger.logError("Audio", "AudioRecord runtime error: $errorMessage")
                }
            })
            .setAudioTrackErrorCallback(object : JavaAudioDeviceModule.AudioTrackErrorCallback {
                override fun onWebRtcAudioTrackInitError(errorMessage: String?) {
                    AppDiagnosticsLogger.logError("Audio", "AudioTrack init error: $errorMessage")
                }
                override fun onWebRtcAudioTrackStartError(
                    errorCode: JavaAudioDeviceModule.AudioTrackStartErrorCode?,
                    errorMessage: String?
                ) {
                    AppDiagnosticsLogger.logError("Audio", "AudioTrack start error ($errorCode): $errorMessage")
                }
                override fun onWebRtcAudioTrackError(errorMessage: String?) {
                    AppDiagnosticsLogger.logError("Audio", "AudioTrack runtime error: $errorMessage")
                }
            })
            .createAudioDeviceModule()

        audioDeviceModule = audioModule
        audioModule.setSpeakerMute(false)
        audioModule.setMicrophoneMute(false)

        val encoderFactory = DefaultVideoEncoderFactory(
            eglBase.eglBaseContext,
            true,
            true
        )
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

        val apmFactory = try {
            ExternalAudioProcessingFactory().apply {
                setCapturePostProcessing(object : ExternalAudioProcessingFactory.AudioProcessing {
                    override fun initialize(sampleRateHz: Int, numChannels: Int) {
                        voiceFilterProcessor.setSampleRate(sampleRateHz)
                    }

                    override fun reset(newRate: Int) {
                        voiceFilterProcessor.setSampleRate(newRate)
                        voiceFilterProcessor.resetState()
                    }

                    override fun process(numBands: Int, numFrames: Int, buffer: ByteBuffer) {
                        if (_activeVoiceFilter.value == VoiceFilterId.NONE) return
                        try {
                            voiceFilterProcessor.processWebRtcBuffer(numBands, numFrames, buffer) { msg ->
                                AppDiagnosticsLogger.logEvent("VoiceFilter", "APM buffer active", msg)
                            }
                        } catch (t: Throwable) {
                            val key = "${t.javaClass.simpleName}:${t.message}"
                            if (lastVoiceFilterErrorLogged != key) {
                                lastVoiceFilterErrorLogged = key
                                AppDiagnosticsLogger.logError("VoiceFilter", "APM process error ($numBands/$numFrames)", t)
                            }
                        }
                    }
                })
                setBypassFlagForCapturePost(false)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "ExternalAudioProcessingFactory unavailable: ${e.message}")
            null
        }
        externalAudioProcessingFactory = apmFactory

        val factoryBuilder = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
        if (apmFactory != null) {
            factoryBuilder.setAudioProcessingFactory(apmFactory)
        }
        factory = factoryBuilder.createPeerConnectionFactory()
    }

    fun startSession(
        isVideoCall: Boolean,
        cameraResolution: ResolutionOption,
        cameraFps: FpsOption,
        adaptiveBitrate: Boolean,
        noiseSuppression: Boolean,
        isInitiator: Boolean,
        pinnedPeerDtlsFingerprint: String? = null
    ): Int {
        releaseSession()
        val token = sessionSeq.incrementAndGet()
        ensureFactory(noiseSuppression)
        try {
            externalAudioProcessingFactory?.setBypassFlagForCapturePost(false)
        } catch (_: Throwable) {}
        hasAppliedRemoteAnswer.set(false)
        expectedPeerDtlsFingerprint = pinnedPeerDtlsFingerprint?.takeIf { it.isNotBlank() }
        currentIsVideoCall = isVideoCall
        currentCameraResolution = cameraResolution
        currentCameraFps = cameraFps
        currentAdaptiveBitrate = adaptiveBitrate
        remoteCallAudioVolume = 1.0f
        systemAudioMixer.setPlaybackVolume(1.0f)
        systemAudioMixer.setCaptureVolume(1.0f)

        val rtcConfig = PeerConnection.RTCConfiguration(STUN_SERVERS).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceCandidatePoolSize = 2
            enableDscp = true
            audioJitterBufferMaxPackets = 32
            audioJitterBufferFastAccelerate = true
        }

        val pc = factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (sessionSeq.get() != token || state == null) return
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        if (_connectionState.value != PeerConnection.PeerConnectionState.CONNECTED) {
                            _connectionState.value = PeerConnection.PeerConnectionState.CONNECTED
                            try {
                                audioDeviceModule?.setSpeakerMute(false)
                                remoteAudioTrack?.setEnabled(true)
                                remoteAudioTrack?.setVolume(remoteCallAudioVolume.coerceIn(0f, 1.25f).toDouble())
                            } catch (_: Exception) {}
                            startStatsPolling(token)
                        }
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        if (_connectionState.value != PeerConnection.PeerConnectionState.FAILED) {
                            _connectionState.value = PeerConnection.PeerConnectionState.FAILED
                        }
                    }
                    else -> Unit
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                if (sessionSeq.get() != token) return
                if (state == PeerConnection.IceGatheringState.COMPLETE) {
                    iceGatheringDeferred?.complete(Unit)
                }
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (sessionSeq.get() != token) return
                candidate?.let { _localIceCandidates.tryEmit(it) }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}

            override fun onDataChannel(channel: DataChannel?) {
                if (sessionSeq.get() != token || channel == null) return
                when (channel.label()) {
                    SCREEN_AUDIO_CHANNEL_LABEL -> attachScreenAudioChannel(channel, token)
                    else -> attachDataChannel(channel, token)
                }
            }

            override fun onRenegotiationNeeded() {}

            override fun onTrack(transceiver: RtpTransceiver?) {
                if (sessionSeq.get() != token) return
                val track = try { transceiver?.receiver?.track() } catch (_: Exception) { null }
                when (track) {
                    is VideoTrack -> bindRemoteVideoTrack(track, transceiver)
                    is AudioTrack -> bindRemoteAudioTrack(track)
                }
            }

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                if (sessionSeq.get() != token) return
                val track = try { receiver?.track() } catch (_: Exception) { null }
                when (track) {
                    is VideoTrack -> bindRemoteVideoTrack(track, transceiver = null)
                    is AudioTrack -> bindRemoteAudioTrack(track)
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (sessionSeq.get() != token || newState == null) return
                _connectionState.value = newState
                if (newState == PeerConnection.PeerConnectionState.CONNECTED) {
                    try {
                        audioDeviceModule?.setSpeakerMute(false)
                        remoteAudioTrack?.setEnabled(true)
                        remoteAudioTrack?.setVolume(remoteCallAudioVolume.coerceIn(0f, 1.25f).toDouble())
                    } catch (_: Exception) {}
                    reapplyActiveVideoEncoding()
                    startStatsPolling(token)
                }
            }
        }) ?: throw IllegalStateException("Unable to initialize WebRTC PeerConnection")

        peerConnection = pc
        try {
            audioDeviceModule?.setSpeakerMute(false)
            audioDeviceModule?.setMicrophoneMute(false)
        } catch (_: Exception) {}

        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", noiseSuppression.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", noiseSuppression.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", noiseSuppression.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("googTypingNoiseDetection", "false"))
        }
        val aSource = factory!!.createAudioSource(audioConstraints)
        audioSource = aSource
        val aTrack = factory!!.createAudioTrack("ourcall_audio_$token", aSource)
        aTrack.setEnabled(true)
        localAudioTrack = aTrack
        val audioSender = pc.addTrack(aTrack, listOf("ourcall_stream"))
        configureHighPriorityAudioEncoding(audioSender)

        // Pre-create an idle (0-CPU, 0-bandwidth) placeholder screen VideoTrack so BOTH Initiator
        // and Answerer negotiate a full bidirectional SEND_RECV screen transceiver with a real SSRC.
        val idleScreenSlotTrack = createPlaceholderScreenTrack(token)

        if (isVideoCall) {
            prepareCameraVideoTrack(cameraResolution, cameraFps, token)
            if (isInitiator) {
                cameraVideoTrack?.let { camTrack ->
                    val camInit = RtpTransceiver.RtpTransceiverInit(
                        RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
                        listOf("ourcall_stream")
                    )
                    val camTx = try {
                        pc.addTransceiver(camTrack, camInit)
                    } catch (_: Exception) {
                        null
                    }
                    val camSender = camTx?.sender ?: pc.addTrack(camTrack, listOf("ourcall_stream"))
                    cameraTransceiver = camTx
                    cameraSender = camSender
                    lastCameraProfile?.let { prof ->
                        configureHighQualityEncoding(camSender, prof, cameraResolution, adaptiveBitrate)
                    }
                }
                // Pre-allocate second video transceiver for simultaneous Screen Share (Camera + Screen!)
                val screenInit = RtpTransceiver.RtpTransceiverInit(
                    RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
                    listOf("ourcall_screen")
                )
                val scrTx = if (idleScreenSlotTrack != null) {
                    pc.addTransceiver(idleScreenSlotTrack, screenInit)
                } else {
                    pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, screenInit)
                }
                screenTransceiver = scrTx
                screenSender = scrTx?.sender
            }
        } else if (isInitiator) {
            // Even in audio calls, allocate a video transceiver so screen sharing works seamlessly if started!
            val screenInit = RtpTransceiver.RtpTransceiverInit(
                RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
                listOf("ourcall_screen")
            )
            val scrTx = if (idleScreenSlotTrack != null) {
                pc.addTransceiver(idleScreenSlotTrack, screenInit)
            } else {
                pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, screenInit)
            }
            screenTransceiver = scrTx
            screenSender = scrTx?.sender
        }

        if (isInitiator) {
            val dcInit = DataChannel.Init().apply { ordered = true }
            pc.createDataChannel(DATA_CHANNEL_LABEL, dcInit)?.let { attachDataChannel(it, token) }

            // Unordered, zero-retransmit real-time SCTP channel so one lost packet never stalls
            // subsequent screen-share audio frames behind TCP-style head-of-line blocking.
            val audioDcInit = DataChannel.Init().apply {
                ordered = false
                maxRetransmits = 0
            }
            pc.createDataChannel(SCREEN_AUDIO_CHANNEL_LABEL, audioDcInit)?.let { attachScreenAudioChannel(it, token) }
        }
        return token
    }

    private fun bindRemoteAudioTrack(track: AudioTrack) {
        remoteAudioTrack = track
        track.setEnabled(true)
        try { track.setVolume(remoteCallAudioVolume.coerceIn(0f, 1.25f).toDouble()) } catch (_: Exception) {}
        try { audioDeviceModule?.setSpeakerMute(false) } catch (_: Exception) {}
    }

    private fun createPlaceholderScreenTrack(token: Int): VideoTrack? {
        val f = factory ?: return null
        return try {
            val src = f.createVideoSource(true)
            val trk = f.createVideoTrack("ourcall_screen_slot_$token", src)
            trk.setEnabled(false)
            placeholderScreenSource = src
            placeholderScreenTrack = trk
            trk
        } catch (e: Exception) {
            Log.w(TAG, "Placeholder screen track creation warning: ${e.message}")
            null
        }
    }

    /**
     * Binds a remote VideoTrack to either the camera slot or the screen-share slot.
     * IMPORTANT: NEVER calls `peerConnection.transceivers` here — in Android libwebrtc,
     * `PeerConnection.getTransceivers()` disposes all previously-returned RtpTransceiver,
     * RtpSender, RtpReceiver, and MediaStreamTrack wrappers!
     */
    private fun bindRemoteVideoTrack(
        track: VideoTrack,
        transceiver: RtpTransceiver?,
        explicitIsScreenSlot: Boolean? = null
    ) {
        val trackId = try { track.id() } catch (_: Exception) { return }
        val txMid = try { transceiver?.mid } catch (_: Exception) { null }
        val existingCamId = try { remoteCameraVideoTrack?.id() } catch (_: Exception) { null }
        val existingScreenId = try { remoteScreenVideoTrack?.id() } catch (_: Exception) { null }

        val isScreenSlot = explicitIsScreenSlot ?: when {
            !currentIsVideoCall -> true
            screenTransceiverMid != null && txMid != null && txMid == screenTransceiverMid -> true
            cameraTransceiverMid != null && txMid != null && txMid == cameraTransceiverMid -> false
            existingScreenId != null && existingScreenId == trackId -> true
            existingCamId != null && existingCamId == trackId -> false
            existingCamId != null -> true
            else -> false
        }

        if (!isScreenSlot) {
            if (existingCamId == trackId) {
                try { track.setEnabled(true) } catch (_: Exception) {}
                return
            }
            remoteCameraVideoTrack?.let { old ->
                remoteCameraSinks.forEach { sink ->
                    try { old.removeSink(sink) } catch (_: Exception) {}
                }
            }
            remoteCameraVideoTrack = track
            try { track.setEnabled(true) } catch (_: Exception) {}
            remoteCameraSinks.forEach { sink ->
                try { track.addSink(sink) } catch (_: Exception) {}
            }
            _hasRemoteVideo.value = true
        } else {
            if (existingScreenId == trackId) {
                try { track.setEnabled(true) } catch (_: Exception) {}
                return
            }
            remoteScreenVideoTrack?.let { old ->
                try { old.removeSink(remoteScreenFrameWatcher) } catch (_: Exception) {}
                remoteScreenSinks.forEach { sink ->
                    try { old.removeSink(sink) } catch (_: Exception) {}
                }
            }
            remoteScreenVideoTrack = track
            try { track.setEnabled(true) } catch (_: Exception) {}
            try { track.addSink(remoteScreenFrameWatcher) } catch (_: Exception) {}
            remoteScreenSinks.forEach { sink ->
                try { track.addSink(sink) } catch (_: Exception) {}
            }
        }
    }

    private var delayedScreenAudioStopJob: kotlinx.coroutines.Job? = null

    fun restoreRemoteAudioPlayback() {
        try {
            audioDeviceModule?.setSpeakerMute(false)
            remoteAudioTrack?.let { tr ->
                tr.setEnabled(true)
                tr.setVolume(remoteCallAudioVolume.coerceIn(0f, 1.5f).toDouble())
            }
        } catch (_: Exception) {}
    }

    fun onRemoteScreenShareStateChanged(isPeerSharing: Boolean) {
        if (isPeerSharing) {
            delayedScreenAudioStopJob?.cancel()
            delayedScreenAudioStopJob = null
            try { remoteScreenVideoTrack?.setEnabled(true) } catch (_: Exception) {}
            restoreRemoteAudioPlayback()
        } else {
            _hasRemoteScreenVideo.value = false
            // Debounce stopping playback so a stale TELEMETRY_SYNC packet never cuts off active screen audio
            if (delayedScreenAudioStopJob?.isActive != true) {
                val token = sessionSeq.get()
                delayedScreenAudioStopJob = scope.launch {
                    delay(1_400L)
                    if (sessionSeq.get() != token) return@launch
                    if (!systemAudioMixer.hasRecentIncomingAudio(1_300L)) {
                        systemAudioMixer.stopPlayback()
                    }
                    restoreRemoteAudioPlayback()
                }
            }
        }
    }

    private fun prepareCameraVideoTrack(
        resolution: ResolutionOption,
        fpsOption: FpsOption,
        token: Int
    ) {
        val hasCameraPerm = ContextCompat.checkSelfPermission(
            context.applicationContext,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCameraPerm) {
            AppDiagnosticsLogger.logError("Camera", "CAMERA permission missing during video call init; skipping local camera.")
            return
        }

        val appCtx = context.applicationContext
        val f = factory ?: return

        try {
            val useCamera2 = try {
                Camera2Enumerator.isSupported(appCtx)
            } catch (_: Throwable) {
                false
            }
            val enumerator = if (useCamera2) Camera2Enumerator(appCtx) else Camera1Enumerator(false)
            val deviceNames = try {
                enumerator.deviceNames
            } catch (t: Throwable) {
                AppDiagnosticsLogger.logError("Camera", "Camera2 device enumeration failed, falling back to Camera1", t)
                Camera1Enumerator(false).deviceNames
            }
            val effectiveEnumerator = if (useCamera2 && deviceNames.isEmpty()) Camera1Enumerator(false) else enumerator
            val effectiveNames = if (effectiveEnumerator !== enumerator) effectiveEnumerator.deviceNames else deviceNames
            cameraEnumeratorForRecovery = effectiveEnumerator

            val frontCandidates = effectiveNames.filter { effectiveEnumerator.isFrontFacing(it) }
            val backCandidates = effectiveNames.filter { effectiveEnumerator.isBackFacing(it) }
            val frontCamera = CameraCapabilityHelper.selectPrimaryCameraId(context, frontCandidates, isFront = true)
            val backCamera = CameraCapabilityHelper.selectPrimaryCameraId(context, backCandidates, isFront = false)
            val chosenCamera = frontCamera ?: backCamera ?: effectiveNames.firstOrNull() ?: return
            activeCameraId = chosenCamera
            currentIsFrontCamera = (chosenCamera == frontCamera)
            _isFrontCamera.value = currentIsFrontCamera
            isUserCameraEnabled = true
            isCameraInterrupted = false
            lastCameraFrameAtMs = System.currentTimeMillis()

            val profile = CameraCapabilityHelper.selectProfileForOptions(context, chosenCamera, resolution, fpsOption)
            val camMaxFps = CameraCapabilityHelper.getMaxSupportedCameraFps(context, chosenCamera, profile.width, profile.height)
            lastCameraProfile = profile
            _videoTelemetry.value = _videoTelemetry.value.copy(
                captureLabel = profile.label,
                actualResolution = "${profile.width}x${profile.height}",
                actualFps = profile.fps,
                localMaxCameraFps = camMaxFps,
                isScreenSharing = false
            )

            val capturer = effectiveEnumerator.createCapturer(chosenCamera, createCameraEventsHandler(token))
                ?: (if (effectiveEnumerator is Camera2Enumerator) {
                    val c1 = Camera1Enumerator(false)
                    val c1Name = c1.deviceNames.firstOrNull { c1.isFrontFacing(it) } ?: c1.deviceNames.firstOrNull()
                    c1Name?.let { c1.createCapturer(it, createCameraEventsHandler(token)) }
                } else null)
                ?: return
            cameraCapturer = capturer

            val vSource = f.createVideoSource(false)
            cameraVideoSource = vSource
            try {
                val longEdge = maxOf(profile.width, profile.height)
                val shortEdge = minOf(profile.width, profile.height)
                vSource.adaptOutputFormat(
                    longEdge,
                    shortEdge,
                    shortEdge,
                    longEdge,
                    (profile.fps + 2).coerceAtMost(120)
                )
            } catch (_: Throwable) {}
            val helper = SurfaceTextureHelper.create("OurCallCam_$token", eglBase.eglBaseContext)
            cameraTextureHelper = helper
            val filterProc = WebRtcFaceFilterProcessor(vSource.capturerObserver) { _activeFaceFilter.value }
            cameraFilterProcessor = filterProc
            capturer.initialize(helper, appCtx, filterProc)
            try {
                capturer.startCapture(profile.width, profile.height, profile.fps)
            } catch (e: Throwable) {
                Log.w(TAG, "Capture ${profile.width}x${profile.height}@${profile.fps} fallback to 640x480@30", e)
                try {
                    capturer.startCapture(1280, 720, 30)
                } catch (_: Throwable) {
                    try {
                        capturer.startCapture(640, 480, 24)
                    } catch (inner: Throwable) {
                        isCameraInterrupted = true
                        AppDiagnosticsLogger.logError("Camera", "Initial camera capture busy/unavailable; will auto-resume", inner)
                    }
                }
            }
            if (effectiveEnumerator is Camera2Enumerator) {
                scheduleLockActiveCameraFpsRange(profile.fps, profile.width, profile.height, token)
            }

            val vTrack = f.createVideoTrack("ourcall_cam_$token", vSource)
            vTrack.setEnabled(true)
            cameraVideoTrack = vTrack
            try { vTrack.addSink(localCameraFrameHeartbeatSink) } catch (_: Throwable) {}
            localCameraSinks.forEach { sink ->
                try { vTrack.addSink(sink) } catch (_: Throwable) {}
            }
            registerCameraAvailabilityCallback(token)
        } catch (t: Throwable) {
            isCameraInterrupted = true
            AppDiagnosticsLogger.logError("Camera", "Failed initializing camera video track on call start", t)
            try { cameraCapturer?.dispose() } catch (_: Throwable) {}
            cameraCapturer = null
            try { cameraTextureHelper?.dispose() } catch (_: Throwable) {}
            cameraTextureHelper = null
        }
    }

    private fun createCameraEventsHandler(token: Int): CameraVideoCapturer.CameraEventsHandler {
        return object : CameraVideoCapturer.CameraEventsHandler {
            override fun onCameraError(errorDescription: String?) {
                if (sessionSeq.get() != token) return
                Log.w(TAG, "Camera error: $errorDescription")
                isCameraInterrupted = true
                AppDiagnosticsLogger.logEvent("Camera", "Camera interrupted (error)", errorDescription ?: "unknown")
                scheduleCameraRestart(token, delayMs = 350L)
            }

            override fun onCameraDisconnected() {
                if (sessionSeq.get() != token) return
                Log.w(TAG, "Camera disconnected (likely claimed by another app)")
                isCameraInterrupted = true
                AppDiagnosticsLogger.logEvent("Camera", "Camera disconnected", "Will auto-resume when released")
                scheduleCameraRestart(token, delayMs = 250L)
            }

            override fun onCameraFreezed(errorDescription: String?) {
                if (sessionSeq.get() != token) return
                Log.w(TAG, "Camera frozen: $errorDescription")
                isCameraInterrupted = true
                scheduleCameraRestart(token, delayMs = 300L)
            }

            override fun onCameraOpening(cameraName: String?) {
                if (sessionSeq.get() != token) return
                if (!cameraName.isNullOrBlank()) {
                    activeCameraId = cameraName
                }
            }

            override fun onFirstFrameAvailable() {
                if (sessionSeq.get() != token) return
                isCameraInterrupted = false
                lastCameraFrameAtMs = System.currentTimeMillis()
            }

            override fun onCameraClosed() {
                if (sessionSeq.get() != token) return
                if (currentIsVideoCall && isUserCameraEnabled && peerConnection != null) {
                    isCameraInterrupted = true
                }
            }
        }
    }

    private fun registerCameraAvailabilityCallback(token: Int) {
        unregisterCameraAvailabilityCallback()
        val cm = context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val callback = object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(cameraId: String) {
                if (sessionSeq.get() != token) return
                if (!currentIsVideoCall || !isUserCameraEnabled || peerConnection == null) return
                val targetId = activeCameraId
                if (targetId != null && cameraId != targetId) return
                val now = System.currentTimeMillis()
                val stalled = lastCameraFrameAtMs > 0L && (now - lastCameraFrameAtMs) > 2_000L
                if (isCameraInterrupted || cameraCapturer == null || stalled) {
                    Log.d(TAG, "Camera $cameraId released by other app — auto-resuming call camera")
                    scheduleCameraRestart(token, delayMs = 150L)
                }
            }
        }
        try {
            cm.registerAvailabilityCallback(callback, Handler(Looper.getMainLooper()))
            cameraAvailabilityCallback = callback
        } catch (e: Exception) {
            Log.w(TAG, "Could not register CameraManager.AvailabilityCallback: ${e.message}")
        }
    }

    private fun unregisterCameraAvailabilityCallback() {
        val cb = cameraAvailabilityCallback ?: return
        cameraAvailabilityCallback = null
        try {
            val cm = context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            cm?.unregisterAvailabilityCallback(cb)
        } catch (_: Exception) {}
    }

    private fun scheduleCameraRestart(token: Int, delayMs: Long = 200L) {
        if (sessionSeq.get() != token) return
        if (!currentIsVideoCall || !isUserCameraEnabled || peerConnection == null) return
        cameraRestartJob?.cancel()
        cameraRestartJob = scope.launch {
            delay(delayMs)
            restartCameraCaptureInternal(token)
        }
    }

    /**
     * Called when the app returns to foreground (Activity onResume / leaving PiP) so a camera
     * stolen by another app immediately resumes without needing a call restart.
     */
    fun ensureCameraActiveOnForeground() {
        val token = sessionSeq.get()
        if (!currentIsVideoCall || !isUserCameraEnabled || peerConnection == null || cameraVideoSource == null) return
        val now = System.currentTimeMillis()
        val stalled = lastCameraFrameAtMs > 0L && (now - lastCameraFrameAtMs) > 1_800L
        if (isCameraInterrupted || cameraCapturer == null || stalled) {
            Log.d(TAG, "Foreground camera check triggered recovery (interrupted=$isCameraInterrupted stalled=$stalled)")
            scheduleCameraRestart(token, delayMs = 120L)
        }
    }

    private suspend fun restartCameraCaptureInternal(token: Int) {
        cameraRestartMutex.withLock {
            if (sessionSeq.get() != token) return
            if (!currentIsVideoCall || !isUserCameraEnabled || peerConnection == null) return
            val vSource = cameraVideoSource ?: return
            val vTrack = cameraVideoTrack ?: return

            val now = System.currentTimeMillis()
            if ((now - lastCameraRestartAtMs) < 600L) return
            lastCameraRestartAtMs = now

            val hasCameraPerm = ContextCompat.checkSelfPermission(
                context.applicationContext,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasCameraPerm) return

            val appCtx = context.applicationContext
            val oldCapturer = cameraCapturer
            val oldHelper = cameraTextureHelper
            val oldFilter = cameraFilterProcessor
            cameraCapturer = null
            cameraTextureHelper = null
            cameraFilterProcessor = null

            try { oldCapturer?.stopCapture() } catch (_: Throwable) {}
            try { oldCapturer?.dispose() } catch (_: Throwable) {}
            try { oldHelper?.dispose() } catch (_: Throwable) {}
            try { oldFilter?.close() } catch (_: Throwable) {}

            try {
                val enumerator = cameraEnumeratorForRecovery ?: run {
                    val useC2 = runCatching { Camera2Enumerator.isSupported(appCtx) }.getOrDefault(false)
                    if (useC2) Camera2Enumerator(appCtx) else Camera1Enumerator(false)
                }.also { cameraEnumeratorForRecovery = it }

                val names = enumerator.deviceNames
                val candidates = names.filter {
                    if (currentIsFrontCamera) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
                }
                val chosenCamera = CameraCapabilityHelper.selectPrimaryCameraId(context, candidates, currentIsFrontCamera)
                    ?: activeCameraId
                    ?: names.firstOrNull()
                    ?: return
                activeCameraId = chosenCamera

                val profile = CameraCapabilityHelper.selectProfileForOptions(
                    context, chosenCamera, currentCameraResolution, currentCameraFps
                )
                lastCameraProfile = profile
                try {
                    val longEdge = maxOf(profile.width, profile.height)
                    val shortEdge = minOf(profile.width, profile.height)
                    vSource.adaptOutputFormat(
                        longEdge,
                        shortEdge,
                        shortEdge,
                        longEdge,
                        (profile.fps + 2).coerceAtMost(120)
                    )
                } catch (_: Throwable) {}

                val newCapturer = enumerator.createCapturer(chosenCamera, createCameraEventsHandler(token))
                    ?: return
                val newHelper = SurfaceTextureHelper.create("OurCallCamRec_${token}_${System.currentTimeMillis()}", eglBase.eglBaseContext)
                val newFilter = WebRtcFaceFilterProcessor(vSource.capturerObserver) { _activeFaceFilter.value }

                cameraCapturer = newCapturer
                cameraTextureHelper = newHelper
                cameraFilterProcessor = newFilter

                newCapturer.initialize(newHelper, appCtx, newFilter)
                var started = false
                try {
                    newCapturer.startCapture(profile.width, profile.height, profile.fps)
                    started = true
                } catch (e: Throwable) {
                    Log.w(TAG, "Camera restart ${profile.width}x${profile.height}@${profile.fps} failed (${e.message}); trying 720p")
                    try {
                        newCapturer.startCapture(1280, 720, 30)
                        started = true
                    } catch (e2: Throwable) {
                        Log.w(TAG, "Camera still busy (${e2.message}); waiting for availability callback")
                    }
                }

                if (started) {
                    isCameraInterrupted = false
                    lastCameraFrameAtMs = System.currentTimeMillis()
                    try { vTrack.setEnabled(isUserCameraEnabled) } catch (_: Throwable) {}
                    if (enumerator is Camera2Enumerator) {
                        scheduleLockActiveCameraFpsRange(profile.fps, profile.width, profile.height, token)
                    }
                    if (!_isScreenSharing.value) {
                        configureHighQualityEncoding(
                            cameraSender,
                            profile,
                            currentCameraResolution,
                            currentAdaptiveBitrate,
                            currentCameraFps
                        )
                    }
                    AppDiagnosticsLogger.logEvent("Camera", "Camera auto-resumed", "${profile.width}x${profile.height}@${profile.fps}")
                } else {
                    isCameraInterrupted = true
                    cameraCapturer = null
                    cameraTextureHelper = null
                    cameraFilterProcessor = null
                    try { newCapturer.dispose() } catch (_: Throwable) {}
                    try { newHelper.dispose() } catch (_: Throwable) {}
                    try { newFilter.close() } catch (_: Throwable) {}
                }
            } catch (t: Throwable) {
                isCameraInterrupted = true
                Log.w(TAG, "Camera restart attempt failed: ${t.message}")
            }
        }
    }

    fun getActiveCameraMaxFps(): Int {
        val prof = lastCameraProfile
        return CameraCapabilityHelper.getMaxSupportedCameraFps(
            context = context,
            cameraId = activeCameraId,
            width = prof?.width ?: 0,
            height = prof?.height ?: 0
        )
    }

    /**
     * Dynamically adjusts live Camera video quality independently of Screen Share,
     * clamping FPS strictly to what this device's active camera lens truly supports (e.g. 30 or 60 FPS)
     * and locking Camera2's AE target FPS range so it holds steady FPS without dropping to 1 FPS.
     */
    fun updateCameraQuality(
        resolution: ResolutionOption,
        fpsOption: FpsOption,
        adaptiveBitrate: Boolean
    ): CameraCaptureProfile {
        currentAdaptiveBitrate = adaptiveBitrate
        currentCameraResolution = resolution
        currentCameraFps = fpsOption
        val profile = CameraCapabilityHelper.selectProfileForOptions(context, activeCameraId, resolution, fpsOption)
        val camMaxFps = CameraCapabilityHelper.getMaxSupportedCameraFps(context, activeCameraId, profile.width, profile.height)
        lastCameraProfile = profile
        try {
            val longEdge = maxOf(profile.width, profile.height)
            val shortEdge = minOf(profile.width, profile.height)
            cameraVideoSource?.adaptOutputFormat(
                longEdge,
                shortEdge,
                shortEdge,
                longEdge,
                (profile.fps + 2).coerceAtMost(120)
            )
            cameraCapturer?.changeCaptureFormat(profile.width, profile.height, profile.fps)
        } catch (_: Exception) {}
        configureHighQualityEncoding(cameraSender, profile, resolution, adaptiveBitrate, fpsOption)
        scheduleLockActiveCameraFpsRange(profile.fps, profile.width, profile.height, sessionSeq.get())
        if (!_isScreenSharing.value) {
            _videoTelemetry.value = _videoTelemetry.value.copy(
                captureLabel = profile.label,
                actualResolution = "${profile.width}x${profile.height}",
                actualFps = profile.fps,
                localMaxCameraFps = camMaxFps,
                isScreenSharing = false
            )
        }
        return profile
    }

    /**
     * Dynamically adjusts live Screen Share resolution & FPS (locking exact target unless AUTO is chosen).
     */
    fun updateScreenShareQuality(
        resolution: ResolutionOption,
        fpsOption: FpsOption,
        adaptiveBitrate: Boolean
    ) {
        currentAdaptiveBitrate = adaptiveBitrate
        currentScreenResolution = resolution
        currentScreenFps = fpsOption
        if (!_isScreenSharing.value) return
        val profile = CameraCapabilityHelper.screenProfileForOptions(context, resolution, fpsOption)
        try {
            val longEdge = maxOf(profile.width, profile.height)
            val shortEdge = minOf(profile.width, profile.height)
            screenVideoSource?.adaptOutputFormat(longEdge, shortEdge, shortEdge, longEdge, profile.fps)
            screenCapturer?.changeCaptureFormat(profile.width, profile.height, profile.fps)
        } catch (_: Exception) {}
        val activeScreenSender = if (usingLegacySingleSenderForScreen) cameraSender else screenSender
        configureHighQualityEncoding(
            sender = activeScreenSender,
            profile = profile,
            resolutionOption = resolution,
            adaptiveBitrate = adaptiveBitrate,
            fpsOption = fpsOption,
            isScreenShare = true
        )
        _videoTelemetry.value = _videoTelemetry.value.copy(
            captureLabel = profile.label,
            actualResolution = "${profile.width}x${profile.height}",
            actualFps = profile.fps,
            isScreenSharing = true
        )
    }

    /**
     * Starts high-FPS Screen Sharing (up to 120 FPS) on the dedicated second WebRTC video transceiver
     * WHILE KEEPING THE CAMERA STREAM LIVE, plus streams Android 10+ system audio over the screen-audio channel!
     */
    fun startScreenShare(
        projectionIntent: Intent,
        resolution: ResolutionOption,
        fpsOption: FpsOption,
        onProjectionStopped: () -> Unit,
        resultCode: Int = Activity.RESULT_OK
    ): Boolean {
        lastScreenShareError = null
        val pc = peerConnection ?: run {
            lastScreenShareError = "Call connection is not active yet"
            return false
        }
        val f = factory ?: run {
            lastScreenShareError = "Video engine not initialized"
            return false
        }
        stopScreenShareInternal()

        currentScreenResolution = resolution
        currentScreenFps = fpsOption
        val profile = CameraCapabilityHelper.screenProfileForOptions(context, resolution, fpsOption)

        return try {
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    stopScreenShare()
                    onProjectionStopped()
                }
            }
            val capturer = SafeScreenCapturer(
                resultCode = resultCode,
                projectionPermissionData = projectionIntent,
                externalCallback = callback
            )
            screenCapturer = capturer

            // Use standard motion rate-control (isScreencast=false) so scrolling, animations, and video
            // stay smooth at 30-60 FPS instead of triggering WebRTC's aggressive 1-2 FPS slide-deck drop.
            val sSource = f.createVideoSource(false)
            screenVideoSource = sSource
            try {
                val longEdge = maxOf(profile.width, profile.height)
                val shortEdge = minOf(profile.width, profile.height)
                sSource.adaptOutputFormat(longEdge, shortEdge, shortEdge, longEdge, profile.fps)
            } catch (_: Exception) {}
            val helper = SurfaceTextureHelper.create("OurCallScreen_${sessionSeq.get()}", eglBase.eglBaseContext)
            screenTextureHelper = helper
            capturer.initialize(helper, context.applicationContext, sSource.capturerObserver)
            capturer.startCapture(profile.width, profile.height, profile.fps)

            // Capture Android 10+ system playback audio and stream encoded 20ms IMA-ADPCM packets over DataChannel
            try {
                val projection = capturer.activeMediaProjection
                if (projection != null) {
                    systemAudioMixer.start(projection) { encodedPacket ->
                        sendScreenAudioPacket(encodedPacket)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "System audio mixer start warning: ${e.message}")
            }

            val sTrack = f.createVideoTrack("ourcall_screen_${sessionSeq.get()}", sSource)
            sTrack.setEnabled(true)
            screenVideoTrack = sTrack

            val dedicatedScreenSender = screenSender
            val cachedScreenTx = screenTransceiver
            if (cachedScreenTx != null) {
                try {
                    cachedScreenTx.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
                } catch (_: Exception) {}
            }
            val currentTxDir = try { cachedScreenTx?.currentDirection } catch (_: Exception) { null }
            val screenTxCanSend = dedicatedScreenSender != null &&
                (cachedScreenTx == null ||
                    currentTxDir == null ||
                    currentTxDir == RtpTransceiver.RtpTransceiverDirection.SEND_RECV ||
                    currentTxDir == RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)

            if (screenTxCanSend && dedicatedScreenSender != null) {
                usingLegacySingleSenderForScreen = false
                try {
                    if (dedicatedScreenSender.streams.isNullOrEmpty()) {
                        dedicatedScreenSender.streams = listOf("ourcall_screen")
                    }
                } catch (_: Exception) {}
                dedicatedScreenSender.setTrack(sTrack, false)
                throttleCameraForScreenShare()
                configureHighQualityEncoding(
                    sender = dedicatedScreenSender,
                    profile = profile,
                    resolutionOption = resolution,
                    adaptiveBitrate = currentAdaptiveBitrate,
                    fpsOption = fpsOption,
                    isScreenShare = true
                )
            } else if (cameraSender != null) {
                // Fallback when peer's screen transceiver negotiated recvonly/inactive
                usingLegacySingleSenderForScreen = true
                cameraSender?.setTrack(sTrack, false)
                configureHighQualityEncoding(
                    sender = cameraSender,
                    profile = profile,
                    resolutionOption = resolution,
                    adaptiveBitrate = currentAdaptiveBitrate,
                    fpsOption = fpsOption,
                    isScreenShare = true
                )
            } else {
                usingLegacySingleSenderForScreen = false
                val newSender = pc.addTrack(sTrack, listOf("ourcall_screen"))
                screenSender = newSender
                configureHighQualityEncoding(
                    sender = newSender,
                    profile = profile,
                    resolutionOption = resolution,
                    adaptiveBitrate = currentAdaptiveBitrate,
                    fpsOption = fpsOption,
                    isScreenShare = true
                )
            }

            _isScreenSharing.value = true
            restoreRemoteAudioPlayback()
            _videoTelemetry.value = _videoTelemetry.value.copy(
                captureLabel = profile.label,
                actualResolution = "${profile.width}x${profile.height}",
                actualFps = profile.fps,
                isScreenSharing = true
            )
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Screen share failed: ${t.message}", t)
            lastScreenShareError = t.message
            stopScreenShareInternal()
            false
        }
    }

    fun stopScreenShare() {
        stopScreenShareInternal()
    }

    /**
     * Requests a gentle non-destructive ICE restart on the live PeerConnection
     * so transient mobile/Wi-Fi hiccups recover without tearing down audio/video.
     */
    fun restartIce() {
        try {
            peerConnection?.restartIce()
        } catch (e: Exception) {
            Log.w(TAG, "ICE restart skipped: ${e.message}")
        }
    }

    private fun stopScreenShareInternal() {
        systemAudioMixer.stopCapture()
        if (usingLegacySingleSenderForScreen && cameraVideoTrack != null) {
            try {
                cameraSender?.setTrack(cameraVideoTrack, false)
                lastCameraProfile?.let { prof ->
                    configureHighQualityEncoding(cameraSender, prof, currentCameraResolution, currentAdaptiveBitrate)
                }
            } catch (_: Exception) {}
            usingLegacySingleSenderForScreen = false
        } else {
            try { screenSender?.setTrack(placeholderScreenTrack, false) } catch (_: Exception) {}
        }

        try { screenCapturer?.stopCapture() } catch (_: Exception) {}
        try { screenCapturer?.dispose() } catch (_: Exception) {}
        screenCapturer = null
        try { screenVideoTrack?.dispose() } catch (_: Exception) {}
        screenVideoTrack = null
        try { screenVideoSource?.dispose() } catch (_: Exception) {}
        screenVideoSource = null
        try { screenTextureHelper?.dispose() } catch (_: Exception) {}
        screenTextureHelper = null
        _isScreenSharing.value = false
        restoreCameraAfterScreenShare()
        restoreRemoteAudioPlayback()

        lastCameraProfile?.let { prof ->
            _videoTelemetry.value = _videoTelemetry.value.copy(
                captureLabel = prof.label,
                actualResolution = "${prof.width}x${prof.height}",
                actualFps = prof.fps,
                isScreenSharing = false
            )
        }
    }

    private fun configureHighPriorityAudioEncoding(sender: RtpSender?) {
        if (sender == null) return
        try {
            val params = sender.parameters
            params.encodings.forEach { enc ->
                enc.bitratePriority = 4.0
                enc.networkPriority = 3
                enc.maxBitrateBps = 48_000
            }
            sender.parameters = params
        } catch (e: Exception) {
            Log.d(TAG, "Could not tune audio sender priority: ${e.message}")
        }
    }

    /**
     * Scales the live camera corner-PiP stream down while Screen Share is active so both
     * streams never fight over the phone's single hardware video encoder or Wi-Fi uplink.
     */
    private fun throttleCameraForScreenShare() {
        val camSender = cameraSender ?: return
        if (usingLegacySingleSenderForScreen) return
        try {
            val params = camSender.parameters
            params.degradationPreference = RtpParameters.DegradationPreference.BALANCED
            params.encodings.forEach { enc ->
                enc.scaleResolutionDownBy = 2.0
                enc.maxFramerate = 15
                enc.minBitrateBps = 80_000
                enc.maxBitrateBps = 450_000
                enc.bitratePriority = 1.0
                enc.networkPriority = 1
            }
            camSender.parameters = params
        } catch (e: Exception) {
            Log.d(TAG, "Camera PiP throttle skipped: ${e.message}")
        }
    }

    private fun restoreCameraAfterScreenShare() {
        val camSender = cameraSender ?: return
        val prof = lastCameraProfile ?: return
        try {
            configureHighQualityEncoding(
                sender = camSender,
                profile = prof,
                resolutionOption = currentCameraResolution,
                adaptiveBitrate = currentAdaptiveBitrate,
                fpsOption = currentCameraFps,
                isScreenShare = false
            )
        } catch (_: Exception) {}
    }

    private fun reapplyActiveVideoEncoding() {
        try {
            if (_isScreenSharing.value) {
                throttleCameraForScreenShare()
                val activeScreenSender = if (usingLegacySingleSenderForScreen) cameraSender else screenSender
                val screenProf = CameraCapabilityHelper.screenProfileForOptions(
                    context,
                    currentScreenResolution,
                    currentScreenFps
                )
                configureHighQualityEncoding(
                    sender = activeScreenSender,
                    profile = screenProf,
                    resolutionOption = currentScreenResolution,
                    adaptiveBitrate = currentAdaptiveBitrate,
                    fpsOption = currentScreenFps,
                    isScreenShare = true
                )
            } else if (!usingLegacySingleSenderForScreen) {
                lastCameraProfile?.let { prof ->
                    configureHighQualityEncoding(
                        sender = cameraSender,
                        profile = prof,
                        resolutionOption = currentCameraResolution,
                        adaptiveBitrate = currentAdaptiveBitrate,
                        fpsOption = currentCameraFps,
                        isScreenShare = false
                    )
                }
            }
        } catch (_: Exception) {}
    }

    /**
     * Configures smooth, stutter-free, high-clarity strictly peer-to-peer WebRTC encoding:
     * - Camera uses BALANCED adaptation across resolutions so Wi-Fi airtime spikes, 2.4 GHz
     *   contention, or thermal pressure adapt gracefully instead of freezing audio/video.
     * - Explicit (non-AUTO) Screen Share keeps MAINTAIN_RESOLUTION for crisp text readability
     *   with a safe low floor so congestion control never stalls the router queue.
     * - Real-time-safe start/min/max bitrates prevent bufferbloat while ramping cleanly to
     *   full 720p/1080p/1440p/4K on healthy direct Wi-Fi connections.
     */
    private fun configureHighQualityEncoding(
        sender: RtpSender?,
        profile: CameraCaptureProfile,
        resolutionOption: ResolutionOption,
        adaptiveBitrate: Boolean,
        fpsOption: FpsOption = currentCameraFps,
        isScreenShare: Boolean = false
    ) {
        if (sender == null) return
        try {
            val params = sender.parameters
            val shortEdge = minOf(profile.width, profile.height)
            val isExplicitResolution = resolutionOption != ResolutionOption.AUTO
            val isHighFps = profile.fps >= 50 || fpsOption.fps >= 50

            // BALANCED keeps crisp HD resolution on healthy Wi-Fi while flexing smoothly on jitter
            // (never crushes screen share to 1-2 FPS like MAINTAIN_RESOLUTION or to 360p mush like MAINTAIN_FRAMERATE).
            params.degradationPreference = RtpParameters.DegradationPreference.BALANCED

            // Crisp HD P2P bitrate floors (high enough to avoid blurry 240p/360p, safe for Wi-Fi queues)
            val safeMinBitrate = if (isScreenShare) {
                when {
                    shortEdge >= 1440 -> 1_600_000
                    shortEdge >= 1080 -> 1_100_000
                    shortEdge >= 720 -> 700_000
                    else -> 350_000
                }
            } else {
                when {
                    shortEdge >= 2160 -> 1_500_000
                    shortEdge >= 1440 -> 1_100_000
                    shortEdge >= 1080 -> 750_000
                    shortEdge >= 720 -> 500_000
                    else -> 250_000
                }
            }

            val maxAllowedCap = when {
                isScreenShare && shortEdge >= 1440 -> 12_500_000
                isScreenShare && shortEdge >= 1080 && isHighFps -> 10_500_000
                isScreenShare && shortEdge >= 1080 -> 9_000_000
                isScreenShare -> 6_000_000
                shortEdge >= 2160 -> 14_000_000
                shortEdge >= 1440 -> 10_500_000
                shortEdge >= 1080 && isHighFps -> 8_500_000
                shortEdge >= 1080 -> 7_500_000
                shortEdge >= 720 -> 4_500_000
                else -> 2_200_000
            }
            val targetMaxBitrate = profile.maxBitrateBps
                .coerceIn(if (isScreenShare) 3_000_000 else 2_000_000, maxAllowedCap)

            val targetStartBitrate = (when {
                isScreenShare && shortEdge >= 1440 -> 4_500_000
                isScreenShare && shortEdge >= 1080 -> 3_500_000
                isScreenShare -> 2_400_000
                shortEdge >= 2160 -> 4_500_000
                shortEdge >= 1440 -> 3_400_000
                shortEdge >= 1080 -> 2_600_000
                shortEdge >= 720 -> 1_800_000
                else -> 900_000
            }).coerceIn(safeMinBitrate, targetMaxBitrate)

            params.encodings.forEach { encoding ->
                encoding.scaleResolutionDownBy = 1.0
                encoding.maxBitrateBps = targetMaxBitrate
                encoding.minBitrateBps = safeMinBitrate
                encoding.maxFramerate = profile.fps.coerceIn(15, 120)
                encoding.bitratePriority = if (isScreenShare) 4.0 else 2.5
                encoding.networkPriority = if (isScreenShare) 3 else 2
            }
            sender.parameters = params

            val pcMaxBitrate = if (_isScreenSharing.value || isScreenShare) {
                maxOf(targetMaxBitrate, 12_500_000)
            } else {
                targetMaxBitrate
            }
            try {
                peerConnection?.setBitrate(safeMinBitrate, targetStartBitrate, pcMaxBitrate)
            } catch (_: Exception) {}
            Log.d(
                TAG,
                "Applied encoding: screen=$isScreenShare res=${profile.width}x${profile.height}@${profile.fps} " +
                    "pref=${params.degradationPreference} min=${safeMinBitrate / 1000}k start=${targetStartBitrate / 1000}k max=${targetMaxBitrate / 1000}k"
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not apply encoding parameters: ${e.message}")
        }
    }

    /**
     * Tunes SDP for:
     * 1. Crystal-clear Opus voice (in-band FEC, 20ms frames, 48 kbps, no choppy DTX).
     * 2. Hardware H.264-first codec ordering (preserves all RTX/RED/ULPFEC & fallback codecs)
     *    so Android phones encode sharp 1080p 30/60 FPS in silicon instead of slow software VP8.
     * 3. High-clarity P2P Wi-Fi video start/min/max bitrates & b=AS ceilings.
     */
    private fun patchHighBitrateSdp(sdp: String): String {
        val screenActive = _isScreenSharing.value
        val activeRes = if (screenActive) currentScreenResolution else currentCameraResolution
        val maxCeiling = when {
            activeRes.height >= 2160 -> 16_000
            activeRes.height >= 1440 || screenActive -> 12_500
            else -> 9_000
        }
        val rawMaxKbps = if (screenActive) {
            maxOf(currentCameraResolution.maxBitrateBps / 1000, currentScreenResolution.maxBitrateBps / 1000)
        } else {
            currentCameraResolution.maxBitrateBps / 1000
        }
        val maxKbps = rawMaxKbps.coerceIn(2_500, maxCeiling)
        val startKbps = (when {
            screenActive && activeRes.height >= 1440 -> 4_200
            screenActive && activeRes.height >= 1080 -> 3_200
            activeRes.height >= 1440 -> 3_400
            activeRes.height >= 1080 -> 2_600
            activeRes.height >= 720 -> 1_800
            else -> 1_000
        }).coerceAtMost(maxKbps)
        val minKbps = (if (screenActive) 800 else 500).coerceAtMost(startKbps)

        val lines = sdp.split("\r\n").toMutableList()

        // 1. Find Opus payload type and ensure in-band FEC + smooth speech tuning
        val opusRtpmapRegex = Regex("^a=rtpmap:(\\d+) opus/48000/2", RegexOption.IGNORE_CASE)
        val opusPt = lines.firstNotNullOfOrNull { line ->
            opusRtpmapRegex.find(line)?.groupValues?.getOrNull(1)
        }
        if (opusPt != null) {
            val fmtpPrefix = "a=fmtp:$opusPt "
            val fmtpIdx = lines.indexOfFirst { it.startsWith(fmtpPrefix) }
            val desiredParams = listOf(
                "minptime" to "10",
                "useinbandfec" to "1",
                "usedtx" to "0",
                "maxaveragebitrate" to "48000",
                "ptime" to "20",
                "cbr" to "0"
            )
            if (fmtpIdx >= 0) {
                val existing = lines[fmtpIdx].removePrefix(fmtpPrefix)
                    .split(";")
                    .mapNotNull { kv ->
                        val parts = kv.trim().split("=", limit = 2)
                        if (parts.size == 2 && parts[0].isNotBlank()) parts[0].trim() to parts[1].trim() else null
                    }
                    .toMap(LinkedHashMap())
                desiredParams.forEach { (k, v) -> existing[k] = v }
                lines[fmtpIdx] = fmtpPrefix + existing.entries.joinToString(";") { "${it.key}=${it.value}" }
            } else {
                val rtpmapIdx = lines.indexOfFirst { it.startsWith("a=rtpmap:$opusPt ") }
                if (rtpmapIdx >= 0) {
                    lines.add(
                        rtpmapIdx + 1,
                        fmtpPrefix + desiredParams.joinToString(";") { "${it.first}=${it.second}" }
                    )
                }
            }
        }

        // 2. Inject x-google-start-bitrate / min / max onto primary video codecs (VP8, VP9, H264, H265, AV1)
        val videoRtpmapRegex = Regex("^a=rtpmap:(\\d+) (VP8|VP9|H264|H265|AV1)/90000", RegexOption.IGNORE_CASE)
        val videoPts = lines.mapNotNull { line ->
            videoRtpmapRegex.find(line)?.groupValues?.getOrNull(1)
        }.distinct()
        val videoBitrateParams = listOf(
            "x-google-start-bitrate" to startKbps.toString(),
            "x-google-min-bitrate" to minKbps.toString(),
            "x-google-max-bitrate" to maxKbps.toString()
        )
        videoPts.forEach { pt ->
            val fmtpPrefix = "a=fmtp:$pt "
            val fmtpIndices = lines.indices.filter { lines[it].startsWith(fmtpPrefix) }
            if (fmtpIndices.isNotEmpty()) {
                fmtpIndices.forEach { idx ->
                    val existing = lines[idx].removePrefix(fmtpPrefix)
                        .split(";")
                        .mapNotNull { kv ->
                            val parts = kv.trim().split("=", limit = 2)
                            if (parts.size == 2 && parts[0].isNotBlank()) parts[0].trim() to parts[1].trim() else null
                        }
                        .toMap(LinkedHashMap())
                    videoBitrateParams.forEach { (k, v) -> existing[k] = v }
                    lines[idx] = fmtpPrefix + existing.entries.joinToString(";") { "${it.key}=${it.value}" }
                }
            } else {
                val rtpmapIdx = lines.indexOfFirst { it.startsWith("a=rtpmap:$pt ") }
                if (rtpmapIdx >= 0) {
                    lines.add(
                        rtpmapIdx + 1,
                        fmtpPrefix + videoBitrateParams.joinToString(";") { "${it.first}=${it.second}" }
                    )
                }
            }
        }

        // 3. Prioritize hardware H.264 -> VP9 -> VP8 -> AV1 in m=video payload order (keeps all RTX/RED/ULPFEC)
        prioritizeHardwareVideoCodecs(lines)

        // 4. Apply or raise video b=AS ceiling so Wi-Fi HD/4K never gets choked by a low SDP cap
        var i = 0
        while (i < lines.size) {
            if (lines[i].startsWith("m=video ")) {
                val sectionEnd = ((i + 1) until lines.size)
                    .firstOrNull { lines[it].startsWith("m=") } ?: lines.size
                val existingBasIdx = (i until sectionEnd).firstOrNull { lines[it].startsWith("b=AS:") }
                if (existingBasIdx != null) {
                    val curVal = lines[existingBasIdx].removePrefix("b=AS:").trim().toIntOrNull() ?: 0
                    if (curVal < maxKbps) {
                        lines[existingBasIdx] = "b=AS:$maxKbps"
                    }
                } else {
                    val cLineIndex = ((i + 1) until minOf(i + 5, sectionEnd))
                        .firstOrNull { lines[it].startsWith("c=IN") } ?: i
                    lines.add(cLineIndex + 1, "b=AS:$maxKbps")
                    i = cLineIndex + 2
                    continue
                }
            }
            i++
        }
        return lines.joinToString("\r\n")
    }

    private fun prioritizeHardwareVideoCodecs(lines: MutableList<String>) {
        val rtpmapRegex = Regex("^a=rtpmap:(\\d+) ([^/\\s]+)/90000", RegexOption.IGNORE_CASE)
        val aptRegex = Regex("apt=(\\d+)", RegexOption.IGNORE_CASE)

        val codecByPt = HashMap<String, String>()
        val rtxByApt = HashMap<String, MutableList<String>>()
        lines.forEach { line ->
            rtpmapRegex.find(line)?.let { m ->
                codecByPt[m.groupValues[1]] = m.groupValues[2].uppercase()
            }
        }
        lines.forEach { line ->
            if (line.startsWith("a=fmtp:")) {
                val pt = line.removePrefix("a=fmtp:").substringBefore(' ').trim()
                if (codecByPt[pt] == "RTX") {
                    aptRegex.find(line)?.groupValues?.getOrNull(1)?.let { apt ->
                        rtxByApt.getOrPut(apt) { mutableListOf() }.add(pt)
                    }
                }
            }
        }

        fun rank(codec: String?): Int = when (codec) {
            "H264" -> 0
            "VP9" -> 1
            "VP8" -> 2
            "AV1" -> 3
            "H265" -> 4
            "RED", "ULPFEC", "FLEXFEC-03" -> 9
            else -> 6
        }

        for (i in lines.indices) {
            val line = lines[i]
            if (!line.startsWith("m=video ")) continue
            val parts = line.split(" ").filter { it.isNotEmpty() }
            if (parts.size <= 4) continue
            val header = parts.take(3)
            val payloads = parts.drop(3)
            val rtxSet = rtxByApt.values.flatten().toSet()

            val primaryPts = payloads.filter { it !in rtxSet }
            val orderedPrimary = primaryPts
                .withIndex()
                .sortedWith(compareBy({ rank(codecByPt[it.value]) }, { it.index }))
                .map { it.value }

            val rebuilt = ArrayList<String>(payloads.size)
            val payloadSet = payloads.toSet()
            orderedPrimary.forEach { pt ->
                rebuilt.add(pt)
                rtxByApt[pt]?.forEach { rtxPt ->
                    if (rtxPt in payloadSet && rtxPt !in rebuilt) {
                        rebuilt.add(rtxPt)
                    }
                }
            }
            // Append any remaining payload types so nothing is ever dropped
            payloads.forEach { pt -> if (pt !in rebuilt) rebuilt.add(pt) }
            lines[i] = (header + rebuilt).joinToString(" ")
        }
    }

    private fun attachDataChannel(channel: DataChannel, token: Int) {
        dataChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                if (sessionSeq.get() != token) return
                _isDataChannelOpen.value = (channel.state() == DataChannel.State.OPEN)
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (sessionSeq.get() != token) return
                val data = buffer.data
                val bytes = ByteArray(data.remaining())
                data.get(bytes)
                _dataChannelMessages.trySend(String(bytes, Charsets.UTF_8))
            }
        })
        _isDataChannelOpen.value = (channel.state() == DataChannel.State.OPEN)
    }

    private fun attachScreenAudioChannel(channel: DataChannel, token: Int) {
        screenAudioChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {}
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (sessionSeq.get() != token) return
                val data = buffer.data
                val bytes = ByteArray(data.remaining())
                data.get(bytes)
                systemAudioMixer.playRemoteEncodedPacket(bytes)
            }
        })
    }

    private fun sendScreenAudioPacket(packet: ByteArray) {
        val dc = screenAudioChannel ?: return
        if (dc.state() != DataChannel.State.OPEN) return
        // Drop stale audio tightly above ~250 ms backlog so screen-share audio never lags behind video
        if (dc.bufferedAmount() > 12 * 1024L) return
        try {
            dc.send(DataChannel.Buffer(ByteBuffer.wrap(packet), true))
        } catch (_: Exception) {}
    }

    fun dataChannelBufferedAmount(): Long = dataChannel?.bufferedAmount() ?: 0L

    fun sendDataChannelText(text: String): Boolean {
        val dc = dataChannel ?: return false
        if (dc.state() != DataChannel.State.OPEN) return false
        val bytes = text.toByteArray(Charsets.UTF_8)
        return dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
    }

    suspend fun createOffer(waitForFullIce: Boolean, isVideoCall: Boolean): String? {
        val pc = peerConnection ?: return null
        iceGatheringDeferred = CompletableDeferred()
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            // Always allow receiving video so screen sharing works even in voice-only calls
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        val rawOffer = createSdpSuspend { observer -> pc.createOffer(observer, constraints) } ?: return null
        val patchedOffer = SessionDescription(rawOffer.type, patchHighBitrateSdp(rawOffer.description))
        val setOk = setLocalDescriptionSuspend(pc, patchedOffer)
        if (!setOk) return null

        // Record negotiated transceiver MIDs once local SDP is applied (without calling pc.transceivers)
        cameraTransceiverMid = try { cameraTransceiver?.mid } catch (_: Exception) { null }
        screenTransceiverMid = try { screenTransceiver?.mid } catch (_: Exception) { null }

        if (waitForFullIce) {
            withTimeoutOrNull(2600L) { iceGatheringDeferred?.await() }
        }
        val finalSdp = pc.localDescription?.description ?: patchedOffer.description
        localDtlsFingerprint = CryptoManager.extractDtlsFingerprint(finalSdp)
        return finalSdp
    }

    suspend fun acceptOfferAndCreateAnswer(
        remoteOfferSdp: String,
        waitForFullIce: Boolean,
        isVideoCall: Boolean
    ): String? {
        val pc = peerConnection ?: return null
        val remoteFp = CryptoManager.extractDtlsFingerprint(remoteOfferSdp)
        if (expectedPeerDtlsFingerprint != null && remoteFp.isNotBlank() &&
            !expectedPeerDtlsFingerprint.equals(remoteFp, ignoreCase = true)
        ) {
            Log.e(TAG, "SECURITY VIOLATION: Remote DTLS fingerprint mismatch! Dropping connection.")
            return null
        }
        remoteDtlsFingerprint = remoteFp

        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, remoteOfferSdp)
        if (!setRemoteDescriptionSuspend(pc, remoteDesc)) return null

        // Bind local camera & screen senders to the exact matching Unified-Plan video transceivers from Offer.
        // CRITICAL: Call pc.transceivers EXACTLY ONCE here and cache the references — calling pc.transceivers
        // again later would dispose these transceivers, senders, receivers, and remote tracks!
        val idleScreenSlotTrack = placeholderScreenTrack ?: createPlaceholderScreenTrack(sessionSeq.get())
        val videoTransceivers = pc.transceivers.filter {
            it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO
        }
        if (isVideoCall && cameraVideoTrack != null) {
            if (videoTransceivers.isNotEmpty()) {
                val camTx = videoTransceivers[0]
                cameraTransceiver = camTx
                cameraTransceiverMid = try { camTx.mid } catch (_: Exception) { null }
                try { camTx.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV } catch (_: Exception) {}
                try { camTx.sender.streams = listOf("ourcall_stream") } catch (_: Exception) {}
                camTx.sender.setTrack(cameraVideoTrack, false)
                cameraSender = camTx.sender
                lastCameraProfile?.let { prof ->
                    configureHighQualityEncoding(cameraSender, prof, currentCameraResolution, currentAdaptiveBitrate)
                }
                (try { camTx.receiver?.track() as? VideoTrack } catch (_: Exception) { null })?.let { remCam ->
                    bindRemoteVideoTrack(remCam, camTx, explicitIsScreenSlot = false)
                }
            } else {
                val sender = pc.addTrack(cameraVideoTrack, listOf("ourcall_stream"))
                cameraSender = sender
                lastCameraProfile?.let { prof ->
                    configureHighQualityEncoding(sender, prof, currentCameraResolution, currentAdaptiveBitrate)
                }
            }
            if (videoTransceivers.size >= 2) {
                val scrTx = videoTransceivers[1]
                screenTransceiver = scrTx
                screenTransceiverMid = try { scrTx.mid } catch (_: Exception) { null }
                try { scrTx.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV } catch (_: Exception) {}
                try { scrTx.sender.streams = listOf("ourcall_screen") } catch (_: Exception) {}
                if (idleScreenSlotTrack != null) {
                    scrTx.sender.setTrack(idleScreenSlotTrack, false)
                }
                screenSender = scrTx.sender
                (try { scrTx.receiver?.track() as? VideoTrack } catch (_: Exception) { null })?.let { remScr ->
                    bindRemoteVideoTrack(remScr, scrTx, explicitIsScreenSlot = true)
                }
            }
        } else if (videoTransceivers.isNotEmpty()) {
            val scrTx = videoTransceivers.last()
            screenTransceiver = scrTx
            screenTransceiverMid = try { scrTx.mid } catch (_: Exception) { null }
            try { scrTx.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV } catch (_: Exception) {}
            try { scrTx.sender.streams = listOf("ourcall_screen") } catch (_: Exception) {}
            if (idleScreenSlotTrack != null) {
                scrTx.sender.setTrack(idleScreenSlotTrack, false)
            }
            screenSender = scrTx.sender
            (try { scrTx.receiver?.track() as? VideoTrack } catch (_: Exception) { null })?.let { remScr ->
                bindRemoteVideoTrack(remScr, scrTx, explicitIsScreenSlot = true)
            }
        }

        iceGatheringDeferred = CompletableDeferred()
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        val rawAnswer = createSdpSuspend { observer -> pc.createAnswer(observer, constraints) } ?: return null
        val patchedAnswer = SessionDescription(rawAnswer.type, patchHighBitrateSdp(rawAnswer.description))
        if (!setLocalDescriptionSuspend(pc, patchedAnswer)) return null

        if (waitForFullIce) {
            withTimeoutOrNull(2600L) { iceGatheringDeferred?.await() }
        }
        val finalSdp = pc.localDescription?.description ?: patchedAnswer.description
        localDtlsFingerprint = CryptoManager.extractDtlsFingerprint(finalSdp)
        return finalSdp
    }

    suspend fun setRemoteAnswer(remoteAnswerSdp: String, expectedDtlsFp: String? = null): Boolean {
        val res = setRemoteAnswerDetailed(remoteAnswerSdp, expectedDtlsFp)
        return res == SetAnswerResult.APPLIED || res == SetAnswerResult.ALREADY_APPLIED
    }

    suspend fun setRemoteAnswerDetailed(
        remoteAnswerSdp: String,
        expectedDtlsFp: String? = null
    ): SetAnswerResult {
        val pc = peerConnection ?: return SetAnswerResult.FAILED
        val state = try { pc.signalingState() } catch (_: Exception) { null }
        if (state == PeerConnection.SignalingState.STABLE || hasAppliedRemoteAnswer.get()) {
            Log.d(TAG, "Ignoring duplicate remote answer (signalingState=$state)")
            return SetAnswerResult.ALREADY_APPLIED
        }
        val actualFp = CryptoManager.extractDtlsFingerprint(remoteAnswerSdp)
        if (!expectedDtlsFp.isNullOrBlank() && actualFp.isNotBlank() &&
            !expectedDtlsFp.equals(actualFp, ignoreCase = true)
        ) {
            Log.e(TAG, "SECURITY VIOLATION: Answer DTLS fingerprint mismatch!")
            return SetAnswerResult.DTLS_MISMATCH
        }
        val result = setRemoteDescriptionWithError(
            pc,
            SessionDescription(SessionDescription.Type.ANSWER, remoteAnswerSdp)
        )
        return if (result.first) {
            hasAppliedRemoteAnswer.set(true)
            remoteDtlsFingerprint = actualFp
            SetAnswerResult.APPLIED
        } else {
            val err = result.second.orEmpty()
            AppDiagnosticsLogger.logError(
                "WebRTC",
                "setRemoteDescription(ANSWER) failed",
                details = "state=$state error=$err"
            )
            val recheckState = try { pc.signalingState() } catch (_: Exception) { null }
            if (recheckState == PeerConnection.SignalingState.STABLE ||
                err.contains("stable", ignoreCase = true)
            ) {
                hasAppliedRemoteAnswer.set(true)
                SetAnswerResult.ALREADY_APPLIED
            } else {
                SetAnswerResult.FAILED
            }
        }
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidateSdp: String) {
        try {
            peerConnection?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidateSdp))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to add ICE candidate: ${e.message}")
        }
    }

    fun setAudioMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
        try { audioDeviceModule?.setMicrophoneMute(muted) } catch (_: Exception) {}
    }

    fun setRemoteCallAudioVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1.25f)
        remoteCallAudioVolume = clamped
        try {
            remoteAudioTrack?.setVolume(clamped.toDouble())
        } catch (_: Exception) {}
    }

    fun setScreenShareAudioVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1.5f)
        systemAudioMixer.setPlaybackVolume(clamped)
        systemAudioMixer.setCaptureVolume(clamped)
    }

    fun setVideoEnabled(enabled: Boolean) {
        isUserCameraEnabled = enabled
        cameraVideoTrack?.setEnabled(enabled)
        if (enabled) {
            ensureCameraActiveOnForeground()
        }
    }

    fun switchCamera() {
        cameraCapturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFront: Boolean) {
                currentIsFrontCamera = isFront
                _isFrontCamera.value = isFront
                if (isFront) {
                    _isBackTorchEnabled.value = false
                }
                // Re-apply the call's locked resolution & FPS on the newly active camera lens!
                try {
                    val enumerator = Camera2Enumerator(context.applicationContext)
                    val candidates = enumerator.deviceNames.filter {
                        if (isFront) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
                    }
                    val matchedId = CameraCapabilityHelper.selectPrimaryCameraId(context, candidates, isFront)
                    if (matchedId != null) {
                        activeCameraId = matchedId
                    }
                    val lockedProfile = CameraCapabilityHelper.selectProfileForOptions(
                        context,
                        activeCameraId,
                        currentCameraResolution,
                        currentCameraFps
                    )
                    val camMaxFps = CameraCapabilityHelper.getMaxSupportedCameraFps(
                        context, activeCameraId, lockedProfile.width, lockedProfile.height
                    )
                    lastCameraProfile = lockedProfile
                    val longEdge = maxOf(lockedProfile.width, lockedProfile.height)
                    val shortEdge = minOf(lockedProfile.width, lockedProfile.height)
                    cameraVideoSource?.adaptOutputFormat(
                        longEdge,
                        shortEdge,
                        shortEdge,
                        longEdge,
                        (lockedProfile.fps + 2).coerceAtMost(120)
                    )
                    cameraCapturer?.changeCaptureFormat(lockedProfile.width, lockedProfile.height, lockedProfile.fps)
                    configureHighQualityEncoding(
                        cameraSender,
                        lockedProfile,
                        currentCameraResolution,
                        currentAdaptiveBitrate,
                        currentCameraFps
                    )
                    _videoTelemetry.value = _videoTelemetry.value.copy(
                        localMaxCameraFps = camMaxFps,
                        captureLabel = if (!_isScreenSharing.value) lockedProfile.label else _videoTelemetry.value.captureLabel
                    )
                    scheduleLockActiveCameraFpsRange(lockedProfile.fps, lockedProfile.width, lockedProfile.height, sessionSeq.get())
                } catch (_: Exception) {}
            }
            override fun onCameraSwitchError(errorDescription: String?) {
                Log.w(TAG, "Camera switch error: $errorDescription")
            }
        })
    }

    /**
     * Toggles the rear camera hardware LED torch live during an active WebRTC video call.
     * Automatically ignored when the front camera is active.
     */
    fun setBackCameraTorch(enabled: Boolean): Boolean {
        if (currentIsFrontCamera) {
            _isBackTorchEnabled.value = false
            return false
        }
        val camId = activeCameraId ?: run {
            try {
                val enumerator = Camera2Enumerator(context.applicationContext)
                enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }
            } catch (_: Exception) {
                null
            }
        }
        if (camId != null) {
            try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val chars = cm?.getCameraCharacteristics(camId)
                if (chars?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) != true) {
                    _isBackTorchEnabled.value = false
                    return false
                }
            } catch (_: Exception) {}
        }

        val appliedViaSession = applyTorchToActiveCamera2Session(enabled)
        if (appliedViaSession) {
            _isBackTorchEnabled.value = enabled
            return true
        }

        // Fallback if Camera2Session wasn't open yet
        if (camId != null) {
            try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                cm?.setTorchMode(camId, enabled)
                _isBackTorchEnabled.value = enabled
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Fallback setTorchMode($enabled) failed: ${e.message}")
            }
        }
        if (!enabled) _isBackTorchEnabled.value = false
        return false
    }

    private fun findDeclaredField(targetClass: Class<*>, name: String): java.lang.reflect.Field? {
        var cls: Class<*>? = targetClass
        while (cls != null) {
            try {
                return cls.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                cls = cls.superclass
            }
        }
        return null
    }

    private fun applyTorchToActiveCamera2Session(enabled: Boolean): Boolean {
        val capturer = cameraCapturer ?: return false
        return try {
            val sessionField = findDeclaredField(capturer.javaClass, "currentSession") ?: return false
            val session = sessionField.get(capturer) ?: return false
            val sessionClass = session.javaClass

            val cameraDevice = findDeclaredField(sessionClass, "cameraDevice")?.get(session) as? CameraDevice
                ?: return false
            val captureSession = findDeclaredField(sessionClass, "captureSession")?.get(session) as? CameraCaptureSession
                ?: return false
            val surface = findDeclaredField(sessionClass, "surface")?.get(session) as? Surface
                ?: return false
            val handler = findDeclaredField(sessionClass, "cameraThreadHandler")?.get(session) as? Handler

            // Preserve active FPS range if available on Camera2Session
            val fpsRange: Range<Int>? = try {
                val captureFormat = findDeclaredField(sessionClass, "captureFormat")?.get(session)
                val fpsUnitFactor = (findDeclaredField(sessionClass, "fpsUnitFactor")?.get(session) as? Int)
                    ?.coerceAtLeast(1) ?: 1000
                val framerateObj = captureFormat?.javaClass?.getField("framerate")?.get(captureFormat)
                val minFps = framerateObj?.javaClass?.getField("min")?.getInt(framerateObj) ?: 0
                val maxFps = framerateObj?.javaClass?.getField("max")?.getInt(framerateObj) ?: 0
                if (minFps > 0 && maxFps >= minFps) {
                    Range(minFps / fpsUnitFactor, maxFps / fpsUnitFactor)
                } else null
            } catch (_: Exception) {
                null
            }

            val applyBlock = Runnable {
                try {
                    val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                        addTarget(surface)
                        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        if (fpsRange != null) {
                            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                        }
                        set(
                            CaptureRequest.FLASH_MODE,
                            if (enabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                        )
                    }
                    captureSession.setRepeatingRequest(builder.build(), null, handler)
                } catch (e: Exception) {
                    Log.w(TAG, "Camera2Session repeating torch update failed: ${e.message}")
                }
            }
            if (handler != null) {
                handler.post(applyBlock)
            } else {
                applyBlock.run()
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to access Camera2Session for torch: ${e.message}")
            false
        }
    }

    /**
     * Schedules a non-blocking Camera2 repeating request update so the hardware sensor locks
     * onto the tightest supported AE target FPS range (e.g., [60, 60] or [30, 30]) instead of
     * letting Auto-Exposure drift down to 10–15 FPS.
     */
    private fun scheduleLockActiveCameraFpsRange(targetFps: Int, width: Int, height: Int, token: Int) {
        scope.launch {
            // Wait briefly for WebRTC Camera2Session to finish opening / restarting after changeCaptureFormat
            for (delayMs in listOf(450L, 900L)) {
                delay(delayMs)
                if (sessionSeq.get() != token || peerConnection == null) return@launch
                if (applyFpsRangeToActiveCamera2Session(targetFps, width, height)) {
                    return@launch
                }
            }
        }
    }

    private fun applyFpsRangeToActiveCamera2Session(targetFps: Int, width: Int, height: Int): Boolean {
        val capturer = cameraCapturer ?: return false
        val bestRange = CameraCapabilityHelper.selectBestAeFpsRange(context, activeCameraId, targetFps, width, height)
            ?: return false
        return try {
            val sessionField = findDeclaredField(capturer.javaClass, "currentSession") ?: return false
            val session = sessionField.get(capturer) ?: return false
            val sessionClass = session.javaClass

            val cameraDevice = findDeclaredField(sessionClass, "cameraDevice")?.get(session) as? CameraDevice
                ?: return false
            val captureSession = findDeclaredField(sessionClass, "captureSession")?.get(session) as? CameraCaptureSession
                ?: return false
            val surface = findDeclaredField(sessionClass, "surface")?.get(session) as? Surface
                ?: return false
            val handler = findDeclaredField(sessionClass, "cameraThreadHandler")?.get(session) as? Handler
            val keepTorch = _isBackTorchEnabled.value && !currentIsFrontCamera

            val applyBlock = Runnable {
                try {
                    val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                        addTarget(surface)
                        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestRange)
                        if (keepTorch) {
                            set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                        }
                    }
                    captureSession.setRepeatingRequest(builder.build(), null, handler)
                    Log.d(TAG, "Locked Camera2 AE target FPS range to $bestRange (target=${targetFps}fps)")
                } catch (e: Exception) {
                    Log.w(TAG, "Camera2Session FPS range lock failed: ${e.message}")
                }
            }
            if (handler != null) {
                handler.post(applyBlock)
            } else {
                applyBlock.run()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    // --- Per-Instance Safe Sink Registration (fixes PiP black-screen onDispose race!) ---

    fun addLocalCameraSink(sink: VideoSink) {
        if (localCameraSinks.add(sink)) {
            try { cameraVideoTrack?.addSink(sink) } catch (_: Exception) {}
        }
    }

    fun removeLocalCameraSink(sink: VideoSink) {
        if (localCameraSinks.remove(sink)) {
            try { cameraVideoTrack?.removeSink(sink) } catch (_: Exception) {}
        }
    }

    fun addRemoteCameraSink(sink: VideoSink) {
        if (remoteCameraSinks.add(sink)) {
            try { remoteCameraVideoTrack?.addSink(sink) } catch (_: Exception) {}
        }
    }

    fun removeRemoteCameraSink(sink: VideoSink) {
        if (remoteCameraSinks.remove(sink)) {
            try { remoteCameraVideoTrack?.removeSink(sink) } catch (_: Exception) {}
        }
    }

    fun addRemoteScreenSink(sink: VideoSink) {
        if (remoteScreenSinks.add(sink)) {
            try { remoteScreenVideoTrack?.addSink(sink) } catch (_: Exception) {}
        }
    }

    fun removeRemoteScreenSink(sink: VideoSink) {
        if (remoteScreenSinks.remove(sink)) {
            try { remoteScreenVideoTrack?.removeSink(sink) } catch (_: Exception) {}
        }
    }

    /**
     * Captures a single clean, full-resolution frame directly from the remote peer's camera
     * WebRTC [VideoTrack] — completely free of any app UI overlays or the local PiP preview.
     */
    suspend fun captureRemoteCameraFrame(timeoutMs: Long = 2_500L): Bitmap? {
        val track = remoteCameraVideoTrack ?: return null
        return captureTrackFrame(track, timeoutMs)
    }

    /**
     * Captures an uncompressed full-resolution frame directly from THIS device's own local
     * camera [VideoTrack] (before network/WebRTC bitrate compression) in memory.
     */
    suspend fun captureLocalCameraFrame(timeoutMs: Long = 2_500L): Bitmap? {
        val track = cameraVideoTrack ?: return null
        if (!track.enabled()) return null
        return captureTrackFrame(track, timeoutMs)
    }

    /**
     * Captures a TRUE native full-sensor multi-megapixel JPEG photo (typically 3–8 MB, full camera
     * lens FOV) directly from THIS phone's active Camera2 hardware sensor purely in RAM (never
     * saved to this device's storage).
     *
     * Briefly pauses WebRTC's [CameraVideoCapturer] while Camera2 takes the full-resolution still
     * (keeping the audio call, PeerConnection, and DataChannel 100% live), then immediately resumes
     * live video streaming. Falls back to [captureLocalCameraFrame] if hardware capture is unavailable.
     */
    suspend fun captureFullResHardwareCameraJpeg(useFlash: Boolean = false): ByteArray? = hdStillCaptureMutex.withLock {
        val track = cameraVideoTrack ?: return@withLock null
        if (!track.enabled()) return@withLock null

        val isFrontNow = currentIsFrontCamera
        val restoreBackTorch = _isBackTorchEnabled.value && !isFrontNow
        val effectiveRearFlash = (useFlash || restoreBackTorch) && !isFrontNow

        // Always pick a camera matching the active facing — and when rear flash is requested,
        // guarantee a rear lens that actually has FLASH_INFO_AVAILABLE = true (critical on multi-lens phones!)
        val resolvedCameraId = run {
            try {
                val cm = context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val targetFacing = if (isFrontNow) {
                    CameraCharacteristics.LENS_FACING_FRONT
                } else {
                    CameraCharacteristics.LENS_FACING_BACK
                }
                val currentId = activeCameraId
                val currentMatches = if (cm != null && currentId != null) {
                    try {
                        val c = cm.getCameraCharacteristics(currentId)
                        val facingOk = c.get(CameraCharacteristics.LENS_FACING) == targetFacing
                        val flashOk = !effectiveRearFlash || c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                        facingOk && flashOk
                    } catch (_: Exception) {
                        false
                    }
                } else false

                if (currentMatches && currentId != null) {
                    currentId
                } else if (cm != null) {
                    cm.cameraIdList.firstOrNull { id ->
                        val c = cm.getCameraCharacteristics(id)
                        c.get(CameraCharacteristics.LENS_FACING) == targetFacing &&
                            (!effectiveRearFlash || c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true)
                    } ?: cm.cameraIdList.firstOrNull { id ->
                        cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == targetFacing
                    } ?: activeCameraId
                } else {
                    activeCameraId
                }
            } catch (_: Exception) {
                activeCameraId
            }
        }

        val capturer = cameraCapturer
        val profile = lastCameraProfile
        val tokenBefore = sessionSeq.get()

        if (resolvedCameraId != null && capturer != null) {
            var hardwareBytes: ByteArray? = null
            try {
                withContext(Dispatchers.IO) {
                    try {
                        capturer.stopCapture()
                    } catch (e: Exception) {
                        Log.w(TAG, "stopCapture warning before HD still: ${e.message}")
                    }
                }
                // Let Camera2 HAL release the active camera device cleanly
                delay(200L)
                if (sessionSeq.get() == tokenBefore && peerConnection != null) {
                    hardwareBytes = withContext(Dispatchers.IO) {
                        FullResCameraStillCapturer.captureJpegBytes(
                            context = context.applicationContext,
                            cameraId = resolvedCameraId,
                            useFlash = effectiveRearFlash,
                            timeoutMs = if (effectiveRearFlash) 8_000L else 6_500L
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Hardware full-res still failed, will fallback: ${e.message}")
            } finally {
                // Always restore live WebRTC camera capture immediately if call is still active
                if (sessionSeq.get() == tokenBefore && peerConnection != null && cameraCapturer === capturer) {
                    delay(80L)
                    withContext(Dispatchers.IO) {
                        val w = profile?.width ?: 1280
                        val h = profile?.height ?: 720
                        val fps = profile?.fps ?: 30
                        try {
                            capturer.startCapture(w, h, fps)
                        } catch (e: Exception) {
                            Log.w(TAG, "Camera resume ${w}x${h}@$fps failed, trying 720p@30: ${e.message}")
                            try {
                                capturer.startCapture(1280, 720, 30)
                            } catch (fallbackErr: Exception) {
                                Log.e(TAG, "Camera resume fallback failed: ${fallbackErr.message}")
                            }
                        }
                    }
                    if (restoreBackTorch && !currentIsFrontCamera) {
                        delay(260L)
                        setBackCameraTorch(true)
                    }
                }
            }

            if (hardwareBytes != null && hardwareBytes.isNotEmpty()) {
                Log.d(TAG, "Captured full-sensor hardware JPEG: ${hardwareBytes.size} bytes (flash=$effectiveRearFlash)")
                return@withLock hardwareBytes
            }
        }

        // Graceful fallback if Camera2 still capture was unavailable on this device —
        // still fire the real back LED torch during capture if flash was enabled!
        val needFallbackTorch = effectiveRearFlash && !restoreBackTorch
        if (needFallbackTorch) {
            delay(220L)
            setBackCameraTorch(true)
            delay(550L)
        }
        val fallbackBitmap = try {
            captureLocalCameraFrame()
        } finally {
            if (needFallbackTorch) {
                setBackCameraTorch(false)
            }
        } ?: return@withLock null
        return@withLock try {
            val out = ByteArrayOutputStream()
            fallbackBitmap.compress(Bitmap.CompressFormat.JPEG, 98, out)
            out.toByteArray().takeIf { it.isNotEmpty() }
        } finally {
            fallbackBitmap.recycle()
        }
    }

    private suspend fun captureTrackFrame(track: VideoTrack, timeoutMs: Long): Bitmap? {
        val captured = CompletableDeferred<Bitmap?>()
        val handled = AtomicBoolean(false)

        val oneShotSink = object : VideoSink {
            override fun onFrame(frame: VideoFrame) {
                if (!handled.compareAndSet(false, true)) return
                val rotation = frame.rotation
                var i420: VideoFrame.I420Buffer? = null
                try {
                    i420 = frame.buffer.toI420()
                    if (i420 == null) {
                        captured.complete(null)
                        return
                    }
                    val bitmap = i420BufferToBitmap(i420, rotation)
                    captured.complete(bitmap)
                } catch (t: Throwable) {
                    Log.w(TAG, "Camera frame capture failed: ${t.message}")
                    captured.complete(null)
                } finally {
                    try { i420?.release() } catch (_: Exception) {}
                }
            }
        }

        return try {
            track.addSink(oneShotSink)
            withTimeoutOrNull(timeoutMs) { captured.await() }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to attach camera capture sink: ${t.message}")
            null
        } finally {
            try { track.removeSink(oneShotSink) } catch (_: Exception) {}
        }
    }

    private fun i420BufferToBitmap(i420: VideoFrame.I420Buffer, rotationDegrees: Int): Bitmap? {
        val evenW = i420.width and -2
        val evenH = i420.height and -2
        if (evenW <= 0 || evenH <= 0) return null

        val yPlane = i420.dataY
        val uPlane = i420.dataU
        val vPlane = i420.dataV
        val yStride = i420.strideY
        val uStride = i420.strideU
        val vStride = i420.strideV

        val ySize = evenW * evenH
        val nv21 = ByteArray(ySize + (ySize / 2))

        // Copy Y plane row by row using absolute reads so WebRTC buffer positions remain untouched
        var dstPos = 0
        for (row in 0 until evenH) {
            val rowStart = row * yStride
            for (col in 0 until evenW) {
                nv21[dstPos++] = yPlane.get(rowStart + col)
            }
        }

        // Copy interleaved V (Cr) then U (Cb) chroma planes for Android NV21 format
        val chromaH = evenH / 2
        val chromaW = evenW / 2
        for (row in 0 until chromaH) {
            val uRowStart = row * uStride
            val vRowStart = row * vStride
            for (col in 0 until chromaW) {
                nv21[dstPos++] = vPlane.get(vRowStart + col)
                nv21[dstPos++] = uPlane.get(uRowStart + col)
            }
        }

        val jpegOut = ByteArrayOutputStream()
        val yuvImage = YuvImage(nv21, ImageFormat.NV21, evenW, evenH, null)
        if (!yuvImage.compressToJpeg(Rect(0, 0, evenW, evenH), 95, jpegOut)) {
            return null
        }
        val jpegBytes = jpegOut.toByteArray()
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return null

        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        if (normalizedRot == 0) return decoded

        val matrix = Matrix().apply { postRotate(normalizedRot.toFloat()) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) {
            decoded.recycle()
        }
        return rotated
    }

    private fun startStatsPolling(token: Int) {
        if (statsPollingActive) return
        statsPollingActive = true
        scope.launch {
            var prevOutFrames = -1L
            var prevOutTsMs = 0L
            var prevInFrames = -1L
            var prevInTsMs = 0L
            var lastValidOutFps = 0
            var lastValidInFps = 0
            var lowFpsStreak = 0
            var lastFpsRecoveryMs = 0L

            while (statsPollingActive && sessionSeq.get() == token && peerConnection != null) {
                try {
                    peerConnection?.getStats { report ->
                        if (sessionSeq.get() != token) return@getStats
                        val nowMs = System.currentTimeMillis()
                        var rttMs = _videoTelemetry.value.pingRttMs
                        var outW = 0
                        var outH = 0
                        var outFps = 0
                        var outFramesEncoded = -1L
                        var inW = 0
                        var inH = 0
                        var inFps = 0
                        var inFramesDecoded = -1L

                        report.statsMap.values.forEach { stat ->
                            if (stat.type == "candidate-pair" && stat.members["state"] == "succeeded") {
                                val rttSec = (stat.members["currentRoundTripTime"] as? Number)?.toDouble()
                                if (rttSec != null && rttSec >= 0.0) {
                                    rttMs = (rttSec * 1000.0).toInt().coerceAtLeast(1)
                                }
                            }
                            if (stat.type == "outbound-rtp" && stat.members["kind"] == "video") {
                                val w = (stat.members["frameWidth"] as? Number)?.toInt() ?: 0
                                val h = (stat.members["frameHeight"] as? Number)?.toInt() ?: 0
                                val fps = (stat.members["framesPerSecond"] as? Number)?.toInt() ?: 0
                                val frames = (stat.members["framesEncoded"] as? Number)?.toLong() ?: -1L
                                val active = (stat.members["active"] as? Boolean) != false
                                if (active && w > 0 && h > 0) {
                                    val area = w.toLong() * h.toLong()
                                    val curArea = outW.toLong() * outH.toLong()
                                    val isBetter = if (_isScreenSharing.value) {
                                        (outW == 0) || (area > curArea) || (area == curArea && fps > outFps)
                                    } else {
                                        (outW == 0) || (fps > outFps) || (fps == outFps && area > curArea)
                                    }
                                    if (isBetter) {
                                        outW = w
                                        outH = h
                                        outFps = fps
                                        outFramesEncoded = frames
                                    }
                                }
                            }
                            if (stat.type == "inbound-rtp" && stat.members["kind"] == "video") {
                                val w = (stat.members["frameWidth"] as? Number)?.toInt() ?: 0
                                val h = (stat.members["frameHeight"] as? Number)?.toInt() ?: 0
                                val fps = (stat.members["framesPerSecond"] as? Number)?.toInt() ?: 0
                                val frames = (stat.members["framesDecoded"] as? Number)?.toLong() ?: -1L
                                if (w > 0 && h > 0) {
                                    val isBetter = (inW == 0) ||
                                        (fps > inFps) ||
                                        (fps == inFps && w.toLong() * h.toLong() > inW.toLong() * inH.toLong())
                                    if (isBetter) {
                                        inW = w
                                        inH = h
                                        inFps = fps
                                        inFramesDecoded = frames
                                    }
                                }
                            }
                        }

                        // Compute outbound FPS from framesEncoded delta if WebRTC stat reported 0 transiently
                        if (outFramesEncoded >= 0L) {
                            if (outFps <= 0 && prevOutFrames >= 0L && prevOutTsMs > 0L) {
                                val dtSec = (nowMs - prevOutTsMs) / 1000.0
                                val dFrames = outFramesEncoded - prevOutFrames
                                if (dtSec >= 0.5 && dFrames > 0L) {
                                    outFps = (dFrames / dtSec + 0.5).toInt().coerceIn(1, 120)
                                }
                            }
                            prevOutFrames = outFramesEncoded
                            prevOutTsMs = nowMs
                        }
                        if (outFps > 0) lastValidOutFps = outFps else if (lastValidOutFps > 0) outFps = lastValidOutFps

                        // Auto-recover immediately if outbound camera encoder ever stalls below 12 FPS
                        val camActive = (cameraVideoTrack?.enabled() == true) && !_isScreenSharing.value
                        val activeProf = lastCameraProfile
                        val lowFpsThreshold = if ((activeProf?.fps ?: 30) >= 24) 12 else 6
                        if (camActive && activeProf != null && outFps in 1..lowFpsThreshold) {
                            lowFpsStreak++
                            if (lowFpsStreak >= 3 && (nowMs - lastFpsRecoveryMs) > 12_000L) {
                                lowFpsStreak = 0
                                lastFpsRecoveryMs = nowMs
                                Log.w(TAG, "Detected low camera FPS ($outFps fps) — triggering automatic FPS recovery")
                                configureHighQualityEncoding(
                                    cameraSender,
                                    activeProf,
                                    currentCameraResolution,
                                    currentAdaptiveBitrate,
                                    currentCameraFps
                                )
                                try {
                                    val longEdge = maxOf(activeProf.width, activeProf.height)
                                    val shortEdge = minOf(activeProf.width, activeProf.height)
                                    cameraVideoSource?.adaptOutputFormat(
                                        longEdge,
                                        shortEdge,
                                        shortEdge,
                                        longEdge,
                                        (activeProf.fps + 2).coerceAtMost(120)
                                    )
                                } catch (_: Exception) {}
                                applyFpsRangeToActiveCamera2Session(activeProf.fps, activeProf.width, activeProf.height)
                            }
                        } else if (outFps > lowFpsThreshold + 4) {
                            lowFpsStreak = 0
                        }

                        // Compute inbound (peer video) FPS from framesDecoded delta if WebRTC stat reported 0 transiently
                        if (inFramesDecoded >= 0L) {
                            if (inFps <= 0 && prevInFrames >= 0L && prevInTsMs > 0L) {
                                val dtSec = (nowMs - prevInTsMs) / 1000.0
                                val dFrames = inFramesDecoded - prevInFrames
                                if (dtSec >= 0.5 && dFrames > 0L) {
                                    inFps = (dFrames / dtSec + 0.5).toInt().coerceIn(1, 120)
                                }
                            }
                            prevInFrames = inFramesDecoded
                            prevInTsMs = nowMs
                        }
                        if (inFps > 0) lastValidInFps = inFps else if (lastValidInFps > 0) inFps = lastValidInFps

                        val cur = _videoTelemetry.value
                        val nextOutLabel = if (outW > 0 && outH > 0) {
                            val prefix = if (_isScreenSharing.value) "Screen " else ""
                            val fpsLabel = if (outFps > 0) "${outFps}fps" else "${lastCameraProfile?.fps ?: 30}fps"
                            "$prefix${minOf(outW, outH)}p • $fpsLabel"
                        } else cur.captureLabel

                        val nextInLabel = if (inW > 0 && inH > 0) {
                            val fpsLabel = if (inFps > 0) "${inFps}fps" else ""
                            if (fpsLabel.isNotBlank()) "${minOf(inW, inH)}p • $fpsLabel" else "${minOf(inW, inH)}p"
                        } else cur.remoteCaptureLabel

                        _videoTelemetry.value = cur.copy(
                            captureLabel = nextOutLabel,
                            actualResolution = if (outW > 0 && outH > 0) "${outW}x${outH}" else cur.actualResolution,
                            actualFps = if (outFps > 0) outFps else cur.actualFps,
                            remoteCaptureLabel = nextInLabel,
                            remoteActualResolution = if (inW > 0 && inH > 0) "${inW}x${inH}" else cur.remoteActualResolution,
                            remoteActualFps = if (inFps > 0) inFps else cur.remoteActualFps,
                            pingRttMs = rttMs,
                            isScreenSharing = _isScreenSharing.value,
                            connectionQuality = "E2EE DTLS-SRTP"
                        )
                    }
                } catch (_: Exception) {
                }
                if (remoteAudioTrack?.enabled() == false) {
                    restoreRemoteAudioPlayback()
                }
                delay(2000L)
            }
        }
    }

    /**
     * Crash-safe PeerConnection-first teardown order.
     */
    fun releaseSession() {
        sessionSeq.incrementAndGet()
        statsPollingActive = false
        _hasRemoteVideo.value = false
        _hasRemoteScreenVideo.value = false
        _isDataChannelOpen.value = false
        _isScreenSharing.value = false
        _connectionState.value = PeerConnection.PeerConnectionState.CLOSED
        hasAppliedRemoteAnswer.set(false)
        expectedPeerDtlsFingerprint = null
        localDtlsFingerprint = ""
        remoteDtlsFingerprint = ""
        usingLegacySingleSenderForScreen = false

        // Drain any stale queued control messages from previous session
        while (_dataChannelMessages.tryReceive().isSuccess) {
            // discard
        }

        _isBackTorchEnabled.value = false
        delayedScreenAudioStopJob?.cancel()
        delayedScreenAudioStopJob = null
        systemAudioMixer.stop()

        localCameraSinks.forEach { sink ->
            try { cameraVideoTrack?.removeSink(sink) } catch (_: Exception) {}
        }
        remoteCameraSinks.forEach { sink ->
            try { remoteCameraVideoTrack?.removeSink(sink) } catch (_: Exception) {}
        }
        try { remoteScreenVideoTrack?.removeSink(remoteScreenFrameWatcher) } catch (_: Exception) {}
        remoteScreenSinks.forEach { sink ->
            try { remoteScreenVideoTrack?.removeSink(sink) } catch (_: Exception) {}
        }
        remoteCameraVideoTrack = null
        remoteScreenVideoTrack = null
        remoteAudioTrack = null

        try { screenAudioChannel?.close() } catch (_: Exception) {}
        try { screenAudioChannel?.dispose() } catch (_: Exception) {}
        screenAudioChannel = null

        try { dataChannel?.close() } catch (_: Exception) {}
        try { dataChannel?.dispose() } catch (_: Exception) {}
        dataChannel = null
        cameraTransceiver = null
        screenTransceiver = null
        cameraTransceiverMid = null
        screenTransceiverMid = null
        cameraSender = null
        screenSender = null

        try { peerConnection?.close() } catch (_: Exception) {}
        try { peerConnection?.dispose() } catch (_: Exception) {}
        peerConnection = null

        try { screenCapturer?.stopCapture() } catch (_: Exception) {}
        try { screenCapturer?.dispose() } catch (_: Exception) {}
        screenCapturer = null

        try { cameraCapturer?.stopCapture() } catch (_: Exception) {}
        try { cameraCapturer?.dispose() } catch (_: Exception) {}
        cameraCapturer = null

        try { screenVideoTrack?.dispose() } catch (_: Exception) {}
        screenVideoTrack = null
        try { screenVideoSource?.dispose() } catch (_: Exception) {}
        screenVideoSource = null
        try { placeholderScreenTrack?.dispose() } catch (_: Exception) {}
        placeholderScreenTrack = null
        try { placeholderScreenSource?.dispose() } catch (_: Exception) {}
        placeholderScreenSource = null
        try { screenTextureHelper?.dispose() } catch (_: Exception) {}
        screenTextureHelper = null

        cameraRestartJob?.cancel()
        cameraRestartJob = null
        unregisterCameraAvailabilityCallback()
        isCameraInterrupted = false
        isUserCameraEnabled = true
        lastCameraFrameAtMs = 0L
        cameraEnumeratorForRecovery = null

        try { cameraVideoTrack?.removeSink(localCameraFrameHeartbeatSink) } catch (_: Exception) {}
        try { cameraVideoTrack?.dispose() } catch (_: Exception) {}
        cameraVideoTrack = null
        try { cameraVideoSource?.dispose() } catch (_: Exception) {}
        cameraVideoSource = null
        try { cameraTextureHelper?.dispose() } catch (_: Exception) {}
        cameraTextureHelper = null
        try { cameraFilterProcessor?.close() } catch (_: Exception) {}
        cameraFilterProcessor = null
        _activeFaceFilter.value = FaceFilterId.NONE
        _activeVoiceFilter.value = VoiceFilterId.NONE
        voiceFilterProcessor.activeFilter = VoiceFilterId.NONE
        lastCameraProfile = null

        try { localAudioTrack?.dispose() } catch (_: Exception) {}
        localAudioTrack = null
        try { audioSource?.dispose() } catch (_: Exception) {}
        audioSource = null
    }

    fun disposeCompletely() {
        releaseSession()
        localCameraSinks.clear()
        remoteCameraSinks.clear()
        remoteScreenSinks.clear()
        try { factory?.dispose() } catch (_: Exception) {}
        factory = null
        try { externalAudioProcessingFactory?.destroy() } catch (_: Throwable) {}
        externalAudioProcessingFactory = null
        try { audioDeviceModule?.release() } catch (_: Exception) {}
        audioDeviceModule = null
        try { eglBase.release() } catch (_: Exception) {}
    }

    private suspend fun createSdpSuspend(block: (SdpObserver) -> Unit): SessionDescription? {
        val deferred = CompletableDeferred<SessionDescription?>()
        block(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) { deferred.complete(desc) }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {
                Log.e(TAG, "SDP create failed: $error")
                deferred.complete(null)
            }
            override fun onSetFailure(error: String?) {}
        })
        return deferred.await()
    }

    private suspend fun setLocalDescriptionSuspend(pc: PeerConnection, desc: SessionDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pc.setLocalDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onSetSuccess() { deferred.complete(true) }
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(error: String?) {
                Log.e(TAG, "setLocalDescription failed: $error")
                deferred.complete(false)
            }
        }, desc)
        return deferred.await()
    }

    private suspend fun setRemoteDescriptionSuspend(pc: PeerConnection, desc: SessionDescription): Boolean {
        return setRemoteDescriptionWithError(pc, desc).first
    }

    private suspend fun setRemoteDescriptionWithError(
        pc: PeerConnection,
        desc: SessionDescription
    ): Pair<Boolean, String?> {
        val deferred = CompletableDeferred<Pair<Boolean, String?>>()
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onSetSuccess() { deferred.complete(true to null) }
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(error: String?) {
                Log.e(TAG, "setRemoteDescription failed: $error")
                deferred.complete(false to error)
            }
        }, desc)
        return deferred.await()
    }
}
