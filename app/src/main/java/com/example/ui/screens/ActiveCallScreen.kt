package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.call.ActiveCallUiState
import com.example.call.AudioEndpoint
import com.example.call.AudioEndpointType
import com.example.call.CallPhase
import com.example.call.InCallMediaKind
import com.example.data.local.CallType
import com.example.data.local.FpsOption
import com.example.data.local.ResolutionOption
import com.example.ui.components.HairlineDivider
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.WebRtcTextureView
import com.example.ui.components.springPressScale
import com.example.ui.theme.CallAcceptGreen
import com.example.ui.theme.CallBackdropBottom
import com.example.ui.theme.CallBackdropMid
import com.example.ui.theme.CallBackdropTop
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.CallHudGlass
import com.example.ui.theme.CallHudGlassBorder
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.VideoSink
import kotlin.math.roundToInt

/**
 * High-FPS Active & Incoming Call screen with:
 * - Strict System PiP mode: ONLY remote peer face/video with zero chrome/buttons
 * - Strict Screen-Share PiP face replacement: floating corner shows remote peer when screen-sharing
 * - Clean top-right controls: ONLY Switch Camera + 3-Dot Collapsible Menu Sheet
 * - Edge-to-edge TopTransferProgressBar + In-Call 4-Option Share + Popup Viewer + File Offer modal
 * - Explicit CallPhase.ENDED remote reject / busy banner
 * - key(callState.callId) on renderers for crash-safe back-to-back calls
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveCallScreen(
    callState: ActiveCallUiState,
    eglBase: EglBase,
    isInPipMode: Boolean,
    isAdmin: Boolean = false,
    onAddLocalCameraSink: (VideoSink) -> Unit,
    onRemoveLocalCameraSink: (VideoSink) -> Unit,
    onAddRemoteCameraSink: (VideoSink) -> Unit,
    onRemoveRemoteCameraSink: (VideoSink) -> Unit,
    onAddRemoteScreenSink: (VideoSink) -> Unit,
    onRemoveRemoteScreenSink: (VideoSink) -> Unit,
    onAcceptIncoming: () -> Unit,
    onDeclineIncoming: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleVideo: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSelectAudioEndpoint: (Int) -> Unit,
    onCallAudioVolumeChange: (Float) -> Unit,
    onScreenShareAudioVolumeChange: (Float) -> Unit,
    onRequestScreenShare: () -> Unit,
    onStopScreenShare: () -> Unit,
    onTakeRemoteScreenshot: (onCompleted: (Boolean) -> Unit) -> Unit,
    onUpdateCameraQuality: (ResolutionOption, FpsOption) -> Unit,
    onUpdateScreenShareQuality: (ResolutionOption, FpsOption) -> Unit,
    onRemoteFlipCamera: () -> Unit,
    onRemoteToggleCameraPower: () -> Unit,
    onTogglePrivacyShield: () -> Unit,
    onEnterPipMode: () -> Unit,
    onShareInCallMedia: (Uri, InCallMediaKind, Boolean, Long) -> Unit,
    onAcceptFileOffer: () -> Unit,
    onDeclineFileOffer: () -> Unit,
    onCancelInCallTransfer: () -> Unit,
    onDismissInCallPopup: () -> Unit,
    onSaveInCallPopup: () -> Unit,
    onOpenOneClickInCallPopupFile: () -> Unit,
    onMinimize: () -> Unit,
    onEndCall: () -> Unit
) {
    BackHandler(enabled = !isInPipMode) { onMinimize() }

    // Strict System PiP mode: ALWAYS render ONLY the remote peer's face/camera (never black, even while screen-sharing!)
    if (isInPipMode) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CallBackdropTop)
        ) {
            if (callState.hasRemoteVideo && callState.peerTelemetry.isCameraEnabled) {
                key("${callState.callId}_system_pip_remote_face") {
                    WebRtcTextureView(
                        eglBase = eglBase,
                        mirror = false,
                        fitInside = false,
                        onAttachSink = onAddRemoteCameraSink,
                        onDetachSink = onRemoveRemoteCameraSink,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    OurCallAvatar(
                        username = callState.peerUsername,
                        isOnline = false,
                        size = 76.dp
                    )
                }
            }
        }
        return
    }

    var showAudioSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var shareViewOnce by remember { mutableStateOf(false) }
    var shareTimerSeconds by remember { mutableLongStateOf(0L) }
    var showSafetyDialog by remember { mutableStateOf(false) }
    var hudVisible by remember { mutableStateOf(true) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var isPreviewSwapped by remember(callState.callId) { mutableStateOf(false) }
    var videoZoom by remember(callState.callId) { mutableFloatStateOf(1f) }
    var videoPan by remember(callState.callId) { mutableStateOf(Offset.Zero) }
    var isCapturingScreenshot by remember { mutableStateOf(false) }
    var showShutterFlash by remember { mutableStateOf(false) }

    LaunchedEffect(showShutterFlash) {
        if (showShutterFlash) {
            delay(140L)
            showShutterFlash = false
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.IMAGE, shareViewOnce, shareTimerSeconds)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.VIDEO, shareViewOnce, shareTimerSeconds)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.AUDIO, shareViewOnce, shareTimerSeconds)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.FILE, shareViewOnce, shareTimerSeconds)
    }

    val isVideoActive = callState.callType == CallType.VIDEO &&
        callState.phase != CallPhase.INCOMING_RINGING &&
        callState.phase != CallPhase.ENDED
    val canAutoHideHud = isVideoActive &&
        callState.hasRemoteVideo &&
        !callState.isLocalScreenSharing &&
        callState.phase == CallPhase.CONNECTED &&
        !showAudioSheet && !showMoreSheet && !showShareSheet && !showSafetyDialog

    LaunchedEffect(canAutoHideHud, hudVisible, hudInteractionTick) {
        if (!canAutoHideHud) {
            hudVisible = true
        } else if (hudVisible) {
            delay(5500L)
            hudVisible = false
        }
    }

    if (showSafetyDialog) {
        AlertDialog(
            onDismissRequest = { showSafetyDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            icon = { Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.safety_code_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.safety_code_desc, callState.peerUsername),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = callState.safetyCode.ifBlank { "Negotiating DTLS-SRTP keys…" },
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                    Text(
                        text = "Direct P2P WebRTC DTLS-SRTP • Pinned Identity Key • Zero Server Relay",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showSafetyDialog = false }) { Text("Verified") } }
        )
    }

    if (showAudioSheet) {
        val isAnyScreenSharing = callState.isLocalScreenSharing ||
            callState.peerTelemetry.isScreenSharing ||
            callState.hasRemoteScreenVideo
        ModalBottomSheet(
            onDismissRequest = { showAudioSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("Audio Output & Mixer", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Switch audio device and control each audio source independently.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = { showAudioSheet = false },
                        modifier = Modifier.testTag("audio_sheet_done_button")
                    ) {
                        Text("Done")
                    }
                }
                Spacer(Modifier.height(6.dp))
                callState.audioRoute.availableEndpoints.forEachIndexed { idx, endpoint ->
                    AudioEndpointRow(
                        endpoint = endpoint,
                        isSelected = endpoint.id == callState.audioRoute.activeEndpoint?.id,
                        onClick = {
                            onSelectAudioEndpoint(endpoint.id)
                            hudInteractionTick++
                        }
                    )
                    if (idx < callState.audioRoute.availableEndpoints.lastIndex) {
                        HairlineDivider(startIndent = 60.dp)
                    }
                }

                Spacer(Modifier.height(14.dp))
                HairlineDivider()
                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (isAnyScreenSharing) "Active Audio Sources" else "Call Volume",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )

                    val callSourceTitle = if (callState.callType == CallType.VIDEO) {
                        "Video Call Audio"
                    } else {
                        "Voice Call Audio"
                    }
                    val peerSubtitle = if (callState.peerUsername.isNotBlank()) {
                        "@${callState.peerUsername}'s voice volume"
                    } else {
                        "Other user's voice volume"
                    }
                    AudioSourceVolumeCard(
                        title = callSourceTitle,
                        subtitle = peerSubtitle,
                        icon = if (callState.callType == CallType.VIDEO) Icons.Filled.Videocam else Icons.Filled.PhoneInTalk,
                        volume = callState.callAudioVolume,
                        onVolumeChange = {
                            onCallAudioVolumeChange(it)
                            hudInteractionTick++
                        },
                        sliderTestTag = "call_audio_volume_slider"
                    )

                    if (isAnyScreenSharing) {
                        val screenSubtitle = when {
                            callState.isLocalScreenSharing &&
                                (callState.peerTelemetry.isScreenSharing || callState.hasRemoteScreenVideo) ->
                                "Shared screen playback & outgoing audio"
                            callState.isLocalScreenSharing ->
                                "Outgoing shared device audio level"
                            callState.peerUsername.isNotBlank() ->
                                "@${callState.peerUsername}'s shared screen audio"
                            else ->
                                "Shared screen audio level"
                        }
                        AudioSourceVolumeCard(
                            title = "Screen Share Audio",
                            subtitle = screenSubtitle,
                            icon = Icons.Filled.ScreenShare,
                            volume = callState.screenShareAudioVolume,
                            onVolumeChange = {
                                onScreenShareAudioVolumeChange(it)
                                hudInteractionTick++
                            },
                            sliderTestTag = "screen_share_audio_volume_slider"
                        )
                    }
                }
            }
        }
    }

    if (showMoreSheet) {
        InCallMoreOptionsSheet(
            callState = callState,
            isAdmin = isAdmin,
            onDismiss = { showMoreSheet = false },
            onUpdateCameraQuality = onUpdateCameraQuality,
            onUpdateScreenShareQuality = onUpdateScreenShareQuality,
            onSwitchLocalCamera = onSwitchCamera,
            onToggleLocalVideo = onToggleVideo,
            onRemoteFlipCamera = onRemoteFlipCamera,
            onRemoteToggleCameraPower = onRemoteToggleCameraPower,
            onRequestScreenShare = onRequestScreenShare,
            onStopScreenShare = onStopScreenShare,
            onTogglePrivacyShield = onTogglePrivacyShield,
            onEnterPipMode = onEnterPipMode
        )
    }

    if (showShareSheet) {
        InCallShareSheet(
            viewOnce = shareViewOnce,
            timerSeconds = shareTimerSeconds,
            onToggleViewOnce = { enabled ->
                shareViewOnce = enabled
                if (!enabled) shareTimerSeconds = 0L
            },
            onTimerSecondsChanged = { shareTimerSeconds = it },
            onDismiss = { showShareSheet = false },
            onPickKind = { kind ->
                when (kind) {
                    InCallMediaKind.IMAGE -> imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                    InCallMediaKind.VIDEO -> videoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                    InCallMediaKind.AUDIO -> audioPicker.launch(arrayOf("audio/*"))
                    InCallMediaKind.FILE -> filePicker.launch(arrayOf("*/*"))
                }
            }
        )
    }

    callState.pendingFileOffer?.let { offer ->
        PendingFileOfferDialog(
            offer = offer,
            onAccept = onAcceptFileOffer,
            onDecline = onDeclineFileOffer
        )
    }

    val canSwipeUpForMore = callState.phase != CallPhase.INCOMING_RINGING &&
        callState.phase != CallPhase.ENDED &&
        callState.inCallPopupMedia == null

    val isRemoteScreenSharing = (callState.peerTelemetry.isScreenSharing || callState.hasRemoteScreenVideo) &&
        !callState.isLocalScreenSharing

    val canZoomVideo = !callState.isLocalScreenSharing &&
        callState.inCallPopupMedia == null &&
        ((isRemoteScreenSharing && callState.hasRemoteScreenVideo) || (isVideoActive && callState.hasRemoteVideo))

    LaunchedEffect(callState.isLocalScreenSharing, isRemoteScreenSharing, callState.isVideoEnabled) {
        isPreviewSwapped = false
    }

    LaunchedEffect(isPreviewSwapped, callState.isLocalScreenSharing, isRemoteScreenSharing) {
        videoZoom = 1f
        videoPan = Offset.Zero
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(CallBackdropTop, CallBackdropMid, CallBackdropBottom)))
    ) {
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }

        // Interactive gesture layer: Discord-style pinch-to-zoom (1x..5x) + pan + double-tap zoom + swipe-up controls
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(canZoomVideo, canSwipeUpForMore, containerWidthPx, containerHeightPx) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var verticalDragTotal = 0f
                        var didMultiTouchZoom = false
                        do {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            if (canZoomVideo && pressedChanges.size >= 2) {
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                if (zoomChange != 1f || panChange != Offset.Zero) {
                                    didMultiTouchZoom = true
                                    val nextZoom = (videoZoom * zoomChange).coerceIn(1f, 5f)
                                    val maxPanX = ((nextZoom - 1f) * containerWidthPx) / 2f
                                    val maxPanY = ((nextZoom - 1f) * containerHeightPx) / 2f
                                    val nextPan = if (nextZoom <= 1.01f) {
                                        Offset.Zero
                                    } else {
                                        Offset(
                                            x = (videoPan.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                            y = (videoPan.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                        )
                                    }
                                    videoZoom = nextZoom
                                    videoPan = nextPan
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } else if (canZoomVideo && videoZoom > 1.02f && pressedChanges.size == 1) {
                                val panChange = event.calculatePan()
                                if (panChange != Offset.Zero) {
                                    val maxPanX = ((videoZoom - 1f) * containerWidthPx) / 2f
                                    val maxPanY = ((videoZoom - 1f) * containerHeightPx) / 2f
                                    videoPan = Offset(
                                        x = (videoPan.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                        y = (videoPan.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                    )
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } else if (canSwipeUpForMore && !didMultiTouchZoom && videoZoom <= 1.02f && pressedChanges.size == 1) {
                                val panChange = event.calculatePan()
                                verticalDragTotal += panChange.y
                            }
                        } while (event.changes.any { it.pressed })

                        if (canSwipeUpForMore && !didMultiTouchZoom && videoZoom <= 1.02f && verticalDragTotal < -72f) {
                            hudVisible = true
                            hudInteractionTick++
                            showMoreSheet = true
                        }
                    }
                }
                .pointerInput(canAutoHideHud, canZoomVideo) {
                    detectTapGestures(
                        onTap = {
                            if (canAutoHideHud) {
                                hudVisible = !hudVisible
                                if (hudVisible) hudInteractionTick++
                            }
                        },
                        onDoubleTap = {
                            if (canZoomVideo) {
                                if (videoZoom > 1.05f) {
                                    videoZoom = 1f
                                    videoPan = Offset.Zero
                                } else {
                                    videoZoom = 2.2f
                                    videoPan = Offset.Zero
                                }
                                hudInteractionTick++
                            }
                        }
                    )
                }
        ) {
            val zoomTransformModifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = videoZoom
                    scaleY = videoZoom
                    translationX = videoPan.x
                    translationY = videoPan.y
                }

            // 1. Primary Full-Screen Surface (supports Discord pinch-to-zoom & WhatsApp double-tap preview swap):
            if (callState.isLocalScreenSharing) {
                AtmosphericPeerCenter(
                    username = "Sharing Your Screen",
                    subtitle = buildString {
                        append(callState.telemetry.captureLabel)
                        if (callState.isSystemAudioActive) append(" • System Audio")
                    },
                    isPulsing = true
                )
            } else if (isRemoteScreenSharing && callState.hasRemoteScreenVideo) {
                val showRemoteFaceFull = isPreviewSwapped && callState.hasRemoteVideo && callState.peerTelemetry.isCameraEnabled
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    if (showRemoteFaceFull) {
                        key("${callState.callId}_remote_camera_swapped_full") {
                            WebRtcTextureView(
                                eglBase = eglBase,
                                mirror = false,
                                fitInside = false,
                                onAttachSink = onAddRemoteCameraSink,
                                onDetachSink = onRemoveRemoteCameraSink,
                                modifier = zoomTransformModifier
                            )
                        }
                    } else {
                        key("${callState.callId}_remote_screen_full") {
                            WebRtcTextureView(
                                eglBase = eglBase,
                                mirror = false,
                                fitInside = true,
                                onAttachSink = onAddRemoteScreenSink,
                                onDetachSink = onRemoveRemoteScreenSink,
                                modifier = zoomTransformModifier
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = hudVisible,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(240)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(170.dp)
                                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)))
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(200.dp)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))
                        )
                    }
                }
            } else if (isVideoActive && callState.hasRemoteVideo) {
                val showLocalFull = isPreviewSwapped && callState.isVideoEnabled
                if (showLocalFull) {
                    key("${callState.callId}_local_camera_swapped_full") {
                        WebRtcTextureView(
                            eglBase = eglBase,
                            mirror = callState.isFrontCamera,
                            fitInside = false,
                            onAttachSink = onAddLocalCameraSink,
                            onDetachSink = onRemoveLocalCameraSink,
                            modifier = zoomTransformModifier
                        )
                    }
                } else {
                    key("${callState.callId}_remote_camera_full") {
                        WebRtcTextureView(
                            eglBase = eglBase,
                            mirror = false,
                            fitInside = false,
                            onAttachSink = onAddRemoteCameraSink,
                            onDetachSink = onRemoveRemoteCameraSink,
                            modifier = zoomTransformModifier
                        )
                    }
                }
                AnimatedVisibility(
                    visible = hudVisible,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(240)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(170.dp)
                                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)))
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(200.dp)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))
                        )
                    }
                }
            } else {
                AtmosphericPeerCenter(
                    username = callState.peerUsername,
                    subtitle = when (callState.phase) {
                        CallPhase.INCOMING_RINGING ->
                            if (callState.callType == CallType.VIDEO) stringResource(R.string.incoming_video_call)
                            else stringResource(R.string.incoming_audio_call)
                        CallPhase.OUTGOING_RINGING -> "Ringing securely…"
                        CallPhase.CONNECTING -> "Verifying DTLS-SRTP keys…"
                        CallPhase.CONNECTED -> formatCallDuration(callState.elapsedSeconds)
                        CallPhase.RECONNECTING -> "Reconnecting… ${callState.reconnectSecondsRemaining}s"
                        CallPhase.ENDED -> callState.endReasonMessage ?: "Call ended"
                        else -> ""
                    },
                    isPulsing = callState.phase == CallPhase.INCOMING_RINGING ||
                        callState.phase == CallPhase.OUTGOING_RINGING ||
                        callState.phase == CallPhase.CONNECTED ||
                        callState.phase == CallPhase.RECONNECTING,
                    isEndedError = callState.phase == CallPhase.ENDED
                )
            }
        }

        // 2. Floating Draggable Small Preview Window (smooth 20dp rounded corners via TextureView + WhatsApp double-tap swap):
        //    - When I am sharing my screen: ALWAYS show the OTHER user's face (remote camera)!
        //    - When THEY are sharing their screen: show THEIR face (or double-tap to swap screen & face)!
        //    - Normal video call: show my local camera preview (or double-tap to swap with peer camera)!
        if (callState.isLocalScreenSharing) {
            if (callState.hasRemoteVideo) {
                key("${callState.callId}_local_share_peer_face_pip") {
                    DraggablePipPreview(
                        containerWidthPx = containerWidthPx,
                        containerHeightPx = containerHeightPx,
                        eglBase = eglBase,
                        mirror = false,
                        fitInside = false,
                        fallbackUsername = callState.peerUsername,
                        showVideo = callState.peerTelemetry.isCameraEnabled,
                        onAttachSink = onAddRemoteCameraSink,
                        onDetachSink = onRemoveRemoteCameraSink,
                        onDoubleTap = null
                    )
                }
            }
        } else if (isRemoteScreenSharing) {
            if (callState.hasRemoteVideo && callState.hasRemoteScreenVideo) {
                if (isPreviewSwapped) {
                    key("${callState.callId}_remote_share_screen_swapped_pip") {
                        DraggablePipPreview(
                            containerWidthPx = containerWidthPx,
                            containerHeightPx = containerHeightPx,
                            eglBase = eglBase,
                            mirror = false,
                            fitInside = true,
                            fallbackUsername = callState.peerUsername,
                            showVideo = true,
                            onAttachSink = onAddRemoteScreenSink,
                            onDetachSink = onRemoveRemoteScreenSink,
                            onDoubleTap = {
                                isPreviewSwapped = false
                                hudInteractionTick++
                            }
                        )
                    }
                } else {
                    key("${callState.callId}_remote_share_peer_face_pip") {
                        DraggablePipPreview(
                            containerWidthPx = containerWidthPx,
                            containerHeightPx = containerHeightPx,
                            eglBase = eglBase,
                            mirror = false,
                            fitInside = false,
                            fallbackUsername = callState.peerUsername,
                            showVideo = callState.peerTelemetry.isCameraEnabled,
                            onAttachSink = onAddRemoteCameraSink,
                            onDetachSink = onRemoveRemoteCameraSink,
                            onDoubleTap = {
                                if (callState.peerTelemetry.isCameraEnabled) {
                                    isPreviewSwapped = true
                                    hudInteractionTick++
                                }
                            }
                        )
                    }
                }
            }
        } else if (isVideoActive && callState.isVideoEnabled) {
            if (isPreviewSwapped && callState.hasRemoteVideo) {
                key("${callState.callId}_remote_camera_swapped_pip") {
                    DraggablePipPreview(
                        containerWidthPx = containerWidthPx,
                        containerHeightPx = containerHeightPx,
                        eglBase = eglBase,
                        mirror = false,
                        fitInside = false,
                        fallbackUsername = callState.peerUsername,
                        showVideo = callState.peerTelemetry.isCameraEnabled,
                        onAttachSink = onAddRemoteCameraSink,
                        onDetachSink = onRemoveRemoteCameraSink,
                        onDoubleTap = {
                            isPreviewSwapped = false
                            hudInteractionTick++
                        }
                    )
                }
            } else {
                key("${callState.callId}_local_camera_pip") {
                    DraggablePipPreview(
                        containerWidthPx = containerWidthPx,
                        containerHeightPx = containerHeightPx,
                        eglBase = eglBase,
                        mirror = callState.isFrontCamera,
                        fitInside = false,
                        fallbackUsername = "You",
                        showVideo = true,
                        onAttachSink = onAddLocalCameraSink,
                        onDetachSink = onRemoveLocalCameraSink,
                        onDoubleTap = if (callState.hasRemoteVideo) {
                            {
                                isPreviewSwapped = true
                                hudInteractionTick++
                            }
                        } else null
                    )
                }
            }
        }

        // 3. Top Edge-to-Edge Live Transfer Progress Bar (pinned flush at the very top edge of the screen)
        callState.activeInCallTransfer?.let { transfer ->
            TopTransferProgressBar(
                transfer = transfer,
                onCancel = onCancelInCallTransfer,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }

        // 4. Clean Top HUD: Top-left Minimize, Center Peer+Timer+E2EE, Top-right Camera Rotation (no 3-dot icon; swipe up opens controls)
        AnimatedVisibility(
            visible = (hudVisible || !canAutoHideHud) && callState.phase != CallPhase.ENDED,
            enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { -it / 2 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .displayCutoutPadding()
                .padding(
                    top = if (callState.activeInCallTransfer != null) 58.dp else 12.dp,
                    start = 14.dp,
                    end = 14.dp
                )
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Top-left Minimize to Dynamic Island
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(48.dp)
                        .springPressScale(pressedScale = 0.88f, onClick = onMinimize)
                        .clip(CircleShape)
                        .background(CallHudGlass)
                        .border(1.dp, CallHudGlassBorder, CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Minimize to Dynamic Island"
                        }
                        .testTag("minimize_call_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                }

                // Center pill: peer name, timer, E2EE safety chip, live capture quality
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isVideoActive && callState.hasRemoteVideo && !callState.isLocalScreenSharing) {
                        Surface(
                            color = CallHudGlass,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.border(1.dp, CallHudGlassBorder, RoundedCornerShape(50))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(callState.peerUsername, style = MaterialTheme.typography.titleSmall, color = Color.White)
                                Text(
                                    text = when (callState.phase) {
                                        CallPhase.CONNECTED -> formatCallDuration(callState.elapsedSeconds)
                                        CallPhase.RECONNECTING -> "Reconnecting ${callState.reconnectSecondsRemaining}s"
                                        else -> "Connecting…"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = MonoFontFamily,
                                    color = if (callState.phase == CallPhase.RECONNECTING) Color(0xFFF59E0B) else OnlinePulseGreen
                                )
                            }
                        }
                    }

                    if (callState.phase == CallPhase.RECONNECTING) {
                        Surface(
                            color = Color(0xFF451A03).copy(alpha = 0.90f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f), RoundedCornerShape(50))
                        ) {
                            Text(
                                text = "Reconnecting… ${callState.reconnectSecondsRemaining}s left",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = Color(0xFFFDE68A),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = CallHudGlass,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp, CallHudGlassBorder, RoundedCornerShape(50))
                                .springPressScale(pressedScale = 0.95f) {
                                    hudInteractionTick++
                                    showSafetyDialog = true
                                }
                                .testTag("safety_code_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = "E2EE", tint = OnlinePulseGreen, modifier = Modifier.size(12.dp))
                                Text("E2EE", style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                        if (isVideoActive) {
                            Surface(
                                color = CallHudGlass,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.border(1.dp, CallHudGlassBorder, RoundedCornerShape(50))
                            ) {
                                Text(
                                    text = callState.telemetry.captureLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = Color.White.copy(alpha = 0.92f),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Top-right: Camera rotation button only (swipe up opens controls sheet)
                if (callState.phase != CallPhase.INCOMING_RINGING &&
                    callState.callType == CallType.VIDEO &&
                    !callState.isLocalScreenSharing
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(48.dp)
                            .springPressScale(pressedScale = 0.88f) {
                                hudInteractionTick++
                                onSwitchCamera()
                            }
                            .clip(CircleShape)
                            .background(CallHudGlass)
                            .border(1.dp, CallHudGlassBorder, CircleShape)
                            .semantics {
                                role = Role.Button
                                contentDescription = "Switch camera"
                            }
                            .testTag("switch_camera_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Cameraswitch,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        // 5. Bottom Action Dock (Incoming Accept/Decline OR Active Call Dock with Screen Share & 4-Option Share)
        if (callState.phase == CallPhase.INCOMING_RINGING) {
            IncomingCallDock(
                isVideo = callState.callType == CallType.VIDEO,
                onDecline = onDeclineIncoming,
                onAccept = onAcceptIncoming,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 44.dp, vertical = 42.dp)
            )
        } else if (callState.phase != CallPhase.ENDED) {
            AnimatedVisibility(
                visible = hudVisible || !canAutoHideHud || videoZoom > 1.04f,
                enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 2 },
                exit = fadeOut(tween(200)) + slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 14.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Discord-style Zoom Level Indicator + One-Tap Reset
                    AnimatedVisibility(
                        visible = videoZoom > 1.04f,
                        enter = fadeIn(tween(160)),
                        exit = fadeOut(tween(160))
                    ) {
                        Surface(
                            color = CallHudGlass,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp, CallHudGlassBorder, RoundedCornerShape(50))
                                .clickable {
                                    videoZoom = 1f
                                    videoPan = Offset.Zero
                                    hudInteractionTick++
                                }
                                .testTag("reset_video_zoom_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ZoomOutMap,
                                    contentDescription = "Reset zoom",
                                    tint = OnlinePulseGreen,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = String.format("%.1fx • Reset", videoZoom),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    if (hudVisible || !canAutoHideHud) {
                        Surface(
                            color = CallHudGlass,
                            shape = RoundedCornerShape(34.dp),
                            modifier = Modifier.border(1.dp, CallHudGlassBorder, RoundedCornerShape(34.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (callState.callType == CallType.VIDEO) {
                                    CallControlButton(
                                        icon = if (callState.isVideoEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                        contentDescription = "Toggle camera",
                                        active = !callState.isVideoEnabled,
                                        testTag = "toggle_video_button",
                                        onClick = { hudInteractionTick++; onToggleVideo() }
                                    )
                                }

                                CallControlButton(
                                    icon = Icons.Filled.AttachFile,
                                    contentDescription = "Share media or file",
                                    active = false,
                                    testTag = "in_call_share_button",
                                    onClick = { hudInteractionTick++; showShareSheet = true }
                                )

                                CallControlButton(
                                    icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                    contentDescription = if (callState.isMuted) stringResource(R.string.action_unmute) else stringResource(R.string.action_mute),
                                    active = callState.isMuted,
                                    testTag = "mute_button",
                                    onClick = { hudInteractionTick++; onToggleMute() }
                                )

                                val activeAudioIcon = when (callState.audioRoute.activeEndpoint?.type) {
                                    AudioEndpointType.BLUETOOTH -> Icons.Filled.BluetoothAudio
                                    AudioEndpointType.WIRED_HEADSET -> Icons.Filled.Headset
                                    AudioEndpointType.USB_HEADSET -> Icons.Filled.Usb
                                    AudioEndpointType.SPEAKER -> Icons.Filled.VolumeUp
                                    else -> Icons.Filled.PhoneInTalk
                                }
                                CallControlButton(
                                    icon = activeAudioIcon,
                                    contentDescription = stringResource(R.string.action_audio_devices),
                                    active = callState.audioRoute.isSpeakerOn ||
                                        callState.audioRoute.activeEndpoint?.type == AudioEndpointType.BLUETOOTH,
                                    testTag = "audio_route_button",
                                    onClick = { hudInteractionTick++; showAudioSheet = true }
                                )

                                if (callState.phase == CallPhase.CONNECTED || callState.phase == CallPhase.CONNECTING) {
                                    CallControlButton(
                                        icon = Icons.Filled.PhotoCamera,
                                        contentDescription = stringResource(R.string.action_take_screenshot),
                                        active = isCapturingScreenshot,
                                        testTag = "take_remote_screenshot_button",
                                        onClick = {
                                            if (!isCapturingScreenshot) {
                                                hudInteractionTick++
                                                isCapturingScreenshot = true
                                                onTakeRemoteScreenshot { saved ->
                                                    isCapturingScreenshot = false
                                                    if (saved) showShutterFlash = true
                                                }
                                            }
                                        }
                                    )
                                }

                                val endCallDesc = stringResource(R.string.action_end_call)
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .springPressScale(pressedScale = 0.88f, onClick = onEndCall)
                                        .clip(CircleShape)
                                        .background(CallCrimsonDark)
                                        .semantics {
                                            role = Role.Button
                                            contentDescription = endCallDesc
                                        }
                                        .testTag("end_call_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Filled.CallEnd, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                                }
                            }
                        }

                        // Swipe-up affordance pill to open the controls & telemetry sheet
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    hudInteractionTick++
                                    showMoreSheet = true
                                }
                                .padding(horizontal = 14.dp, vertical = 2.dp)
                                .testTag("swipe_up_controls_handle"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 4.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.42f))
                                )
                                Text(
                                    text = "Swipe up for controls",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Full-screen In-Call Shared Media Popup Viewer (Image / Video / Audio / One-Click File)
        callState.inCallPopupMedia?.let { popup ->
            InCallPopupOverlay(
                media = popup,
                isPrivacyShieldActive = callState.isPrivacyShieldActive,
                onSave = onSaveInCallPopup,
                onOpenOneClickFile = onOpenOneClickInCallPopupFile,
                onDismiss = onDismissInCallPopup
            )
        }

        // Brief camera shutter flash pulse when a clean remote-camera screenshot succeeds
        AnimatedVisibility(
            visible = showShutterFlash,
            enter = fadeIn(tween(45)),
            exit = fadeOut(tween(130)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.38f))
            )
        }
    }
}

@Composable
private fun DraggablePipPreview(
    containerWidthPx: Float,
    containerHeightPx: Float,
    eglBase: EglBase,
    mirror: Boolean,
    fitInside: Boolean = false,
    fallbackUsername: String,
    showVideo: Boolean,
    onAttachSink: (VideoSink) -> Unit,
    onDetachSink: (VideoSink) -> Unit,
    onDoubleTap: (() -> Unit)? = null
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val isLandscape = containerWidthPx > containerHeightPx

    val pipWidthDp = if (isLandscape) 144.dp else 112.dp
    val pipHeightDp = if (isLandscape) 94.dp else 160.dp
    val pipWidthPx = with(density) { pipWidthDp.toPx() }
    val pipHeightPx = with(density) { pipHeightDp.toPx() }
    val horizontalMarginPx = with(density) { (if (isLandscape) 24.dp else 16.dp).toPx() }
    val topMarginPx = with(density) { (if (isLandscape) 64.dp else 116.dp).toPx() }
    val bottomMarginPx = with(density) { (if (isLandscape) 90.dp else 132.dp).toPx() }

    val minX = horizontalMarginPx
    val maxX = (containerWidthPx - pipWidthPx - horizontalMarginPx).coerceAtLeast(minX)
    val minY = topMarginPx
    val maxY = (containerHeightPx - pipHeightPx - bottomMarginPx).coerceAtLeast(minY)

    val offsetX = remember { Animatable(maxX) }
    val offsetY = remember { Animatable(minY) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(maxX, maxY) {
        if (!initialized) {
            offsetX.snapTo(maxX)
            offsetY.snapTo(minY)
            initialized = true
        } else {
            offsetX.snapTo(offsetX.value.coerceIn(minX, maxX))
            offsetY.snapTo(offsetY.value.coerceIn(minY, maxY))
        }
    }

    val snapSpec = remember { spring<Float>(dampingRatio = 0.78f, stiffness = 360f) }
    val pipShape = RoundedCornerShape(20.dp)

    Surface(
        shape = pipShape,
        color = CallBackdropTop,
        shadowElevation = 14.dp,
        modifier = Modifier
            .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
            .size(width = pipWidthDp, height = pipHeightDp)
            .clip(pipShape)
            .pointerInput(onDoubleTap) {
                if (onDoubleTap != null) {
                    detectTapGestures(onDoubleTap = { onDoubleTap() })
                }
            }
            .pointerInput(minX, maxX, minY, maxY) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            offsetX.snapTo((offsetX.value + dragAmount.x).coerceIn(minX, maxX))
                            offsetY.snapTo((offsetY.value + dragAmount.y).coerceIn(minY, maxY))
                        }
                    },
                    onDragEnd = {
                        val targetX = if (offsetX.value < (minX + maxX) / 2f) minX else maxX
                        val targetY = if (offsetY.value < (minY + maxY) / 2f) minY else maxY
                        scope.launch { offsetX.animateTo(targetX, snapSpec) }
                        scope.launch { offsetY.animateTo(targetY, snapSpec) }
                    },
                    onDragCancel = {
                        val targetX = if (offsetX.value < (minX + maxX) / 2f) minX else maxX
                        val targetY = if (offsetY.value < (minY + maxY) / 2f) minY else maxY
                        scope.launch { offsetX.animateTo(targetX, snapSpec) }
                        scope.launch { offsetY.animateTo(targetY, snapSpec) }
                    }
                )
            }
            .testTag("local_pip_preview")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(pipShape)
                .background(if (fitInside) Color.Black else CallBackdropTop)
        ) {
            if (showVideo) {
                WebRtcTextureView(
                    eglBase = eglBase,
                    mirror = mirror,
                    fitInside = fitInside,
                    onAttachSink = onAttachSink,
                    onDetachSink = onDetachSink,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(pipShape)
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    OurCallAvatar(username = fallbackUsername, isOnline = false, size = 54.dp)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(1.4.dp, Color.White.copy(alpha = 0.34f), pipShape)
            )
        }
    }
}

@Composable
private fun IncomingCallDock(
    isVideo: Boolean,
    onDecline: () -> Unit,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "incoming_accept_pulse")
    val ringScale by infinite.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.38f,
        animationSpec = infiniteRepeatable(tween(1350, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "accept_ring_scale"
    )
    val ringAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1350, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "accept_ring_alpha"
    )

    val declineLabel = stringResource(R.string.action_decline)
    val acceptLabel = stringResource(R.string.action_accept)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(70.dp)
                    .springPressScale(pressedScale = 0.88f, onClick = onDecline)
                    .clip(CircleShape)
                    .background(CallCrimsonDark)
                    .semantics { role = Role.Button; contentDescription = declineLabel }
                    .testTag("decline_call_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.CallEnd, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(declineLabel, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.labelLarge)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .graphicsLayer { scaleX = ringScale; scaleY = ringScale; alpha = ringAlpha }
                        .clip(CircleShape)
                        .background(CallAcceptGreen)
                )
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .springPressScale(pressedScale = 0.88f, onClick = onAccept)
                        .clip(CircleShape)
                        .background(CallAcceptGreen)
                        .semantics { role = Role.Button; contentDescription = acceptLabel }
                        .testTag("accept_call_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(acceptLabel, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun AtmosphericPeerCenter(
    username: String,
    subtitle: String,
    isPulsing: Boolean,
    isEndedError: Boolean = false
) {
    val infinite = rememberInfiniteTransition(label = "call_aura")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "aura_phase"
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(modifier = Modifier.size(210.dp), contentAlignment = Alignment.Center) {
                if (isPulsing) {
                    listOf(0f, 0.33f, 0.66f).forEach { offset ->
                        val progress = (phase + offset) % 1f
                        val scale = 1.0f + progress * 0.82f
                        val alpha = (1f - progress) * 0.34f
                        Box(
                            modifier = Modifier
                                .size(118.dp)
                                .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
                                .clip(CircleShape)
                                .border(1.5.dp, OnlinePulseGreen, CircleShape)
                                .background(OnlinePulseGreen.copy(alpha = 0.14f))
                        )
                    }
                }
                OurCallAvatar(
                    username = username,
                    isOnline = false,
                    size = 114.dp,
                    modifier = Modifier.border(
                        2.dp,
                        if (isEndedError) CallCrimsonDark else Color.White.copy(alpha = 0.24f),
                        CircleShape
                    )
                )
            }
            Text(username, style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = MonoFontFamily,
                color = if (isEndedError) CallCrimsonDark else OnlinePulseGreen
            )
        }
    }
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val bg = if (active) Color.White else Color.White.copy(alpha = 0.14f)
    val tint = if (active) Color(0xFF0A0E12) else Color.White
    Box(
        modifier = Modifier
            .size(48.dp)
            .springPressScale(pressedScale = 0.88f, onClick = onClick)
            .clip(CircleShape)
            .background(bg)
            .semantics { role = Role.Button; this.contentDescription = contentDescription }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun AudioEndpointRow(endpoint: AudioEndpoint, isSelected: Boolean, onClick: () -> Unit) {
    val icon = when (endpoint.type) {
        AudioEndpointType.BLUETOOTH -> Icons.Filled.BluetoothAudio
        AudioEndpointType.WIRED_HEADSET -> Icons.Filled.Headset
        AudioEndpointType.USB_HEADSET -> Icons.Filled.Usb
        AudioEndpointType.SPEAKER -> Icons.Filled.VolumeUp
        AudioEndpointType.EARPIECE -> Icons.Filled.PhoneInTalk
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(endpoint.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                if (endpoint.isInputCapable) "Output & Microphone" else "Audio Output",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isSelected) {
            Icon(Icons.Filled.Check, contentDescription = "Active device", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun AudioSourceVolumeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    sliderTestTag: String
) {
    val percent = ((volume.coerceIn(0f, 1.5f) * 100f) + 0.5f).toInt()
    val isMuted = percent == 0
    val isBoosted = percent > 100
    var lastNonZeroVolume by remember { mutableStateOf(1.0f) }
    if (volume > 0.02f) {
        lastNonZeroVolume = volume
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isMuted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = when {
                        isMuted -> MaterialTheme.colorScheme.errorContainer
                        isBoosted -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (isMuted) "Muted" else "$percent%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            isMuted -> MaterialTheme.colorScheme.onErrorContainer
                            isBoosted -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = {
                        if (isMuted) onVolumeChange(lastNonZeroVolume.coerceAtLeast(0.5f))
                        else onVolumeChange(0f)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("${sliderTestTag}_mute_toggle")
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        contentDescription = if (isMuted) "Unmute $title" else "Mute $title",
                        tint = if (isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = volume.coerceIn(0f, 1.5f),
                    onValueChange = onVolumeChange,
                    valueRange = 0f..1.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(sliderTestTag)
                )
            }
        }
    }
}


private fun formatCallDuration(totalSeconds: Long): String {
    val hrs = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return if (hrs > 0) String.format("%02d:%02d:%02d", hrs, mins, secs)
    else String.format("%02d:%02d", mins, secs)
}
