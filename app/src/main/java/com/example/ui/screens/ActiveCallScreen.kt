package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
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
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ZoomOutMap
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.filters.FaceFilterId
import com.example.filters.VoiceFilterId
import com.example.location.DeviceLocationFix
import com.example.location.LocationGeoUtils
import com.example.location.LocationMessagePayload
import com.example.location.rememberDeviceCompassHeading
import com.example.ui.components.MediaFilterStudioPanel
import com.example.ui.components.MediaFilterTab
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import com.example.R
import com.example.call.ActiveCallUiState
import com.example.call.AudioEndpoint
import com.example.call.AudioEndpointType
import com.example.call.CallPhase
import com.example.call.FrontFlashStyle
import com.example.call.InCallMediaKind
import com.example.data.local.CallType
import com.example.data.local.FpsOption
import com.example.data.local.ResolutionOption
import com.example.data.local.ScreenshotCaptureMode
import com.example.ui.components.FrontScreenFlashOverlay
import com.example.ui.components.HairlineDivider
import com.example.ui.components.InCallFlashControlPanel
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.ProfessionalCallEndedOverlay
import com.example.ui.components.ProfessionalIncomingCallOverlay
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
import kotlin.math.abs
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
private enum class CallUiLayer {
    HUD,
    CLEAN,
    SILENT_CHAT
}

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
    onSelectFaceFilter: (FaceFilterId) -> Unit = {},
    onSelectVoiceFilter: (VoiceFilterId) -> Unit = {},
    onSelectAudioEndpoint: (Int) -> Unit,
    onCallAudioVolumeChange: (Float) -> Unit,
    onScreenShareAudioVolumeChange: (Float) -> Unit,
    onRequestScreenShare: () -> Unit,
    onStopScreenShare: () -> Unit,
    onTakeRemoteScreenshot: (modeOverride: ScreenshotCaptureMode?, onCompleted: (Boolean) -> Unit) -> Unit,
    onToggleScreenshotFlash: () -> Unit = {},
    onUpdateCameraQuality: (ResolutionOption, FpsOption) -> Unit,
    onUpdateScreenShareQuality: (ResolutionOption, FpsOption) -> Unit,
    onRemoteFlipCamera: () -> Unit,
    onRemoteToggleCameraPower: () -> Unit,
    onRemoteToggleMic: () -> Unit = {},
    onRemoteToggleBackFlash: (Boolean) -> Unit = {},
    onToggleLocalBackTorch: () -> Unit = {},
    onSetLocalFrontFlash: (FrontFlashStyle, Float, Float) -> Unit = { _, _, _ -> },
    onRemoteSetFrontFlash: (FrontFlashStyle, Float, Float) -> Unit = { _, _, _ -> },
    onTogglePrivacyShield: () -> Unit,
    onSelectScreenshotCaptureMode: (ScreenshotCaptureMode) -> Unit,
    onEnterPipMode: () -> Unit,
    onShareInCallMedia: (Uri, InCallMediaKind, Boolean, Long) -> Unit,
    onShareInCallText: (String) -> Unit = {},
    onAcceptFileOffer: () -> Unit,
    onDeclineFileOffer: () -> Unit,
    onCancelInCallTransfer: () -> Unit,
    onDismissInCallPopup: () -> Unit,
    onSaveInCallPopup: () -> Unit,
    onOpenOneClickInCallPopupFile: () -> Unit,
    chatMessages: List<ChatMessageEntity> = emptyList(),
    isPeerTyping: Boolean = false,
    onToggleSilentMode: () -> Unit = {},
    onSendSilentChatText: (String) -> Unit = {},
    onSilentTypingChanged: (Boolean) -> Unit = {},
    onMarkSilentChatRead: () -> Unit = {},
    currentLocationFix: DeviceLocationFix? = null,
    isLocationProviderEnabled: Boolean = true,
    onAcquireLocationPreview: () -> Unit = {},
    onReleaseLocationPreview: () -> Unit = {},
    onRefreshLocationFix: () -> Unit = {},
    onSendCurrentLocation: (lat: Double, lng: Double, accuracy: Float, caption: String) -> Unit = { _, _, _, _ -> },
    onStartLiveLocation: (durationMinutes: Int, lat: Double, lng: Double, accuracy: Float, caption: String) -> Unit = { _, _, _, _, _ -> },
    onStopLiveLocation: (messageId: String) -> Unit = {},
    onMinimize: () -> Unit,
    onEndCall: () -> Unit,
    onDismissCallEnded: () -> Unit = {}
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val isCallActiveForWake = callState.phase == CallPhase.OUTGOING_RINGING ||
        callState.phase == CallPhase.INCOMING_RINGING ||
        callState.phase == CallPhase.CONNECTING ||
        callState.phase == CallPhase.CONNECTED ||
        callState.phase == CallPhase.RECONNECTING
    val isLocalCameraOnForWake = callState.callType == CallType.VIDEO && callState.isVideoEnabled
    val isRemoteCameraOnForWake = callState.hasRemoteVideo && callState.peerTelemetry.isCameraEnabled
    val shouldKeepScreenOn = isCallActiveForWake && (isLocalCameraOnForWake || isRemoteCameraOnForWake)

    DisposableEffect(hostView, shouldKeepScreenOn) {
        hostView.keepScreenOn = shouldKeepScreenOn
        onDispose {
            hostView.keepScreenOn = false
        }
    }

    BackHandler(enabled = !isInPipMode) {
        if (callState.phase == CallPhase.ENDED) {
            onDismissCallEnded()
        } else {
            onMinimize()
        }
    }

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

    if (callState.phase == CallPhase.INCOMING_RINGING) {
        ProfessionalIncomingCallOverlay(
            callState = callState,
            onDecline = onDeclineIncoming,
            onAccept = onAcceptIncoming
        )
        return
    }

    if (callState.phase == CallPhase.ENDED) {
        ProfessionalCallEndedOverlay(
            callState = callState,
            onDismiss = onDismissCallEnded
        )
        return
    }

    val uiScope = rememberCoroutineScope()
    var showAudioSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showTextShareDialog by remember { mutableStateOf(false) }
    var shareViewOnce by remember { mutableStateOf(false) }
    var shareTimerSeconds by remember { mutableLongStateOf(0L) }
    var showSafetyDialog by remember { mutableStateOf(false) }
    var uiLayer by remember(callState.callId) { mutableStateOf(CallUiLayer.HUD) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var silentChatInteractionTick by remember { mutableIntStateOf(0) }
    var dockMorphMode by remember(callState.callId) { mutableStateOf(DockMorphMode.NONE) }
    var isPreviewSwapped by remember(callState.callId) { mutableStateOf(false) }
    var videoZoom by remember(callState.callId) { mutableFloatStateOf(1f) }
    var videoPan by remember(callState.callId) { mutableStateOf(Offset.Zero) }
    var zoomHudVisible by remember(callState.callId) { mutableStateOf(false) }
    var zoomChangeTick by remember(callState.callId) { mutableIntStateOf(0) }
    var isCapturingScreenshot by remember { mutableStateOf(false) }
    var silentDraftText by remember(callState.callId) { mutableStateOf("") }
    var isSilentAttachMenuOpen by remember(callState.callId) { mutableStateOf(false) }
    var isPickingSilentMedia by remember(callState.callId) { mutableStateOf(false) }
    var showInCallLocationPicker by remember(callState.callId) { mutableStateOf(false) }
    var viewingInCallLocationMessageId by remember(callState.callId) { mutableStateOf<String?>(null) }
    var showFlashControlPanel by remember(callState.callId) { mutableStateOf(false) }
    var flashPanelTargetIsPeer by remember(callState.callId) { mutableStateOf(false) }
    var showFaceFilterPanel by remember(callState.callId) { mutableStateOf(false) }
    val flashHaptic = LocalHapticFeedback.current
    BackHandler(enabled = !isInPipMode && showFaceFilterPanel) {
        showFaceFilterPanel = false
    }

    val hasLocationPermission = remember(context, showInCallLocationPicker, viewingInCallLocationMessageId) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        isPickingSilentMedia = false
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            showInCallLocationPicker = true
        }
    }

    fun openLocationPickerWithPermission() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showInCallLocationPicker = true
        } else {
            isPickingSilentMedia = true
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    // Track peer's active live location (whether started in Silent Mode OR in Chat outside call!)
    var locationClockMs by remember(callState.callId) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(callState.callId, callState.phase) {
        while (callState.phase == CallPhase.CONNECTED) {
            locationClockMs = System.currentTimeMillis()
            delay(4_000L)
        }
    }
    val activePeerLiveLocation = remember(chatMessages, locationClockMs) {
        chatMessages
            .asReversed()
            .firstNotNullOfOrNull { msg ->
                if (!msg.isOutgoing && msg.messageType == ChatMessageType.LIVE_LOCATION.name) {
                    val parsed = LocationMessagePayload.fromJson(msg.textContent)
                    if (parsed != null && parsed.isLiveActive(locationClockMs)) {
                        msg to parsed
                    } else null
                } else null
            }
    }
    val needsLiveCompass = activePeerLiveLocation != null &&
        callState.phase == CallPhase.CONNECTED &&
        hasLocationPermission

    DisposableEffect(needsLiveCompass) {
        if (needsLiveCompass) onAcquireLocationPreview()
        onDispose { if (needsLiveCompass) onReleaseLocationPreview() }
    }
    val deviceCompassHeading by rememberDeviceCompassHeading(
        enabled = needsLiveCompass && currentLocationFix != null
    )
    val airTagFinderState = remember(activePeerLiveLocation, currentLocationFix, deviceCompassHeading) {
        val peerPair = activePeerLiveLocation ?: return@remember null
        val myFix = currentLocationFix ?: return@remember null
        val peerLoc = peerPair.second
        val distMeters = LocationGeoUtils.distanceMeters(
            myFix.latitude,
            myFix.longitude,
            peerLoc.latitude,
            peerLoc.longitude
        )
        val bearingToPeer = LocationGeoUtils.bearingDegrees(
            myFix.latitude,
            myFix.longitude,
            peerLoc.latitude,
            peerLoc.longitude
        )
        val relativeAngle = ((bearingToPeer - deviceCompassHeading) % 360f + 360f) % 360f
        Triple(peerPair.first, relativeAngle, LocationGeoUtils.formatCompactDistance(distMeters))
    }

    // Continuous 1:1 finger-tracked Controls Sheet state
    var controlsSheetHeightPx by remember { mutableFloatStateOf(1600f) }
    val controlsSheetOffsetPx = remember { Animatable(1600f) }
    var controlsSheetInitialized by remember { mutableStateOf(false) }
    val isControlsSheetOpen = controlsSheetOffsetPx.value < controlsSheetHeightPx - 8f

    val densityForIme = LocalDensity.current
    val isImeOpen = WindowInsets.ime.getBottom(densityForIme) > 0

    fun openControlsSheet() {
        uiLayer = CallUiLayer.HUD
        hudInteractionTick++
        dockMorphMode = DockMorphMode.NONE
        uiScope.launch {
            controlsSheetOffsetPx.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = 360f)
            )
        }
    }

    fun closeControlsSheet() {
        uiScope.launch {
            controlsSheetOffsetPx.animateTo(
                targetValue = controlsSheetHeightPx,
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 420f)
            )
        }
    }

    // Zoom text auto-hides 2 seconds after zoom stops changing
    LaunchedEffect(zoomChangeTick) {
        if (zoomChangeTick > 0) {
            zoomHudVisible = true
            delay(2_000L)
            zoomHudVisible = false
        }
    }

    // Immediately hide zoom text and revert any open dock morph when leaving Layer 1 (HUD)
    LaunchedEffect(uiLayer) {
        if (uiLayer != CallUiLayer.HUD) {
            zoomHudVisible = false
            dockMorphMode = DockMorphMode.NONE
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        isPickingSilentMedia = false
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.IMAGE, shareViewOnce, shareTimerSeconds)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        isPickingSilentMedia = false
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.VIDEO, shareViewOnce, shareTimerSeconds)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        isPickingSilentMedia = false
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.AUDIO, shareViewOnce, shareTimerSeconds)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        isPickingSilentMedia = false
        if (uri != null) onShareInCallMedia(uri, InCallMediaKind.FILE, shareViewOnce, shareTimerSeconds)
    }

    fun launchSharePicker(kind: InCallMediaKind) {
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

    val isVideoActive = callState.callType == CallType.VIDEO &&
        callState.phase != CallPhase.INCOMING_RINGING &&
        callState.phase != CallPhase.ENDED
    var silentDisableGraceActive by remember(callState.callId) { mutableStateOf(false) }
    var prevSilentModeEnabled by remember(callState.callId) { mutableStateOf(callState.isSilentModeEnabled) }
    val hasSilentChatFeature = callState.isSilentModeEnabled || silentDisableGraceActive

    // Separate Layer-1 HUD modals from Layer-3 Silent Chat attach/location/clipboard modals so opening
    // Silent Chat tools NEVER kicks the screen back to default call controls!
    val canUseLayeredUi = (isVideoActive && callState.hasRemoteVideo || hasSilentChatFeature) &&
        !callState.isLocalScreenSharing &&
        callState.phase == CallPhase.CONNECTED

    val hasHudModalOpen = showAudioSheet || isControlsSheetOpen || showShareSheet ||
        showSafetyDialog || showFaceFilterPanel || dockMorphMode != DockMorphMode.NONE

    val hasSilentModalOpen = isSilentAttachMenuOpen ||
        showInCallLocationPicker ||
        viewingInCallLocationMessageId != null ||
        isPickingSilentMedia ||
        (showTextShareDialog && uiLayer == CallUiLayer.SILENT_CHAT)

    val canAutoHideHud = canUseLayeredUi &&
        !hasHudModalOpen &&
        !(showTextShareDialog && uiLayer == CallUiLayer.HUD)

    val hudVisible = !canUseLayeredUi || hasHudModalOpen || uiLayer == CallUiLayer.HUD

    // Layer 3: Sync Silent Mode enable/disable for both users with 5s auto-hide / tap-to-hide delay on disable
    LaunchedEffect(callState.isSilentModeEnabled) {
        val wasEnabled = prevSilentModeEnabled
        val nowEnabled = callState.isSilentModeEnabled
        prevSilentModeEnabled = nowEnabled
        if (nowEnabled && callState.phase == CallPhase.CONNECTED) {
            silentDisableGraceActive = false
            closeControlsSheet()
            uiLayer = CallUiLayer.SILENT_CHAT
            silentChatInteractionTick++
        } else if (wasEnabled && !nowEnabled && callState.phase == CallPhase.CONNECTED) {
            // Silent Mode disabled by either peer: keep active UI visible for 5s (auto-hides after 5s or immediately on tap)
            closeControlsSheet()
            if (uiLayer == CallUiLayer.SILENT_CHAT) {
                silentDisableGraceActive = true
                silentChatInteractionTick++
            } else if (uiLayer == CallUiLayer.HUD) {
                silentDisableGraceActive = false
                hudInteractionTick++
            } else {
                silentDisableGraceActive = false
            }
        } else if (!nowEnabled && !silentDisableGraceActive && uiLayer == CallUiLayer.SILENT_CHAT) {
            uiLayer = CallUiLayer.CLEAN
        }
    }

    // Incoming silent message pops up Layer 3 for 5 seconds
    LaunchedEffect(callState.incomingSilentMessageTick) {
        if (callState.incomingSilentMessageTick > 0 && callState.phase == CallPhase.CONNECTED) {
            if (!hasHudModalOpen && !showTextShareDialog) {
                silentDisableGraceActive = false
                uiLayer = CallUiLayer.SILENT_CHAT
                silentChatInteractionTick++
            }
        }
    }

    // Layer 1 (HUD) auto-hide to Layer 2 (CLEAN) after 5s
    LaunchedEffect(canUseLayeredUi, hasHudModalOpen, uiLayer, hudInteractionTick, showTextShareDialog) {
        if (!canUseLayeredUi || hasHudModalOpen) {
            uiLayer = CallUiLayer.HUD
        } else if (uiLayer == CallUiLayer.HUD && !showTextShareDialog) {
            delay(5_000L)
            uiLayer = CallUiLayer.CLEAN
        }
    }

    // Layer 3 (SILENT_CHAT) auto-hide to Layer 2 (CLEAN) after 5s (paused while attach strip / picker / IME / draft is active)
    LaunchedEffect(
        canUseLayeredUi,
        hasHudModalOpen,
        hasSilentModalOpen,
        uiLayer,
        silentChatInteractionTick,
        isImeOpen,
        silentDraftText,
        silentDisableGraceActive
    ) {
        if (canUseLayeredUi && !hasHudModalOpen && uiLayer == CallUiLayer.SILENT_CHAT) {
            if (silentDisableGraceActive && !hasSilentModalOpen) {
                delay(5_000L)
                silentDisableGraceActive = false
                uiLayer = CallUiLayer.CLEAN
            } else if (!isImeOpen && silentDraftText.isEmpty() && !hasSilentModalOpen) {
                delay(5_000L)
                uiLayer = CallUiLayer.CLEAN
            }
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
        var audioSheetTab by remember { mutableIntStateOf(0) } // 0 = Audio, 1 = Audio Output
        val callSourceTitle = if (callState.callType == CallType.VIDEO) {
            "Video Audio"
        } else {
            "Call Audio"
        }
        val peerSubtitle = if (callState.peerUsername.isNotBlank()) {
            "@${callState.peerUsername}'s audio output volume"
        } else {
            "Adjust live call audio output"
        }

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
                // Top 2-Tab Switcher: Audio (default) | Audio Output — tap outside sheet to dismiss
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            Triple(0, "Audio", Icons.Filled.Tune),
                            Triple(1, "Audio Output", Icons.Filled.VolumeUp)
                        ).forEach { (tabIdx, label, icon) ->
                            val selected = audioSheetTab == tabIdx
                            Surface(
                                onClick = {
                                    audioSheetTab = tabIdx
                                    hudInteractionTick++
                                },
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag(if (tabIdx == 0) "audio_sheet_tab_audio" else "audio_sheet_tab_output")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (audioSheetTab == 0) {
                    // Tab 0: Call/Video Volume Slider + Screen Share Audio Slider (when sharing)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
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
                } else {
                    // Tab 1: Audio Output Device Selector (Speaker, Earpiece, Bluetooth, Wired/USB)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Select Output Device",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                        )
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
                    }
                }
            }
        }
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
            onPickKind = { kind -> launchSharePicker(kind) },
            onPickText = { showTextShareDialog = true }
        )
    }

    if (showTextShareDialog) {
        InCallTextShareDialog(
            peerUsername = callState.peerUsername,
            onDismiss = { showTextShareDialog = false },
            onSendText = onShareInCallText
        )
    }

    if (showInCallLocationPicker) {
        LocationPickerDialog(
            peerUsername = callState.peerUsername,
            currentFix = currentLocationFix,
            isProviderEnabled = isLocationProviderEnabled,
            onAcquireTracking = onAcquireLocationPreview,
            onReleaseTracking = onReleaseLocationPreview,
            onRefreshFix = onRefreshLocationFix,
            onSendCurrentLocation = onSendCurrentLocation,
            onStartLiveLocation = onStartLiveLocation,
            onDismiss = { showInCallLocationPicker = false }
        )
    }

    val viewingLocationEntity = remember(viewingInCallLocationMessageId, chatMessages) {
        val id = viewingInCallLocationMessageId ?: return@remember null
        chatMessages.firstOrNull { it.messageId == id }
    }
    if (viewingLocationEntity != null) {
        LiveLocationFullScreenDialog(
            message = viewingLocationEntity,
            peerUsername = callState.peerUsername,
            myCurrentFix = currentLocationFix,
            hasLocationPermission = hasLocationPermission,
            onAcquireTracking = onAcquireLocationPreview,
            onReleaseTracking = onReleaseLocationPreview,
            onStopSharing = onStopLiveLocation,
            onShareMyLiveLocation = {
                viewingInCallLocationMessageId = null
                openLocationPickerWithPermission()
            },
            onDismiss = { viewingInCallLocationMessageId = null }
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

    var primaryVideoAspect by remember(callState.callId, isPreviewSwapped, isRemoteScreenSharing) {
        mutableFloatStateOf(0f)
    }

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
        val viewAspect = if (containerHeightPx > 1f) containerWidthPx / containerHeightPx else (9f / 16f)
        val isShowingRemoteScreenPrimary = isRemoteScreenSharing &&
            callState.hasRemoteScreenVideo &&
            !(isPreviewSwapped && callState.hasRemoteVideo && callState.peerTelemetry.isCameraEnabled)
        val coverScale = if (isShowingRemoteScreenPrimary || primaryVideoAspect <= 0.01f) {
            1f
        } else {
            maxOf(primaryVideoAspect / viewAspect, viewAspect / primaryVideoAspect).coerceIn(1f, 4f)
        }
        val minZoom = if (isShowingRemoteScreenPrimary) 1f else (1f / coverScale).coerceIn(0.25f, 1f)
        val effectiveVideoScale = coverScale * videoZoom

        fun computeMaxPan(forZoom: Float): Pair<Float, Float> {
            val effScale = coverScale * forZoom
            if (primaryVideoAspect <= 0.01f) {
                val mx = ((effScale - 1f) * containerWidthPx / 2f).coerceAtLeast(0f)
                val my = ((effScale - 1f) * containerHeightPx / 2f).coerceAtLeast(0f)
                return mx to my
            }
            val baseFitW = if (primaryVideoAspect > viewAspect) containerWidthPx else containerHeightPx * primaryVideoAspect
            val baseFitH = if (primaryVideoAspect > viewAspect) containerWidthPx / primaryVideoAspect else containerHeightPx
            val displayedW = baseFitW * effScale
            val displayedH = baseFitH * effScale
            val mx = ((displayedW - containerWidthPx) / 2f).coerceAtLeast(0f)
            val my = ((displayedH - containerHeightPx) / 2f).coerceAtLeast(0f)
            return mx to my
        }

        LaunchedEffect(minZoom) {
            if (videoZoom < minZoom) {
                videoZoom = minZoom
                videoPan = Offset.Zero
            }
        }

        // Interactive gesture layer: pinch-only zoom (full lens minZoom..5x) + pan + double-tap reset + 1:1 finger-tracked swipe-up sheet
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(canZoomVideo, canSwipeUpForMore, containerWidthPx, containerHeightPx, minZoom, coverScale, primaryVideoAspect, controlsSheetHeightPx) {
                    val dragSlopPx = viewConfiguration.touchSlop
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var verticalDragTotal = 0f
                        var horizontalDragTotal = 0f
                        var didMultiTouchZoom = false
                        var isDraggingControlsSheet = false
                        do {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            if (canZoomVideo && pressedChanges.size >= 2) {
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                if (zoomChange != 1f || panChange != Offset.Zero) {
                                    didMultiTouchZoom = true
                                    val nextZoom = (videoZoom * zoomChange).coerceIn(minZoom, 5f)
                                    val (maxPanX, maxPanY) = computeMaxPan(nextZoom)
                                    val nextPan = if (maxPanX <= 1f && maxPanY <= 1f) {
                                        Offset.Zero
                                    } else {
                                        Offset(
                                            x = (videoPan.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                            y = (videoPan.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                        )
                                    }
                                    if (abs(nextZoom - videoZoom) > 0.004f) {
                                        zoomChangeTick++
                                    }
                                    videoZoom = nextZoom
                                    videoPan = nextPan
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } else if (canZoomVideo && (videoZoom > 1.04f || videoZoom < 0.96f) && pressedChanges.size == 1 && !isDraggingControlsSheet) {
                                val (maxPanX, maxPanY) = computeMaxPan(videoZoom)
                                val panChange = event.calculatePan()
                                if (maxPanX > 1f || maxPanY > 1f) {
                                    if (panChange != Offset.Zero) {
                                        videoPan = Offset(
                                            x = (videoPan.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                            y = (videoPan.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                        )
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } else if (canSwipeUpForMore && !didMultiTouchZoom) {
                                    verticalDragTotal += panChange.y
                                    horizontalDragTotal += panChange.x
                                    if (!isDraggingControlsSheet && verticalDragTotal < -dragSlopPx &&
                                        abs(verticalDragTotal) > abs(horizontalDragTotal) * 1.15f
                                    ) {
                                        isDraggingControlsSheet = true
                                        dockMorphMode = DockMorphMode.NONE
                                        uiLayer = CallUiLayer.HUD
                                        hudInteractionTick++
                                    }
                                }
                            } else if (canSwipeUpForMore && !didMultiTouchZoom && pressedChanges.size == 1) {
                                val panChange = event.calculatePan()
                                if (!isDraggingControlsSheet) {
                                    verticalDragTotal += panChange.y
                                    horizontalDragTotal += panChange.x
                                    if (videoZoom <= 1.04f &&
                                        verticalDragTotal < -dragSlopPx &&
                                        abs(verticalDragTotal) > abs(horizontalDragTotal) * 1.15f
                                    ) {
                                        isDraggingControlsSheet = true
                                        dockMorphMode = DockMorphMode.NONE
                                        uiLayer = CallUiLayer.HUD
                                        hudInteractionTick++
                                    }
                                }
                                if (isDraggingControlsSheet && panChange.y != 0f) {
                                    val nextOffset = (controlsSheetOffsetPx.value + panChange.y)
                                        .coerceIn(0f, controlsSheetHeightPx)
                                    uiScope.launch { controlsSheetOffsetPx.snapTo(nextOffset) }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (isDraggingControlsSheet) {
                            val openThreshold = controlsSheetHeightPx * 0.80f
                            if (controlsSheetOffsetPx.value < openThreshold) {
                                openControlsSheet()
                            } else {
                                closeControlsSheet()
                            }
                        }
                    }
                }
                .pointerInput(canAutoHideHud, canZoomVideo, dockMorphMode, hasSilentChatFeature, silentDisableGraceActive, callState.isSilentModeEnabled) {
                    detectTapGestures(
                        onTap = {
                            if (dockMorphMode != DockMorphMode.NONE) {
                                dockMorphMode = DockMorphMode.NONE
                                hudInteractionTick++
                            } else if (canAutoHideHud) {
                                // 3-Layer tap cycle:
                                // Layer 1 (HUD) -> Tap -> Layer 2 (CLEAN, nothing on screen)
                                // Layer 2 (CLEAN) -> Tap -> Layer 3 (SILENT_CHAT if enabled, else HUD)
                                // Layer 3 (SILENT_CHAT) -> Tap -> Layer 2 (CLEAN if disabling) or Layer 1 (HUD)
                                when (uiLayer) {
                                    CallUiLayer.HUD -> uiLayer = CallUiLayer.CLEAN
                                    CallUiLayer.CLEAN -> {
                                        if (hasSilentChatFeature) {
                                            uiLayer = CallUiLayer.SILENT_CHAT
                                            silentChatInteractionTick++
                                        } else {
                                            uiLayer = CallUiLayer.HUD
                                            hudInteractionTick++
                                        }
                                    }
                                    CallUiLayer.SILENT_CHAT -> {
                                        if (silentDisableGraceActive || !callState.isSilentModeEnabled) {
                                            silentDisableGraceActive = false
                                            uiLayer = CallUiLayer.CLEAN
                                        } else {
                                            uiLayer = CallUiLayer.HUD
                                            hudInteractionTick++
                                        }
                                    }
                                }
                            }
                        },
                        onDoubleTap = {
                            // Pinch-only first zoom: double-tap ONLY resets back to 1.0x when already zoomed in/out
                            if (canZoomVideo && (videoZoom > 1.05f || videoZoom < 0.95f)) {
                                videoZoom = 1f
                                videoPan = Offset.Zero
                                zoomHudVisible = false
                                hudInteractionTick++
                            }
                        }
                    )
                }
        ) {
            val zoomTransformModifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = effectiveVideoScale
                    scaleY = effectiveVideoScale
                    translationX = videoPan.x
                    translationY = videoPan.y
                }

            // 1. Primary Full-Screen Surface (full-lens pinch-to-zoom & WhatsApp double-tap preview swap):
            if (callState.isLocalScreenSharing) {
                AtmosphericPeerCenter(
                    username = "Sharing Your Screen",
                    subtitle = buildString {
                        append(callState.telemetry.captureLabel)
                        if (callState.isSystemAudioActive) append(" • System Audio")
                    },
                    isPulsing = true,
                    actionLabel = "Stop Sharing",
                    actionIcon = Icons.Filled.StopScreenShare,
                    actionTestTag = "stop_screen_share_center_button",
                    onActionClick = onStopScreenShare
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
                                fitInside = true,
                                onAttachSink = onAddRemoteCameraSink,
                                onDetachSink = onRemoveRemoteCameraSink,
                                onVideoAspectRatioChanged = { primaryVideoAspect = it },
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
                                onVideoAspectRatioChanged = { primaryVideoAspect = it },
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
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    if (showLocalFull) {
                        key("${callState.callId}_local_camera_swapped_full") {
                            WebRtcTextureView(
                                eglBase = eglBase,
                                mirror = callState.isFrontCamera,
                                fitInside = true,
                                onAttachSink = onAddLocalCameraSink,
                                onDetachSink = onRemoveLocalCameraSink,
                                onVideoAspectRatioChanged = { primaryVideoAspect = it },
                                modifier = zoomTransformModifier
                            )
                        }
                    } else {
                        key("${callState.callId}_remote_camera_full") {
                            WebRtcTextureView(
                                eglBase = eglBase,
                                mirror = false,
                                fitInside = true,
                                onAttachSink = onAddRemoteCameraSink,
                                onDetachSink = onRemoveRemoteCameraSink,
                                onVideoAspectRatioChanged = { primaryVideoAspect = it },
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

        // 3b. Admin-Only Live Peer Screen Recording Alert (NEVER rendered for non-admin users)
        if (isAdmin && callState.isPeerScreenRecordingAdminAlert && callState.phase != CallPhase.ENDED) {
            Surface(
                color = Color(0xD9DC2626),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .displayCutoutPadding()
                    .padding(top = if (hudVisible) 82.dp else 14.dp)
                    .testTag("admin_peer_recording_alert_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                    Text(
                        text = "@${callState.peerUsername.ifBlank { "Peer" }} is recording",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }

        // 3b. Front Camera Glowing Screen Flash Overlay (Border / Circle / Softbox)
        if (callState.callType == CallType.VIDEO &&
            callState.isFrontCamera &&
            callState.localFrontFlashStyle != FrontFlashStyle.OFF &&
            callState.phase != CallPhase.INCOMING_RINGING &&
            callState.phase != CallPhase.ENDED
        ) {
            FrontScreenFlashOverlay(
                style = callState.localFrontFlashStyle,
                widthDp = callState.localFrontFlashWidthDp,
                brightness = callState.localFrontFlashBrightness,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 4. Minimal Editorial Top HUD: Borderless translucent side buttons + refined unboxed typography stack
        AnimatedVisibility(
            visible = hudVisible && callState.phase != CallPhase.ENDED,
            enter = fadeIn(tween(200)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { -it / 3 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { -it / 3 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .displayCutoutPadding()
                .padding(
                    top = if (callState.activeInCallTransfer != null && !callState.activeInCallTransfer.isCompactBarOnly) 58.dp else 10.dp,
                    start = 12.dp,
                    end = 12.dp
                )
        ) {
            val hudShadow = remember {
                Shadow(
                    color = Color.Black.copy(alpha = 0.65f),
                    offset = Offset(0f, 1.5f),
                    blurRadius = 6f
                )
            }
            val liveStreamQuality = remember(
                callState.telemetry.remoteCaptureLabel,
                callState.telemetry.captureLabel,
                callState.isLocalScreenSharing
            ) {
                val raw = if (callState.isLocalScreenSharing) {
                    callState.telemetry.captureLabel
                } else {
                    callState.telemetry.remoteCaptureLabel.ifBlank { callState.telemetry.captureLabel }
                }
                raw.replace(" • ", " ")
            }

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                // Top-left Minimize to Dynamic Island (48dp touch target, sleek 42dp borderless circle)
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(48.dp)
                        .springPressScale(pressedScale = 0.88f, onClick = onMinimize)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Minimize to Dynamic Island"
                        }
                        .testTag("minimize_call_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.30f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Clean unboxed centered header: Name + tiny E2EE lock, and subtle single-line timer · quality
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            hudInteractionTick++
                            showSafetyDialog = true
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("safety_code_chip"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "End-to-end encrypted",
                            tint = OnlinePulseGreen,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = callState.peerUsername,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                shadow = hudShadow
                            ),
                            color = Color.White,
                            maxLines = 1
                        )
                    }

                    val statusMetadata = when (callState.phase) {
                        CallPhase.CONNECTED -> {
                            val dur = formatCallDuration(callState.elapsedSeconds)
                            if (isVideoActive && liveStreamQuality.isNotBlank()) "$dur  ·  $liveStreamQuality" else dur
                        }
                        CallPhase.RECONNECTING -> "Reconnecting · ${callState.reconnectSecondsRemaining}s"
                        CallPhase.INCOMING_RINGING -> if (callState.callType == CallType.VIDEO) "Incoming video" else "Incoming call"
                        CallPhase.OUTGOING_RINGING -> "Ringing…"
                        else -> "Connecting…"
                    }
                    Text(
                        text = statusMetadata,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Medium,
                            shadow = hudShadow
                        ),
                        color = if (callState.phase == CallPhase.RECONNECTING) Color(0xFFFBBF24) else Color.White.copy(alpha = 0.80f),
                        maxLines = 1
                    )

                    // Apple AirTag-style compact compass arrow + distance pill right in the FPS & Time HUD section
                    if (airTagFinderState != null) {
                        val (peerLocMsg, relAngle, compactDist) = airTagFinderState
                        AirTagCompassHudPill(
                            relativeAngleDegrees = relAngle,
                            distanceText = compactDist,
                            onClick = { viewingInCallLocationMessageId = peerLocMsg.messageId }
                        )
                    }
                }

                // Top-right: Dual Visual/Audio Filters + Switch Camera buttons
                if (callState.phase != CallPhase.INCOMING_RINGING && callState.phase != CallPhase.ENDED) {
                    val showCameraControls = callState.callType == CallType.VIDEO && !callState.isLocalScreenSharing
                    val isAnyLocalFlashOn = if (callState.isFrontCamera) {
                        callState.localFrontFlashStyle != FrontFlashStyle.OFF
                    } else {
                        callState.isLocalTorchEnabled
                    }
                    val hasActiveFace = showCameraControls && callState.activeFaceFilter != FaceFilterId.NONE
                    val hasActiveVoice = callState.activeVoiceFilter != VoiceFilterId.NONE
                    val hasActiveFilter = hasActiveFace || hasActiveVoice
                    val badgeAccent = when {
                        hasActiveFace -> callState.activeFaceFilter.accentColor
                        hasActiveVoice -> callState.activeVoiceFilter.accentColor
                        else -> Color.Transparent
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // 1-tap Visual + Audio Filters toggle (available on BOTH video & voice calls)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    hudInteractionTick++
                                    showFlashControlPanel = false
                                    showFaceFilterPanel = !showFaceFilterPanel
                                }
                                .semantics {
                                    role = Role.Button
                                    contentDescription = if (showCameraControls) "Visual and audio filters" else "Voice changer filters"
                                }
                                .testTag("call_face_filters_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            showFaceFilterPanel -> MaterialTheme.colorScheme.primary
                                            hasActiveFilter -> badgeAccent.copy(alpha = 0.85f)
                                            else -> Color.Black.copy(alpha = 0.30f)
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (hasActiveFilter) {
                                    Text(
                                        text = if (hasActiveFace) callState.activeFaceFilter.emoji else callState.activeVoiceFilter.emoji,
                                        fontSize = 18.sp
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            if (hasActiveFace && hasActiveVoice) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 6.dp, end = 6.dp)
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(callState.activeVoiceFilter.accentColor)
                                        .border(1.dp, Color.White, CircleShape)
                                )
                            }
                        }

                        if (showCameraControls) {
                        @OptIn(ExperimentalFoundationApi::class)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = {
                                        hudInteractionTick++
                                        onSwitchCamera()
                                    },
                                    onLongClick = {
                                        flashHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        hudInteractionTick++
                                        flashPanelTargetIsPeer = false
                                        showFaceFilterPanel = false
                                        showFlashControlPanel = true
                                    }
                                )
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Switch camera. Long press for flash controls"
                                }
                                .testTag("switch_camera_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isAnyLocalFlashOn) Color(0xFFF59E0B).copy(alpha = 0.85f)
                                        else Color.Black.copy(alpha = 0.30f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Cameraswitch,
                                    contentDescription = null,
                                    tint = if (isAnyLocalFlashOn) Color(0xFF14120C) else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (isAnyLocalFlashOn) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 6.dp, end = 6.dp)
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .border(1.dp, Color(0xFFF59E0B), CircleShape)
                                )
                            }
                        }
                        }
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
            val isZoomModified = videoZoom > 1.04f || videoZoom < 0.96f
            AnimatedVisibility(
                visible = hudVisible || !canAutoHideHud,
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
                    // Transparent, background-free zoom readout — auto-hides 2s after zoom stops OR immediately when HUD hides
                    AnimatedVisibility(
                        visible = zoomHudVisible && hudVisible && isZoomModified,
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(220))
                    ) {
                        val zoomBadgeText = if (videoZoom <= minZoom + 0.03f && minZoom < 0.96f) {
                            "Full Lens"
                        } else {
                            String.format("%.1fx", videoZoom)
                        }
                        Text(
                            text = zoomBadgeText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.78f),
                                    offset = Offset(0f, 2f),
                                    blurRadius = 8f
                                )
                            ),
                            color = Color.White,
                            modifier = Modifier
                                .clickable {
                                    videoZoom = 1f
                                    videoPan = Offset.Zero
                                    zoomHudVisible = false
                                    hudInteractionTick++
                                }
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("reset_video_zoom_chip")
                        )
                    }

                    // Allow pressing anywhere on the bottom control dock or handle and smoothly
                    // dragging upward 1:1 with finger to slide up the controls panel.
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.pointerInput(canSwipeUpForMore, dockMorphMode, controlsSheetHeightPx) {
                            if (!canSwipeUpForMore || dockMorphMode != DockMorphMode.NONE) return@pointerInput
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial
                                )
                                val startX = down.position.x
                                val startY = down.position.y
                                var prevY = startY
                                var isDraggingUp = false
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val dx = change.position.x - startX
                                    val dy = change.position.y - startY
                                    val stepY = change.position.y - prevY
                                    prevY = change.position.y
                                    if (!isDraggingUp && dy < -touchSlop && abs(dy) > abs(dx) * 1.1f) {
                                        isDraggingUp = true
                                        uiLayer = CallUiLayer.HUD
                                        hudInteractionTick++
                                    }
                                    if (isDraggingUp) {
                                        // Consume so child buttons cancel cleanly instead of triggering click
                                        change.consume()
                                        val nextOffset = (controlsSheetOffsetPx.value + stepY)
                                            .coerceIn(0f, controlsSheetHeightPx)
                                        uiScope.launch { controlsSheetOffsetPx.snapTo(nextOffset) }
                                    }
                                }
                                if (isDraggingUp) {
                                    val openThreshold = controlsSheetHeightPx * 0.80f
                                    if (controlsSheetOffsetPx.value < openThreshold) {
                                        openControlsSheet()
                                    } else {
                                        closeControlsSheet()
                                    }
                                }
                            }
                        }
                    ) {
                        // Small swipe-up drag handle bar positioned ABOVE the island (no hint text)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { openControlsSheet() }
                                .padding(horizontal = 24.dp, vertical = 6.dp)
                                .testTag("swipe_up_controls_handle"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 36.dp, height = 4.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.48f))
                            )
                        }

                        MorphingCallDock(
                            callState = callState,
                            morphMode = dockMorphMode,
                            onMorphModeChange = { next ->
                                dockMorphMode = next
                                hudInteractionTick++
                            },
                            canCaptureScreenshot = callState.phase == CallPhase.CONNECTED || callState.phase == CallPhase.CONNECTING,
                            screenshotCapturing = isCapturingScreenshot,
                            isVideoCall = callState.phase == CallPhase.CONNECTED || callState.phase == CallPhase.CONNECTING,
                            onToggleVideo = onToggleVideo,
                            onOpenShareSheet = { showShareSheet = true },
                            onLaunchQuickShareMedia = { kind -> launchSharePicker(kind) },
                            onOpenTextShareDialog = { showTextShareDialog = true },
                            onToggleMute = onToggleMute,
                            onRemoteToggleMic = onRemoteToggleMic,
                            onOpenAudioSheet = { showAudioSheet = true },
                            onSetCallAudioVolume = onCallAudioVolumeChange,
                            onCaptureScreenshot = { modeOverride ->
                                if (!isCapturingScreenshot) {
                                    isCapturingScreenshot = true
                                    onTakeRemoteScreenshot(modeOverride) { _ ->
                                        isCapturingScreenshot = false
                                    }
                                }
                            },
                            onToggleScreenshotFlash = onToggleScreenshotFlash,
                            onRemoteFlipCamera = onRemoteFlipCamera,
                            onRemoteToggleCameraPower = onRemoteToggleCameraPower,
                            onRemoteToggleBackFlash = onRemoteToggleBackFlash,
                            onOpenPeerFlashControls = {
                                hudInteractionTick++
                                flashPanelTargetIsPeer = true
                                showFlashControlPanel = true
                            },
                            onEndCall = onEndCall,
                            onDockVerticalDragDelta = { deltaY ->
                                if (canSwipeUpForMore) {
                                    val next = (controlsSheetOffsetPx.value + deltaY).coerceIn(0f, controlsSheetHeightPx)
                                    uiScope.launch { controlsSheetOffsetPx.snapTo(next) }
                                }
                            },
                            onDockVerticalDragEnd = {
                                if (canSwipeUpForMore) {
                                    if (controlsSheetOffsetPx.value < controlsSheetHeightPx * 0.80f) {
                                        openControlsSheet()
                                    } else {
                                        closeControlsSheet()
                                    }
                                }
                            },
                            onUserActivity = { hudInteractionTick++ }
                        )
                    }
                }
            }

            // 5a. Floating Front/Back Flash Control Panel (Me & @Peer live controls)
            AnimatedVisibility(
                visible = showFlashControlPanel && callState.callType == CallType.VIDEO && callState.phase != CallPhase.ENDED,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 110.dp)
            ) {
                InCallFlashControlPanel(
                    callState = callState,
                    initialTargetIsPeer = flashPanelTargetIsPeer,
                    onSetLocalFrontFlash = onSetLocalFrontFlash,
                    onToggleLocalBackTorch = onToggleLocalBackTorch,
                    onSetRemoteFrontFlash = onRemoteSetFrontFlash,
                    onSetRemoteBackFlash = onRemoteToggleBackFlash,
                    onDismiss = { showFlashControlPanel = false }
                )
            }

            // 5a-2. Floating Dual Visual + Audio Filters Studio (Visual face filters + Voice changer)
            val canShowVisualTab = callState.callType == CallType.VIDEO && !callState.isLocalScreenSharing
            AnimatedVisibility(
                visible = showFaceFilterPanel && callState.phase != CallPhase.ENDED && callState.phase != CallPhase.INCOMING_RINGING,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = 104.dp)
            ) {
                MediaFilterStudioPanel(
                    selectedFaceFilter = callState.activeFaceFilter,
                    onSelectFaceFilter = { filter ->
                        hudInteractionTick++
                        onSelectFaceFilter(filter)
                    },
                    selectedVoiceFilter = callState.activeVoiceFilter,
                    onSelectVoiceFilter = { voice ->
                        hudInteractionTick++
                        onSelectVoiceFilter(voice)
                    },
                    showVisualTab = canShowVisualTab,
                    showAudioTab = true,
                    initialTab = if (canShowVisualTab) MediaFilterTab.VISUAL else MediaFilterTab.AUDIO,
                    isInsideLiveCall = true,
                    showBackdrop = true
                )
            }

            // 5b. Layer 3: Transparent In-Call Silent Mode Chat (100% clear video, current session messages only, auto-hides every 5s)
            val showSilentChat = canUseLayeredUi &&
                !hasHudModalOpen &&
                uiLayer == CallUiLayer.SILENT_CHAT &&
                hasSilentChatFeature &&
                callState.phase == CallPhase.CONNECTED &&
                callState.inCallPopupMedia == null
            AnimatedVisibility(
                visible = showSilentChat,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    InCallSilentChatOverlay(
                        messages = chatMessages,
                        sessionStartedAtMillis = callState.silentSessionStartedAtMillis,
                        isPeerTyping = isPeerTyping,
                        draftText = silentDraftText,
                        onDraftTextChange = { next ->
                            silentDraftText = next
                            silentChatInteractionTick++
                            onSilentTypingChanged(next.isNotBlank())
                        },
                        onSendText = { textToSend ->
                            silentDraftText = ""
                            silentChatInteractionTick++
                            onSilentTypingChanged(false)
                            onSendSilentChatText(textToSend)
                        },
                        onOpenLocationPicker = {
                            silentChatInteractionTick++
                            openLocationPickerWithPermission()
                        },
                        onOpenClipboardShare = {
                            silentChatInteractionTick++
                            showTextShareDialog = true
                        },
                        onPickMedia = { kind ->
                            silentChatInteractionTick++
                            isPickingSilentMedia = true
                            launchSharePicker(kind)
                        },
                        onOpenLocationMessage = { locMsg ->
                            silentChatInteractionTick++
                            viewingInCallLocationMessageId = locMsg.messageId
                        },
                        onAttachMenuOpenChanged = { open ->
                            isSilentAttachMenuOpen = open
                            silentChatInteractionTick++
                        },
                        onTapBackground = {
                            if (silentDisableGraceActive || !callState.isSilentModeEnabled) {
                                silentDisableGraceActive = false
                                uiLayer = CallUiLayer.CLEAN
                            } else {
                                uiLayer = CallUiLayer.HUD
                                hudInteractionTick++
                            }
                        },
                        onMarkRead = onMarkSilentChatRead
                    )

                    // Apple AirTag-style translucent compass arrow + distance in the top FPS/time section
                    // Appears with Silent Chat and hides automatically the moment Silent Chat hides!
                    if (airTagFinderState != null) {
                        val (peerLocMsg, relAngle, compactDist) = airTagFinderState
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .displayCutoutPadding()
                                .padding(top = 12.dp)
                        ) {
                            AirTagCompassHudPill(
                                relativeAngleDegrees = relAngle,
                                distanceText = compactDist,
                                onClick = { viewingInCallLocationMessageId = peerLocMsg.messageId }
                            )
                        }
                    }
                }
            }
        }

        // 6. Smooth 1:1 Finger-Tracked Swipe-Up Controls Sheet
        if (canSwipeUpForMore) {
            InteractiveFingerTrackedSheet(
                sheetOffsetPx = controlsSheetOffsetPx,
                sheetHeightPx = controlsSheetHeightPx,
                onMeasuredHeightPx = { measured ->
                    val wasClosed = !controlsSheetInitialized || !isControlsSheetOpen
                    controlsSheetHeightPx = measured
                    if (wasClosed) {
                        controlsSheetInitialized = true
                        uiScope.launch { controlsSheetOffsetPx.snapTo(measured) }
                    }
                },
                onRequestClose = { closeControlsSheet() },
                onRequestOpen = { openControlsSheet() }
            ) {
                InCallMoreOptionsContent(
                    callState = callState,
                    isAdmin = isAdmin,
                    onDismiss = { closeControlsSheet() },
                    onUpdateCameraQuality = onUpdateCameraQuality,
                    onUpdateScreenShareQuality = onUpdateScreenShareQuality,
                    onSwitchLocalCamera = onSwitchCamera,
                    onToggleLocalVideo = onToggleVideo,
                    onRemoteFlipCamera = onRemoteFlipCamera,
                    onRemoteToggleCameraPower = onRemoteToggleCameraPower,
                    onRemoteToggleBackFlash = onRemoteToggleBackFlash,
                    onOpenFlashControls = { isPeer ->
                        closeControlsSheet()
                        flashPanelTargetIsPeer = isPeer
                        showFlashControlPanel = true
                    },
                    onRequestScreenShare = onRequestScreenShare,
                    onStopScreenShare = onStopScreenShare,
                    onTogglePrivacyShield = onTogglePrivacyShield,
                    onSelectScreenshotCaptureMode = onSelectScreenshotCaptureMode,
                    onToggleScreenshotFlash = onToggleScreenshotFlash,
                    onToggleSilentMode = onToggleSilentMode,
                    onEnterPipMode = onEnterPipMode
                )
            }
        }

        // 7. Full-screen In-Call Shared Media Popup Viewer (Image / Video / Audio / One-Click File)
        callState.inCallPopupMedia?.let { popup ->
            InCallPopupOverlay(
                media = popup,
                isPrivacyShieldActive = callState.isPrivacyShieldActive,
                onSave = onSaveInCallPopup,
                onOpenOneClickFile = onOpenOneClickInCallPopupFile,
                onDismiss = onDismissInCallPopup
            )
        }
    }
}

private enum class PipHiddenEdge {
    LEFT,
    RIGHT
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

    // Minimal edge padding so the floating preview can move freely across the ENTIRE screen
    val edgePadXPx = with(density) { 6.dp.toPx() }
    val edgePadYPx = with(density) { 8.dp.toPx() }
    val minX = edgePadXPx
    val maxX = (containerWidthPx - pipWidthPx - edgePadXPx).coerceAtLeast(minX)
    val minY = edgePadYPx
    val maxY = (containerHeightPx - pipHeightPx - edgePadYPx).coerceAtLeast(minY)

    // Initial comfortable resting spot below the top-right camera button (user can drag anywhere after)
    val initialX = (containerWidthPx - pipWidthPx - with(density) { 14.dp.toPx() }).coerceIn(minX, maxX)
    val initialY = with(density) { (if (isLandscape) 64.dp else 108.dp).toPx() }.coerceIn(minY, maxY)

    val offsetX = remember { Animatable(initialX) }
    val offsetY = remember { Animatable(initialY) }
    var hiddenEdge by remember { mutableStateOf<PipHiddenEdge?>(null) }
    var initialized by remember { mutableStateOf(false) }

    val snapSpec = remember { spring<Float>(dampingRatio = 0.80f, stiffness = 390f) }

    LaunchedEffect(containerWidthPx, containerHeightPx) {
        if (!initialized) {
            offsetX.snapTo(initialX)
            offsetY.snapTo(initialY)
            initialized = true
        } else {
            val clampedY = offsetY.value.coerceIn(minY, maxY)
            offsetY.snapTo(clampedY)
            when (hiddenEdge) {
                PipHiddenEdge.LEFT -> offsetX.snapTo(-pipWidthPx - 14f)
                PipHiddenEdge.RIGHT -> offsetX.snapTo(containerWidthPx + 14f)
                null -> offsetX.snapTo(offsetX.value.coerceIn(minX, maxX))
            }
        }
    }

    val pipShape = RoundedCornerShape(20.dp)
    val dragMinX = -pipWidthPx * 0.72f
    val dragMaxX = containerWidthPx - pipWidthPx * 0.28f

    // Floating camera preview: free-roam anywhere on screen + swipe/throw to left or right edge to hide
    val isOffScreen = offsetX.value <= -pipWidthPx || offsetX.value >= containerWidthPx
    Surface(
        shape = pipShape,
        color = CallBackdropTop,
        shadowElevation = if (isOffScreen) 0.dp else 14.dp,
        modifier = Modifier
            .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
            .size(width = pipWidthDp, height = pipHeightDp)
            .clip(pipShape)
            .pointerInput(onDoubleTap, hiddenEdge) {
                if (onDoubleTap != null && hiddenEdge == null) {
                    detectTapGestures(onDoubleTap = { onDoubleTap() })
                }
            }
            .pointerInput(minX, maxX, minY, maxY, containerWidthPx, pipWidthPx) {
                var lastTimeMs = 0L
                var smoothedVelX = 0f
                var totalHorizontalDrag = 0f

                fun finishDrag() {
                    val curX = offsetX.value
                    val curY = offsetY.value.coerceIn(minY, maxY)
                    val flungLeft = smoothedVelX < -850f &&
                        totalHorizontalDrag < -pipWidthPx * 0.22f &&
                        curX < containerWidthPx * 0.45f
                    val flungRight = smoothedVelX > 850f &&
                        totalHorizontalDrag > pipWidthPx * 0.22f &&
                        curX > containerWidthPx * 0.55f - pipWidthPx
                    val draggedPastLeft = curX < -pipWidthPx * 0.14f
                    val draggedPastRight = curX > containerWidthPx - pipWidthPx * 0.86f

                    when {
                        draggedPastLeft || flungLeft -> {
                            hiddenEdge = PipHiddenEdge.LEFT
                            scope.launch { offsetX.animateTo(-pipWidthPx - 14f, snapSpec) }
                            scope.launch { offsetY.animateTo(curY, snapSpec) }
                        }
                        draggedPastRight || flungRight -> {
                            hiddenEdge = PipHiddenEdge.RIGHT
                            scope.launch { offsetX.animateTo(containerWidthPx + 14f, snapSpec) }
                            scope.launch { offsetY.animateTo(curY, snapSpec) }
                        }
                        else -> {
                            hiddenEdge = null
                            // Stay freely wherever the user dropped it (no forced corner snapping)
                            scope.launch { offsetX.animateTo(curX.coerceIn(minX, maxX), snapSpec) }
                            scope.launch { offsetY.animateTo(curY, snapSpec) }
                        }
                    }
                }

                detectDragGestures(
                    onDragStart = {
                        lastTimeMs = 0L
                        smoothedVelX = 0f
                        totalHorizontalDrag = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val nowMs = change.uptimeMillis
                        if (lastTimeMs > 0L && nowMs > lastTimeMs) {
                            val dtSec = ((nowMs - lastTimeMs).coerceAtLeast(1L)) / 1000f
                            val instVelX = dragAmount.x / dtSec
                            smoothedVelX = smoothedVelX * 0.55f + instVelX * 0.45f
                        }
                        lastTimeMs = nowMs
                        totalHorizontalDrag += dragAmount.x
                        scope.launch {
                            offsetX.snapTo((offsetX.value + dragAmount.x).coerceIn(dragMinX, dragMaxX))
                            offsetY.snapTo((offsetY.value + dragAmount.y).coerceIn(minY, maxY))
                        }
                    },
                    onDragEnd = { finishDrag() },
                    onDragCancel = { finishDrag() }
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

    // Sleek Edge Pull-Back Arrow Pill when the floating preview is hidden on the left or right edge
    val activeHiddenEdge = hiddenEdge
    if (activeHiddenEdge != null) {
        val touchWidthDp = 48.dp
        val touchHeightDp = 68.dp
        val pillWidthDp = 30.dp
        val pillHeightDp = 62.dp
        val touchWidthPx = with(density) { touchWidthDp.toPx() }
        val touchHeightPx = with(density) { touchHeightDp.toPx() }
        val restoreDragThresholdPx = with(density) { 22.dp.toPx() }

        val arrowX = if (activeHiddenEdge == PipHiddenEdge.LEFT) {
            0
        } else {
            (containerWidthPx - touchWidthPx).roundToInt().coerceAtLeast(0)
        }
        val arrowY = (offsetY.value + (pipHeightPx - touchHeightPx) / 2f)
            .coerceIn(minY, (containerHeightPx - touchHeightPx - edgePadYPx).coerceAtLeast(minY))
            .roundToInt()

        val pillShape = if (activeHiddenEdge == PipHiddenEdge.LEFT) {
            RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
        } else {
            RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
        }

        fun restorePreview() {
            val restoreX = if (activeHiddenEdge == PipHiddenEdge.LEFT) minX else maxX
            val restoreY = offsetY.value.coerceIn(minY, maxY)
            hiddenEdge = null
            scope.launch { offsetX.animateTo(restoreX, snapSpec) }
            scope.launch { offsetY.animateTo(restoreY, snapSpec) }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(arrowX, arrowY) }
                .size(width = touchWidthDp, height = touchHeightDp)
                .pointerInput(activeHiddenEdge, minX, maxX, minY, maxY) {
                    var dragInward = 0f
                    detectDragGestures(
                        onDragStart = { dragInward = 0f },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val inwardDelta = if (activeHiddenEdge == PipHiddenEdge.LEFT) dragAmount.x else -dragAmount.x
                            dragInward += inwardDelta
                            // Also allow sliding the edge arrow smoothly up/down along the side edge
                            if (abs(dragAmount.y) > 0.5f) {
                                scope.launch {
                                    offsetY.snapTo((offsetY.value + dragAmount.y).coerceIn(minY, maxY))
                                }
                            }
                            if (dragInward >= restoreDragThresholdPx) {
                                dragInward = 0f
                                restorePreview()
                            }
                        }
                    )
                }
                .clickable(onClick = ::restorePreview)
                .semantics {
                    role = Role.Button
                    contentDescription = "Show camera preview"
                }
                .testTag("pip_edge_restore_arrow"),
            contentAlignment = if (activeHiddenEdge == PipHiddenEdge.LEFT) {
                Alignment.CenterStart
            } else {
                Alignment.CenterEnd
            }
        ) {
            Surface(
                shape = pillShape,
                color = CallHudGlass,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .size(width = pillWidthDp, height = pillHeightDp)
                    .border(
                        width = 1.2.dp,
                        color = OnlinePulseGreen.copy(alpha = 0.65f),
                        shape = pillShape
                    )
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (activeHiddenEdge == PipHiddenEdge.LEFT) {
                            Icons.Filled.ChevronRight
                        } else {
                            Icons.Filled.ChevronLeft
                        },
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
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
    isEndedError: Boolean = false,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    actionTestTag: String? = null,
    onActionClick: (() -> Unit)? = null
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
            if (actionLabel != null && onActionClick != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CallCrimsonDark)
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                        .springPressScale(pressedScale = 0.94f, onClick = onActionClick)
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                        .semantics {
                            role = Role.Button
                            contentDescription = actionLabel
                        }
                        .let { mod ->
                            if (actionTestTag != null) mod.testTag(actionTestTag) else mod
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (actionIcon != null) {
                        Icon(
                            imageVector = actionIcon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                }
            }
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


/**
 * Apple AirTag-style Precision Finding compact translucent HUD pill:
 * - Sits unobtrusively at lower opacity right in the top FPS & Time HUD section (and top of Silent Chat).
 * - Rotates smoothly along the shortest circular angle as the user turns left/right so the arrow
 *   always points directly toward the peer's live location, glowing emerald when aligned straight ahead.
 * - Automatically hides whenever the call HUD / Silent Chat hides.
 */
@Composable
private fun AirTagCompassHudPill(
    relativeAngleDegrees: Float,
    distanceText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Unwrap angle continuously so crossing 359° <-> 0° never spins the full circle backwards
    var continuousAngle by remember { mutableFloatStateOf(relativeAngleDegrees) }
    LaunchedEffect(relativeAngleDegrees) {
        val currentMod = ((continuousAngle % 360f) + 360f) % 360f
        var diff = relativeAngleDegrees - currentMod
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        continuousAngle += diff
    }
    val smoothAngle by androidx.compose.animation.core.animateFloatAsState(
        targetValue = continuousAngle,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 260f),
        label = "airtag_arrow_angle"
    )
    val isAlignedAhead = relativeAngleDegrees <= 20f || relativeAngleDegrees >= 340f
    val arrowTint = if (isAlignedAhead) OnlinePulseGreen else Color.White.copy(alpha = 0.90f)

    Surface(
        color = Color.Black.copy(alpha = 0.34f),
        shape = RoundedCornerShape(50),
        modifier = modifier
            .padding(top = 3.dp)
            .graphicsLayer { alpha = 0.78f }
            .clip(RoundedCornerShape(50))
            .border(
                width = 0.8.dp,
                color = if (isAlignedAhead) OnlinePulseGreen.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.22f),
                shape = RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .testTag("airtag_compass_hud_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Navigation,
                contentDescription = "Direction to peer: $distanceText",
                tint = arrowTint,
                modifier = Modifier
                    .size(13.dp)
                    .graphicsLayer { rotationZ = smoothAngle }
            )
            Text(
                text = distanceText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.SemiBold
                ),
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1
            )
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

