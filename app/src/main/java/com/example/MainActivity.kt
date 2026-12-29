package com.example

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import java.util.function.Consumer
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.call.ActiveCallUiState
import com.example.call.CallNotificationManager
import com.example.call.CallPhase
import com.example.call.FrontFlashStyle
import com.example.data.local.CallType
import com.example.p2p.PeerPresenceState
import com.example.ui.PulseCallViewModel
import com.example.ui.components.ConnectivityStatusBanner
import com.example.ui.components.DynamicIslandCallOverlay
import com.example.ui.components.DynamicIslandMode
import com.example.ui.components.HighRefreshRateHelper
import com.example.ui.components.InAppFloatingPipWindow
import com.example.ui.components.ModernFloatingToastHost
import com.example.ui.components.ToastNotification
import com.example.ui.screens.ActiveCallScreen
import com.example.ui.screens.AppUpdateScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DiagnosticsLogsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.RoomLobbyScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.PulseCallTheme
import com.example.update.GitHubUpdateManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val ROUTE_SPLASH = "splash"
const val ROUTE_ONBOARDING = "onboarding"
const val ROUTE_HOME = "home"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_DIAGNOSTICS = "diagnostics"
const val ROUTE_CHAT = "chat/{peerId}"
const val ROUTE_ROOM = "room"

class MainActivity : ComponentActivity() {
    private var maxRefreshRateHz by mutableFloatStateOf(60f)
    private var expandCallIntentSignal by mutableIntStateOf(0)
    private var deepLinkChatPeerId by mutableStateOf<String?>(null)
    private var isInPipMode by mutableStateOf(false)
    @Volatile
    private var keepScreenOnActive: Boolean = false
    private var screenCaptureCallbackRef: Any? = null
    private var screenRecordingCallbackRef: Consumer<Int>? = null
    private var lastScreenRecordingVisible: Boolean = false

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        enableEdgeToEdge()
        configureUniversalCutoutAndCustomStatusBar()
        maxRefreshRateHz = HighRefreshRateHelper.enableMaxRefreshRate(this)
        handleIncomingIntent(intent)

        val app = application as PulseCallApp
        setContent {
            val vm: PulseCallViewModel = viewModel(factory = PulseCallViewModel.factory(app))
            val settings by vm.settings.collectAsStateWithLifecycle()
            val activeCall by vm.activeCall.collectAsStateWithLifecycle()
            val isAdmin by vm.isAdmin.collectAsStateWithLifecycle()

            // Dynamically enable FLAG_SECURE during calls when an admin enables Privacy Shield / Secure Screen
            LaunchedEffect(isAdmin, settings.secureScreenEnabled, activeCall.isPrivacyShieldActive, activeCall.phase) {
                val shouldBlockCapture = activeCall.phase != CallPhase.IDLE &&
                    ((isAdmin && settings.secureScreenEnabled) || activeCall.isPrivacyShieldActive)
                val isCurrentlySecure = (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
                if (shouldBlockCapture && !isCurrentlySecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else if (!shouldBlockCapture && isCurrentlySecure) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // Keep screen awake ONLY while a call is active and at least one participant's camera is ON.
            // The moment no cameras are turned on (or call ends), release immediately so system timeout applies.
            LaunchedEffect(
                activeCall.phase,
                activeCall.callType,
                activeCall.isVideoEnabled,
                activeCall.hasRemoteVideo,
                activeCall.peerTelemetry.isCameraEnabled
            ) {
                val isCallActive = activeCall.phase == CallPhase.OUTGOING_RINGING ||
                    activeCall.phase == CallPhase.INCOMING_RINGING ||
                    activeCall.phase == CallPhase.CONNECTING ||
                    activeCall.phase == CallPhase.CONNECTED ||
                    activeCall.phase == CallPhase.RECONNECTING
                val isLocalCameraOn = activeCall.callType == CallType.VIDEO && activeCall.isVideoEnabled
                val isRemoteCameraOn = activeCall.hasRemoteVideo && activeCall.peerTelemetry.isCameraEnabled
                val shouldKeepScreenOn = isCallActive && (isLocalCameraOn || isRemoteCameraOn)
                applyKeepScreenOn(shouldKeepScreenOn)
            }

            PulseCallTheme(
                themeMode = settings.themeMode,
                themePreset = settings.themePreset,
                backgroundStyle = settings.backgroundStyle,
                surfaceTransparency = settings.surfaceTransparency
            ) {
                OurCallRoot(
                    viewModel = vm,
                    maxRefreshRateHz = maxRefreshRateHz,
                    expandCallIntentSignal = expandCallIntentSignal,
                    deepLinkChatPeerId = deepLinkChatPeerId,
                    onConsumeChatDeepLink = { deepLinkChatPeerId = null },
                    isInPipMode = isInPipMode,
                    onEnterPipMode = { enterCallPipMode() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(CallNotificationManager.EXTRA_OPEN_CALL, false)) {
            expandCallIntentSignal++
        }
        if (intent.getBooleanExtra(GitHubUpdateManager.EXTRA_OPEN_UPDATE, false)) {
            (application as? PulseCallApp)?.updateManager?.openUpdateScreen()
        }
        val chatPeer = intent.getStringExtra(CallNotificationManager.EXTRA_CHAT_PEER_ID)
        if (!chatPeer.isNullOrBlank()) {
            deepLinkChatPeerId = chatPeer
        }
    }

    override fun onStart() {
        super.onStart()
        registerSystemCaptureObservers()
        (application as? PulseCallApp)?.localSignaling?.onAppForegrounded()
    }

    override fun onStop() {
        (application as? PulseCallApp)?.localSignaling?.onAppBackgrounded()
        unregisterSystemCaptureObservers()
        super.onStop()
    }

    private fun registerSystemCaptureObservers() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && screenCaptureCallbackRef == null) {
            try {
                val cb = Activity.ScreenCaptureCallback {
                    (application as? PulseCallApp)
                        ?.callCoordinator
                        ?.notifyLocalSystemCapture("SYSTEM_SCREENSHOT")
                }
                registerScreenCaptureCallback(mainExecutor, cb)
                screenCaptureCallbackRef = cb
            } catch (_: Exception) {
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && screenRecordingCallbackRef == null) {
            try {
                val consumer = Consumer<Int> { state ->
                    val visible = state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE
                    if (visible != lastScreenRecordingVisible) {
                        lastScreenRecordingVisible = visible
                        (application as? PulseCallApp)
                            ?.callCoordinator
                            ?.notifyLocalSystemCapture(
                                if (visible) "SCREEN_RECORDING" else "SCREEN_RECORDING_STOPPED"
                            )
                    }
                }
                val initialState = windowManager.addScreenRecordingCallback(mainExecutor, consumer)
                screenRecordingCallbackRef = consumer
                val initiallyVisible = initialState == WindowManager.SCREEN_RECORDING_STATE_VISIBLE
                if (initiallyVisible && !lastScreenRecordingVisible) {
                    lastScreenRecordingVisible = true
                    (application as? PulseCallApp)
                        ?.callCoordinator
                        ?.notifyLocalSystemCapture("SCREEN_RECORDING")
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun unregisterSystemCaptureObservers() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            (screenCaptureCallbackRef as? Activity.ScreenCaptureCallback)?.let { cb ->
                try {
                    unregisterScreenCaptureCallback(cb)
                } catch (_: Exception) {
                }
            }
            screenCaptureCallbackRef = null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            screenRecordingCallbackRef?.let { consumer ->
                try {
                    windowManager.removeScreenRecordingCallback(consumer)
                } catch (_: Exception) {
                }
            }
            screenRecordingCallbackRef = null
            lastScreenRecordingVisible = false
        }
    }

    override fun onResume() {
        super.onResume()
        maxRefreshRateHz = HighRefreshRateHelper.enableMaxRefreshRate(this)
        hideSystemStatusBar()
        applyKeepScreenOn(keepScreenOnActive)
        (application as? PulseCallApp)?.localSignaling?.onAppForegrounded()
        (application as? PulseCallApp)?.callCoordinator?.onAppForegrounded()
        (application as? PulseCallApp)?.updateManager?.checkIfStale()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            maxRefreshRateHz = HighRefreshRateHelper.enableMaxRefreshRate(this)
            applyKeepScreenOn(keepScreenOnActive)
        }
    }

    private fun applyKeepScreenOn(keepOn: Boolean) {
        keepScreenOnActive = keepOn
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        window.decorView.keepScreenOn = keepOn
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val app = application as PulseCallApp
        val call = app.callCoordinator.callState.value
        if (call.phase == CallPhase.CONNECTED || call.phase == CallPhase.CONNECTING) {
            enterCallPipMode()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        (application as? PulseCallApp)?.callCoordinator?.setLocalPipMode(isInPictureInPictureMode)
        if (!isInPictureInPictureMode) {
            hideSystemStatusBar()
        }
    }

    fun enterCallPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(9, 16))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
            }
        }
    }

    private fun configureUniversalCutoutAndCustomStatusBar() {
        val targetCutoutMode = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            else -> null
        }
        if (targetCutoutMode != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            if (attrs.layoutInDisplayCutoutMode != targetCutoutMode) {
                attrs.layoutInDisplayCutoutMode = targetCutoutMode
                window.attributes = attrs
            }
        }
        hideSystemStatusBar()
    }

    private fun hideSystemStatusBar() {
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.statusBars())
            }
        }
    }
}

@Composable
private fun OurCallRoot(
    viewModel: PulseCallViewModel,
    maxRefreshRateHz: Float,
    expandCallIntentSignal: Int,
    deepLinkChatPeerId: String?,
    onConsumeChatDeepLink: () -> Unit,
    isInPipMode: Boolean,
    onEnterPipMode: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Instant-replace modern floating toast (never queues backlogs across clicks or after calls)
    var activeToast by remember { mutableStateOf<ToastNotification?>(null) }
    var toastDismissJob by remember { mutableStateOf<Job?>(null) }
    fun showModernToast(message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        toastDismissJob?.cancel()
        val notification = ToastNotification(message = clean)
        activeToast = notification
        toastDismissJob = scope.launch {
            delay(2200L)
            if (activeToast?.id == notification.id) {
                activeToast = null
            }
        }
    }
    fun clearModernToast() {
        toastDismissJob?.cancel()
        activeToast = null
    }

    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val friends by viewModel.friends.collectAsStateWithLifecycle()
    val callHistory by viewModel.callHistory.collectAsStateWithLifecycle()
    val latestChatByPeer by viewModel.latestChatByPeer.collectAsStateWithLifecycle()
    val unreadCounts by viewModel.unreadCounts.collectAsStateWithLifecycle()
    val typingPeers by viewModel.typingPeers.collectAsStateWithLifecycle()
    val transferProgress by viewModel.transferProgress.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val discoveredPeers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val incomingRequests by viewModel.incomingFriendRequests.collectAsStateWithLifecycle()
    val isLocalActive by viewModel.isLocalDiscoveryActive.collectAsStateWithLifecycle()
    val myPairCode by viewModel.myPairCode.collectAsStateWithLifecycle()
    val myPairQrUri by viewModel.myPairQrUri.collectAsStateWithLifecycle()
    val activeRoom by viewModel.activeRoom.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val remoteUpdateSource by viewModel.remoteUpdateSource.collectAsStateWithLifecycle()
    val activeCallRecovery by viewModel.activeCallRecovery.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val backupState by viewModel.backupState.collectAsStateWithLifecycle()
    val peerVersionPrompt by viewModel.peerNewerVersionPrompt.collectAsStateWithLifecycle()
    val inviteState by viewModel.inviteUiState.collectAsStateWithLifecycle()
    val connectivityBannerState by viewModel.connectivityBannerState.collectAsStateWithLifecycle()
    val currentLocationFix by viewModel.currentLocationFix.collectAsStateWithLifecycle()
    val isLocationProviderEnabled by viewModel.isLocationProviderEnabled.collectAsStateWithLifecycle()
    val rtdbStatus by viewModel.rtdbStatus.collectAsStateWithLifecycle()

    // Navigate automatically to RoomLobbyScreen when creating or joining a Room
    LaunchedEffect(activeRoom?.roomCode) {
        if (activeRoom != null) {
            val currentRoute = navController.currentDestination?.route
            if (currentRoute != ROUTE_ROOM) {
                navController.navigate(ROUTE_ROOM) { launchSingleTop = true }
            }
        }
    }

    // Deep-link from Chat notification directly into ChatScreen
    LaunchedEffect(deepLinkChatPeerId, profile) {
        if (!deepLinkChatPeerId.isNullOrBlank() && profile != null) {
            navController.navigate("chat/$deepLinkChatPeerId") { launchSingleTop = true }
            onConsumeChatDeepLink()
        }
    }

    // MediaProjection consent launcher for high-FPS Screen Sharing
    val screenShareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.callCoordinator.startScreenShare(result.data!!, result.resultCode)
        } else {
            showModernToast("Screen sharing permission denied")
        }
    }

    fun requestScreenShareConsent() {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mgr != null) {
            val consentIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    mgr.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                } catch (_: Exception) {
                    mgr.createScreenCaptureIntent()
                }
            } else {
                mgr.createScreenCaptureIntent()
            }
            screenShareLauncher.launch(consentIntent)
        }
    }

    // Global front-camera bright white screen flash on THIS phone when peer captures photo OR user enables front ring flash
    val localFrontFlashActive = activeCall.callType == CallType.VIDEO &&
        activeCall.isFrontCamera &&
        activeCall.localFrontFlashStyle != FrontFlashStyle.OFF &&
        activeCall.phase != CallPhase.IDLE &&
        activeCall.phase != CallPhase.ENDED
    val targetBrightnessBoost = when {
        activeCall.isScreenFlashGlowing -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
        localFrontFlashActive -> activeCall.localFrontFlashBrightness.coerceIn(0.25f, 1.0f)
        else -> null
    }
    DisposableEffect(targetBrightnessBoost != null, targetBrightnessBoost) {
        val activity = context.findActivity()
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (targetBrightnessBoost != null && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = window.attributes
            lp.screenBrightness = targetBrightnessBoost
            window.attributes = lp
        }
        onDispose {
            if (targetBrightnessBoost != null && window != null) {
                val lp = window.attributes
                lp.screenBrightness = previousBrightness
                window.attributes = lp
            }
        }
    }

    // Dynamic Island vs Full-Screen call presentation state
    var isCallInDynamicIsland by remember { mutableStateOf(false) }
    var isIslandExpandedControls by remember { mutableStateOf(false) }
    var previousPhase by remember { mutableStateOf(CallPhase.IDLE) }

    LaunchedEffect(activeCall.phase) {
        when (activeCall.phase) {
            CallPhase.IDLE -> {
                isCallInDynamicIsland = false
                isIslandExpandedControls = false
                if (previousPhase != CallPhase.IDLE) {
                    clearModernToast()
                }
            }
            CallPhase.ENDED -> {
                // Keep full screen visible briefly so remote reject / busy banner is clearly read
                isCallInDynamicIsland = false
                isIslandExpandedControls = false
                clearModernToast()
            }
            CallPhase.INCOMING_RINGING -> {
                if (previousPhase == CallPhase.IDLE) {
                    // Always pop up full-screen incoming call screen directly inside the app
                    isCallInDynamicIsland = false
                    isIslandExpandedControls = false
                }
            }
            CallPhase.OUTGOING_RINGING,
            CallPhase.CONNECTING -> {
                if (previousPhase == CallPhase.IDLE || previousPhase == CallPhase.INCOMING_RINGING) {
                    isCallInDynamicIsland = false
                    isIslandExpandedControls = false
                }
            }
            CallPhase.CONNECTED,
            CallPhase.RECONNECTING -> Unit
        }
        previousPhase = activeCall.phase
    }

    // System PiP always forces full ActiveCallScreen (which renders strictly peer-only face!)
    LaunchedEffect(isInPipMode) {
        if (isInPipMode && activeCall.phase != CallPhase.IDLE) {
            isCallInDynamicIsland = false
        }
    }

    LaunchedEffect(expandCallIntentSignal) {
        if (expandCallIntentSignal > 0 && activeCall.phase != CallPhase.IDLE) {
            isCallInDynamicIsland = false
            isIslandExpandedControls = false
        }
    }

    val callActionScope = rememberCoroutineScope()
    var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingCallNeedsCamera by remember { mutableStateOf(false) }

    val callPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val actionToRun = pendingCallAction
        val needsCamera = pendingCallNeedsCamera
        pendingCallAction = null
        pendingCallNeedsCamera = false

        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val cameraGranted = !needsCamera ||
            results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        if (!micGranted) {
            showModernToast("Microphone permission is needed to place encrypted calls.")
        } else if (!cameraGranted) {
            showModernToast("Camera permission is needed to start a video call.")
        } else if (actionToRun != null) {
            // Brief settle window lets the system permission dialog finish dismissing before
            // Camera2, AudioRecord, and foreground service camera types initialize on first grant.
            callActionScope.launch {
                delay(200L)
                actionToRun()
            }
        }
    }

    fun runWithCallPermissions(needsCamera: Boolean, action: () -> Unit) {
        val required = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (needsCamera) required.add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            required.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            required.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingCallNeedsCamera = needsCamera
            pendingCallAction = action
            callPermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            showModernToast(message)
        }
    }

    var lastVisibleCallState by remember { mutableStateOf<ActiveCallUiState?>(null) }
    val isCallPresentable = activeCall.phase != CallPhase.IDLE &&
        !(activeCall.isServerlessQrSession &&
            (activeCall.phase == CallPhase.OUTGOING_RINGING ||
                (activeCall.phase == CallPhase.CONNECTING && activeCall.generatedAnswerCode != null)))

    if (isCallPresentable) {
        lastVisibleCallState = activeCall
    }

    val shouldShowFullCallScreen = isCallPresentable && (!isCallInDynamicIsland || isInPipMode)
    val shouldShowDynamicIsland = isCallPresentable && isCallInDynamicIsland && !isInPipMode

    // Process-kill 60-second Call Rejoin prompt
    val recoverySnapshot = activeCallRecovery
    val canOfferRecoveryRejoin = recoverySnapshot != null &&
        activeCall.phase == CallPhase.IDLE &&
        (System.currentTimeMillis() - recoverySnapshot.savedAtMillis) in 0L..60_000L

    if (canOfferRecoveryRejoin && recoverySnapshot != null) {
        AlertDialog(
            onDismissRequest = { viewModel.declineRecoveredCall(recoverySnapshot) },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Rejoin call with @${recoverySnapshot.peerUsername}?") },
            text = {
                Text(
                    "Your ${if (recoverySnapshot.callType == CallType.VIDEO) "video" else "voice"} call was interrupted when OurCall closed. Rejoin now before the 60-second window expires?",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        runWithCallPermissions(needsCamera = recoverySnapshot.callType == CallType.VIDEO) {
                            viewModel.rejoinRecoveredCall(recoverySnapshot)
                        }
                    },
                    modifier = Modifier.testTag("rejoin_recovered_call_button")
                ) {
                    Text("Rejoin Call")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.declineRecoveredCall(recoverySnapshot) },
                    modifier = Modifier.testTag("decline_recovered_call_button")
                ) {
                    Text("Decline")
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = ROUTE_SPLASH,
            enterTransition = {
                slideInHorizontally(
                    initialOffsetX = { fullWidth -> fullWidth / 4 },
                    animationSpec = tween(260, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(220))
            },
            exitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { fullWidth -> -fullWidth / 8 },
                    animationSpec = tween(240, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(180))
            },
            popEnterTransition = {
                slideInHorizontally(
                    initialOffsetX = { fullWidth -> -fullWidth / 8 },
                    animationSpec = tween(240, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(200))
            },
            popExitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { fullWidth -> fullWidth / 4 },
                    animationSpec = tween(260, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(180))
            }
        ) {
            composable(
                route = ROUTE_SPLASH,
                enterTransition = { fadeIn(tween(150)) },
                exitTransition = { fadeOut(tween(220)) }
            ) {
                SplashScreen(
                    onSplashFinished = {
                        val dest = if (profile != null) ROUTE_HOME else ROUTE_ONBOARDING
                        navController.navigate(dest) {
                            popUpTo(ROUTE_SPLASH) { inclusive = true }
                        }
                    }
                )
            }

            composable(
                route = ROUTE_ONBOARDING,
                enterTransition = { fadeIn(tween(260)) },
                exitTransition = { fadeOut(tween(200)) }
            ) {
                OnboardingScreen(
                    isValidUsername = viewModel::isValidUsername,
                    onContinue = { username, onResultError ->
                        viewModel.saveUsername(
                            username = username,
                            onSaved = {
                                if (navController.currentDestination?.route == ROUTE_ONBOARDING) {
                                    navController.navigate(ROUTE_HOME) {
                                        popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onError = onResultError
                        )
                    },
                    onContinueOffline = { username ->
                        viewModel.saveUsernameOfflineFallback(username) {
                            if (navController.currentDestination?.route == ROUTE_ONBOARDING) {
                                navController.navigate(ROUTE_HOME) {
                                    popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        }
                    }
                )
            }

            composable(ROUTE_HOME) {
                var showFullScreenPrompt by remember { mutableStateOf(false) }
                val notificationPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        !CallNotificationManager.canUseFullScreenIntentCompat(context)
                    ) {
                        showFullScreenPrompt = true
                    }
                }
                LaunchedEffect(profile?.deviceId) {
                    if (profile != null) {
                        com.example.p2p.OurCallSyncService.stop(context)
                        com.example.p2p.OurCallInboxJobService.scheduleAll(context)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                            !CallNotificationManager.canUseFullScreenIntentCompat(context)
                        ) {
                            val prefs = context.getSharedPreferences("ourcall_notif_prefs", Context.MODE_PRIVATE)
                            if (!prefs.getBoolean("fsi_prompt_dismissed", false)) {
                                showFullScreenPrompt = true
                            }
                        }
                    }
                }
                if (showFullScreenPrompt && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    AlertDialog(
                        onDismissRequest = {
                            context.getSharedPreferences("ourcall_notif_prefs", Context.MODE_PRIVATE)
                                .edit().putBoolean("fsi_prompt_dismissed", true).apply()
                            showFullScreenPrompt = false
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        title = { Text("Enable Pop-Up Call Alerts") },
                        text = {
                            Text(
                                "To pop up incoming calls over your lock screen and other apps like WhatsApp, turn on Full-screen notifications for OurCall.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    context.getSharedPreferences("ourcall_notif_prefs", Context.MODE_PRIVATE)
                                        .edit().putBoolean("fsi_prompt_dismissed", true).apply()
                                    showFullScreenPrompt = false
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                                android.net.Uri.parse("package:${context.packageName}")
                                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("enable_fullscreen_call_alerts_button")
                            ) {
                                Text("Turn On")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    context.getSharedPreferences("ourcall_notif_prefs", Context.MODE_PRIVATE)
                                        .edit().putBoolean("fsi_prompt_dismissed", true).apply()
                                    showFullScreenPrompt = false
                                }
                            ) {
                                Text("Later")
                            }
                        }
                    )
                }
                HomeScreen(
                    profile = profile,
                    friends = friends,
                    callHistory = callHistory,
                    latestChatByPeer = latestChatByPeer,
                    unreadCounts = unreadCounts,
                    typingPeers = typingPeers,
                    discoveredPeers = discoveredPeers,
                    incomingFriendRequests = incomingRequests,
                    isLocalDiscoveryActive = isLocalActive,
                    myPairCode = myPairCode,
                    myPairQrUri = myPairQrUri,
                    settings = settings,
                    inviteState = inviteState,
                    rtdbStatus = rtdbStatus,
                    onRetryRtdbSync = viewModel::retryRtdbSync,
                    snackbarHostState = snackbarHostState,
                    onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                    onOpenChat = { friend -> navController.navigate("chat/${friend.friendDeviceId}") },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onVoiceCall = { friend ->
                        runWithCallPermissions(needsCamera = false) {
                            viewModel.startDirectCall(friend, CallType.AUDIO)
                        }
                    },
                    onVideoCall = { friend ->
                        runWithCallPermissions(needsCamera = true) {
                            viewModel.startDirectCall(friend, CallType.VIDEO)
                        }
                    },
                    onSendFriendRequest = viewModel::sendFriendRequest,
                    onAcceptFriendRequest = viewModel::acceptFriendRequest,
                    onRejectFriendRequest = viewModel::rejectFriendRequest,
                    onRemoveFriend = viewModel::removeFriend,
                    onRegeneratePairCode = viewModel::regeneratePairCode,
                    onPairWithCode = viewModel::pairWithCode,
                    onCreateRoom = viewModel::createRoom,
                    onJoinRoom = viewModel::joinRoom,
                    onGenerateInvite = { callType ->
                        runWithCallPermissions(needsCamera = callType == CallType.VIDEO) {
                            viewModel.generateServerlessOffer(callType)
                        }
                    },
                    onSubmitInviteCode = viewModel::processScannedOrPastedCode,
                    onAcceptScannedOffer = {
                        val needsCam = inviteState.pendingScannedOffer?.callType == CallType.VIDEO
                        runWithCallPermissions(needsCamera = needsCam) {
                            viewModel.acceptPendingInviteOffer()
                        }
                    },
                    onDismissScannedOffer = viewModel::dismissPendingInviteOffer,
                    onResetInvite = viewModel::resetInviteSession,
                    onDeleteCallRecords = viewModel::deleteCallRecords,
                    onShowMessage = { msg -> showModernToast(msg) }
                )
            }

            composable(
                route = ROUTE_CHAT,
                arguments = listOf(navArgument("peerId") { type = NavType.StringType })
            ) { entry ->
                val peerId = entry.arguments?.getString("peerId").orEmpty()
                val friend = friends.firstOrNull { it.friendDeviceId == peerId }
                if (friend != null) {
                    val messages by remember(peerId) { viewModel.observeChatMessages(peerId) }
                        .collectAsStateWithLifecycle(initialValue = emptyList())
                    val sharedMedia by remember(peerId) { viewModel.observeSharedMedia(peerId) }
                        .collectAsStateWithLifecycle(initialValue = emptyList())

                    DisposableEffect(peerId) {
                        viewModel.openChat(peerId)
                        CallNotificationManager.cancelChatNotification(context, peerId)
                        onDispose { viewModel.closeChat(peerId) }
                    }

                    val peerPresenceState = discoveredPeers[peerId]?.presenceState ?: PeerPresenceState.OFFLINE
                    ChatScreen(
                        friend = friend,
                        isOnline = peerPresenceState != PeerPresenceState.OFFLINE,
                        isPeerTyping = typingPeers.contains(peerId),
                        peerPresenceState = peerPresenceState,
                        messages = messages,
                        sharedMedia = sharedMedia,
                        transferProgress = transferProgress,
                        onBack = { navController.popBackStack() },
                        onVoiceCall = {
                            runWithCallPermissions(needsCamera = false) {
                                viewModel.startDirectCall(friend, CallType.AUDIO)
                            }
                        },
                        onVideoCall = {
                            runWithCallPermissions(needsCamera = true) {
                                viewModel.startDirectCall(friend, CallType.VIDEO)
                            }
                        },
                        onTypingChanged = { typing -> viewModel.sendTypingStatus(peerId, typing) },
                        onSendText = { text, replyId, replySender, replyPreview ->
                            viewModel.sendChatText(peerId, text, replyId, replySender, replyPreview)
                        },
                        onSendMedia = { file, type, mime, caption, viewOnce, duration, viewOnceTimer ->
                            viewModel.sendChatMedia(
                                peerDeviceId = peerId,
                                file = file,
                                messageType = type,
                                mimeType = mime,
                                caption = caption,
                                isViewOnce = viewOnce,
                                durationSeconds = duration,
                                viewOnceDurationSeconds = viewOnceTimer
                            )
                        },
                        onCancelTransfer = viewModel::cancelMediaTransfer,
                        onConsumeViewOnce = viewModel::consumeViewOnce,
                        onConsumeOneClickFile = viewModel::consumeOneClickFile,
                        onDeleteMessages = viewModel::deleteChatMessages,
                        onOpenThemeSettings = { navController.navigate(ROUTE_SETTINGS) },
                        currentLocationFix = currentLocationFix,
                        isLocationProviderEnabled = isLocationProviderEnabled,
                        onAcquireLocationPreview = viewModel::acquireLocationPreview,
                        onReleaseLocationPreview = viewModel::releaseLocationPreview,
                        onRefreshLocationFix = viewModel::refreshLocationFix,
                        onSendCurrentLocation = { lat, lng, acc, caption ->
                            viewModel.sendCurrentLocation(peerId, lat, lng, acc, caption)
                        },
                        onStartLiveLocation = { durationMins, lat, lng, acc, caption ->
                            viewModel.startLiveLocationShare(peerId, durationMins, lat, lng, acc, caption)
                        },
                        onStopLiveLocation = viewModel::stopLiveLocationShare,
                        backupState = backupState,
                        onInspectBackupZip = viewModel::inspectBackupZip,
                        onStartPeerChatBackup = { password, lockToDevice ->
                            viewModel.startPeerChatBackup(friend, password, lockToDevice)
                        },
                        onStartPeerChatRestore = { uri, password ->
                            viewModel.startPeerChatRestore(friend, uri, password)
                        },
                        onCancelBackupOperation = viewModel::cancelBackupOperation,
                        onResetBackupState = viewModel::resetBackupState,
                        onOpenBackupFolder = { viewModel.openBackupFolder(context) },
                        onShareBackupZip = { uri, name -> viewModel.shareBackupZip(context, uri, name) },
                        myDeviceId = profile?.deviceId.orEmpty(),
                        onToggleReaction = { msgId, emoji -> viewModel.toggleMessageReaction(peerId, msgId, emoji) },
                        onShowMessage = { msg -> showModernToast(msg) }
                    )
                } else {
                    LaunchedEffect(peerId) { navController.popBackStack() }
                }
            }

            composable(ROUTE_ROOM) {
                val room = activeRoom
                if (room != null) {
                    RoomLobbyScreen(
                        room = room,
                        myDeviceId = profile?.deviceId.orEmpty(),
                        onVoiceCallParticipant = { friend ->
                            runWithCallPermissions(needsCamera = false) {
                                viewModel.startDirectCall(friend, CallType.AUDIO)
                            }
                        },
                        onVideoCallParticipant = { friend ->
                            runWithCallPermissions(needsCamera = true) {
                                viewModel.startDirectCall(friend, CallType.VIDEO)
                            }
                        },
                        onLeaveRoom = {
                            viewModel.leaveRoom()
                            navController.popBackStack()
                        },
                        onShowMessage = { msg -> showModernToast(msg) }
                    )
                } else {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                }
            }

            composable(ROUTE_SETTINGS) {
                SettingsScreen(
                    profile = profile,
                    friendsCount = friends.size,
                    callsCount = callHistory.size,
                    maxRefreshRateHz = maxRefreshRateHz,
                    settings = settings,
                    isAdmin = isAdmin,
                    onBack = { navController.popBackStack() },
                    onPublicDiscoverableChanged = viewModel::setPublicDiscoverable,
                    onSecureScreenChanged = viewModel::setSecureScreenEnabled,
                    onSaveChatMediaToGalleryChanged = viewModel::setSaveChatMediaToGallery,
                    onNoiseSuppressionChanged = viewModel::setNoiseSuppressionEnabled,
                    onCameraResolutionChanged = viewModel::setCameraResolution,
                    onCameraFpsChanged = viewModel::setCameraFps,
                    onScreenShareResolutionChanged = viewModel::setScreenShareResolution,
                    onScreenShareFpsChanged = viewModel::setScreenShareFps,
                    onAdaptiveBitrateChanged = viewModel::setAdaptiveBitrateEnabled,
                    onThemeModeChanged = viewModel::setThemeMode,
                    onThemePresetChanged = viewModel::setThemePreset,
                    onBackgroundStyleChanged = viewModel::setBackgroundStyle,
                    onSurfaceTransparencyChanged = viewModel::setSurfaceTransparency,
                    updateState = updateState,
                    remoteUpdateSource = remoteUpdateSource,
                    onUpdateGlobalSource = viewModel::setGlobalUpdateSource,
                    onGithubRepoSlugChanged = viewModel::setGithubRepoSlug,
                    onAutoCheckUpdatesChanged = viewModel::setAutoCheckUpdates,
                    onCheckUpdatesNow = viewModel::checkForUpdatesNow,
                    onOpenUpdateScreen = viewModel::openUpdateScreen,
                    onOpenDiagnostics = { navController.navigate(ROUTE_DIAGNOSTICS) },
                    onProfilePhotoSelected = { uri -> viewModel.updateMyProfileAvatar(context, uri) },
                    onProfilePhotoBitmapSelected = { bitmap -> viewModel.updateMyProfileAvatarBitmap(context, bitmap) },
                    onRemoveProfilePhoto = { viewModel.removeMyProfileAvatar(context) },
                    backupState = backupState,
                    onInspectBackupZip = viewModel::inspectBackupZip,
                    onStartEncryptedBackup = viewModel::startEncryptedBackup,
                    onStartEncryptedRestore = viewModel::startEncryptedRestore,
                    onCancelBackupOperation = viewModel::cancelBackupOperation,
                    onResetBackupState = viewModel::resetBackupState,
                    onOpenBackupFolder = { viewModel.openBackupFolder(context) },
                    onShareBackupZip = { uri, name -> viewModel.shareBackupZip(context, uri, name) },
                    onTriggerRecoveryScan = viewModel::triggerRecoveryScan,
                    rtdbStatus = rtdbStatus,
                    onRetryRtdbSync = viewModel::retryRtdbSync,
                    onDeleteAllMessages = { viewModel.deleteAllMessages(context) },
                    onLogout = {
                        viewModel.logout(context) {
                            navController.navigate(ROUTE_ONBOARDING) {
                                popUpTo(0) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                    onDeleteAccount = {
                        viewModel.deleteAccount(context) {
                            navController.navigate(ROUTE_ONBOARDING) {
                                popUpTo(0) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }

            composable(ROUTE_DIAGNOSTICS) {
                DiagnosticsLogsScreen(
                    onBack = { navController.popBackStack() },
                    onShowMessage = { msg -> showModernToast(msg) }
                )
            }
        }

        // Full-screen Active / Incoming Call Overlay (and Strict System PiP Surface)
        AnimatedVisibility(
            visible = shouldShowFullCallScreen,
            enter = fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.94f, animationSpec = tween(260, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(200, easing = FastOutSlowInEasing)) +
                scaleOut(targetScale = 0.94f, animationSpec = tween(220, easing = FastOutSlowInEasing))
        ) {
            val renderedCall = if (isCallPresentable) activeCall else (lastVisibleCallState ?: activeCall)
            val callPeerId = renderedCall.peerDeviceId
            val callChatMessages by remember(callPeerId) {
                if (callPeerId.isNotBlank()) viewModel.observeChatMessages(callPeerId)
                else kotlinx.coroutines.flow.flowOf(emptyList())
            }.collectAsStateWithLifecycle(initialValue = emptyList())

            ActiveCallScreen(
                callState = renderedCall,
                eglBase = viewModel.callCoordinator.eglBase,
                isInPipMode = isInPipMode,
                isAdmin = isAdmin,
                onAddLocalCameraSink = viewModel.callCoordinator::addLocalCameraSink,
                onRemoveLocalCameraSink = viewModel.callCoordinator::removeLocalCameraSink,
                onAddRemoteCameraSink = viewModel.callCoordinator::addRemoteCameraSink,
                onRemoveRemoteCameraSink = viewModel.callCoordinator::removeRemoteCameraSink,
                onAddRemoteScreenSink = viewModel.callCoordinator::addRemoteScreenSink,
                onRemoveRemoteScreenSink = viewModel.callCoordinator::removeRemoteScreenSink,
                onAcceptIncoming = {
                    runWithCallPermissions(needsCamera = renderedCall.callType == CallType.VIDEO) {
                        viewModel.callCoordinator.acceptIncomingLanCall()
                    }
                },
                onDeclineIncoming = viewModel.callCoordinator::declineIncomingCall,
                onToggleMute = viewModel.callCoordinator::toggleMute,
                onToggleVideo = viewModel.callCoordinator::toggleVideo,
                onSwitchCamera = viewModel.callCoordinator::switchCamera,
                onSelectFaceFilter = viewModel.callCoordinator::setFaceFilter,
                onSelectVoiceFilter = viewModel.callCoordinator::setVoiceFilter,
                onSelectAudioEndpoint = viewModel.callCoordinator::selectAudioEndpoint,
                onCallAudioVolumeChange = viewModel.callCoordinator::setCallAudioVolume,
                onScreenShareAudioVolumeChange = viewModel.callCoordinator::setScreenShareAudioVolume,
                onRequestScreenShare = { requestScreenShareConsent() },
                onStopScreenShare = viewModel.callCoordinator::stopScreenShare,
                onTakeRemoteScreenshot = { modeOverride, onDone ->
                    viewModel.callCoordinator.captureRemoteCameraScreenshot(
                        modeOverride = modeOverride,
                        onCompleted = onDone
                    )
                },
                onToggleScreenshotFlash = viewModel.callCoordinator::toggleScreenshotFlash,
                onUpdateCameraQuality = viewModel.callCoordinator::updateCameraQuality,
                onUpdateScreenShareQuality = viewModel.callCoordinator::updateScreenShareQuality,
                onRemoteFlipCamera = viewModel.callCoordinator::sendRemoteFlipCamera,
                onRemoteToggleCameraPower = viewModel.callCoordinator::sendRemoteToggleCameraPower,
                onRemoteToggleMic = viewModel.callCoordinator::sendRemoteToggleMic,
                onRemoteToggleBackFlash = viewModel.callCoordinator::sendRemoteSetBackFlash,
                onToggleLocalBackTorch = viewModel.callCoordinator::toggleLocalBackTorch,
                onSetLocalFrontFlash = { style, widthDp, brightness ->
                    viewModel.callCoordinator.setLocalFrontFlash(style, widthDp, brightness)
                },
                onRemoteSetFrontFlash = { style, widthDp, brightness ->
                    viewModel.callCoordinator.sendRemoteSetFrontFlash(style, widthDp, brightness)
                },
                onTogglePrivacyShield = viewModel.callCoordinator::togglePrivacyShield,
                onSelectScreenshotCaptureMode = viewModel.callCoordinator::setScreenshotCaptureMode,
                onEnterPipMode = onEnterPipMode,
                onShareInCallMedia = viewModel.callCoordinator::shareInCallMedia,
                onShareInCallText = viewModel.callCoordinator::shareInCallText,
                onAcceptFileOffer = viewModel.callCoordinator::acceptPendingFileOffer,
                onDeclineFileOffer = viewModel.callCoordinator::declinePendingFileOffer,
                onCancelInCallTransfer = viewModel.callCoordinator::cancelInCallTransfer,
                onDismissInCallPopup = viewModel.callCoordinator::dismissInCallPopup,
                onSaveInCallPopup = { viewModel.callCoordinator.saveInCallPopupToGallery() },
                onOpenOneClickInCallPopupFile = {
                    viewModel.callCoordinator.openAndExpireInCallOneClickFile(context)
                },
                chatMessages = callChatMessages,
                isPeerTyping = callPeerId.isNotBlank() && typingPeers.contains(callPeerId),
                onToggleSilentMode = viewModel.callCoordinator::toggleSilentMode,
                onSendSilentChatText = { text ->
                    viewModel.callCoordinator.sendSilentChatMessage(text)
                },
                onSilentTypingChanged = { isTyping ->
                    if (callPeerId.isNotBlank()) {
                        viewModel.sendTypingStatus(callPeerId, isTyping)
                    }
                },
                onMarkSilentChatRead = {
                    if (callPeerId.isNotBlank()) {
                        viewModel.markPeerMessagesRead(callPeerId)
                        CallNotificationManager.cancelChatNotification(context, callPeerId)
                    }
                },
                currentLocationFix = currentLocationFix,
                isLocationProviderEnabled = isLocationProviderEnabled,
                onAcquireLocationPreview = viewModel::acquireLocationPreview,
                onReleaseLocationPreview = viewModel::releaseLocationPreview,
                onRefreshLocationFix = viewModel::refreshLocationFix,
                onSendCurrentLocation = { lat, lng, acc, caption ->
                    if (callPeerId.isNotBlank()) {
                        viewModel.sendCurrentLocation(callPeerId, lat, lng, acc, caption)
                    }
                },
                onStartLiveLocation = { durationMins, lat, lng, acc, caption ->
                    if (callPeerId.isNotBlank()) {
                        viewModel.startLiveLocationShare(callPeerId, durationMins, lat, lng, acc, caption)
                    }
                },
                onStopLiveLocation = viewModel::stopLiveLocationShare,
                onMinimize = {
                    isCallInDynamicIsland = true
                    isIslandExpandedControls = false
                },
                onEndCall = viewModel.callCoordinator::endActiveCall,
                onDismissCallEnded = viewModel.callCoordinator::dismissCallEnded
            )
        }

        // Universal Cutout-Aware Dynamic Island Overlay
        AnimatedVisibility(
            visible = shouldShowDynamicIsland,
            enter = fadeIn(tween(180)) + scaleIn(
                initialScale = 0.72f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f)
            ),
            exit = fadeOut(tween(150)) + scaleOut(
                targetScale = 0.72f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = tween(160)
            ),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            val renderedCall = if (isCallPresentable) activeCall else (lastVisibleCallState ?: activeCall)
            val islandMode = when {
                renderedCall.phase == CallPhase.INCOMING_RINGING -> DynamicIslandMode.INCOMING
                isIslandExpandedControls -> DynamicIslandMode.ONGOING_EXPANDED
                else -> DynamicIslandMode.ONGOING_COMPACT
            }
            DynamicIslandCallOverlay(
                callState = renderedCall,
                mode = islandMode,
                onToggleCompactExpanded = { isIslandExpandedControls = !isIslandExpandedControls },
                onExpandFullScreen = {
                    isCallInDynamicIsland = false
                    isIslandExpandedControls = false
                },
                onAcceptIncoming = {
                    runWithCallPermissions(needsCamera = renderedCall.callType == CallType.VIDEO) {
                        viewModel.callCoordinator.acceptIncomingLanCall()
                    }
                },
                onDeclineIncoming = viewModel.callCoordinator::declineIncomingCall,
                onToggleMute = viewModel.callCoordinator::toggleMute,
                onToggleSpeaker = viewModel.callCoordinator::toggleSpeaker,
                onEndCall = viewModel.callCoordinator::endActiveCall
            )
        }

        // Draggable In-App Floating Video PiP Window when minimized inside the app during a video call
        val pipCallState = if (isCallPresentable) activeCall else (lastVisibleCallState ?: activeCall)
        val shouldShowInAppPip = shouldShowDynamicIsland &&
            pipCallState.phase != CallPhase.INCOMING_RINGING &&
            (pipCallState.callType == CallType.VIDEO || pipCallState.hasRemoteVideo || pipCallState.hasRemoteScreenVideo)
        AnimatedVisibility(
            visible = shouldShowInAppPip,
            enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.85f, animationSpec = tween(220)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.85f, animationSpec = tween(160))
        ) {
            InAppFloatingPipWindow(
                callState = pipCallState,
                eglBase = viewModel.callCoordinator.eglBase,
                onAddRemoteCameraSink = viewModel.callCoordinator::addRemoteCameraSink,
                onRemoveRemoteCameraSink = viewModel.callCoordinator::removeRemoteCameraSink,
                onAddRemoteScreenSink = viewModel.callCoordinator::addRemoteScreenSink,
                onRemoveRemoteScreenSink = viewModel.callCoordinator::removeRemoteScreenSink,
                onExpandCall = {
                    isCallInDynamicIsland = false
                    isIslandExpandedControls = false
                },
                onToggleMute = viewModel.callCoordinator::toggleMute,
                onEndCall = viewModel.callCoordinator::endActiveCall
            )
        }

        // Automatic GitHub Update Available Screen Overlay (never interrupts active calls or PiP)
        val detectedRelease = updateState.availableUpdate
        val showUpdateOverlay = updateState.shouldPromptScreen &&
            detectedRelease != null &&
            activeCall.phase == CallPhase.IDLE &&
            !isInPipMode &&
            profile != null

        AnimatedVisibility(
            visible = showUpdateOverlay,
            enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(240)),
            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.96f, animationSpec = tween(180))
        ) {
            if (detectedRelease != null) {
                AppUpdateScreen(
                    release = detectedRelease,
                    updateState = updateState,
                    onStartInAppDownload = {
                        viewModel.startInAppUpdateDownload(detectedRelease)
                    },
                    onCancelDownload = viewModel::cancelInAppUpdateDownload,
                    onInstallUpdate = {
                        viewModel.installDownloadedUpdate(context)
                    },
                    onOpenGitHubReleasePage = {
                        viewModel.launchExternalGitHubUpdate(context, detectedRelease)
                    },
                    onRemindLater = viewModel::dismissUpdatePrompt,
                    onSkipVersion = viewModel::skipAvailableUpdate
                )
            }
        }

        // Peer-detected Newer Version Prompt (when another peer runs a newer OurCall release)
        val peerNotice = peerVersionPrompt
        if (peerNotice != null && !isInPipMode && profile != null) {
            AlertDialog(
                onDismissRequest = viewModel::dismissPeerVersionPrompt,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                title = {
                    Text(
                        text = "Newer Version Available",
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                text = {
                    Text(
                        "@${peerNotice.peerUsername} has the latest version of OurCall (v${peerNotice.peerVersion}). You are currently on v${BuildConfig.VERSION_NAME}. Download the update inside OurCall now?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.acceptPeerVersionUpdate() },
                        modifier = Modifier.testTag("accept_peer_update_button")
                    ) {
                        Text("Download Update")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = viewModel::dismissPeerVersionPrompt,
                        modifier = Modifier.testTag("dismiss_peer_update_button")
                    ) {
                        Text("Not Now")
                    }
                }
            )
        }
        // Top Internet Connectivity Notice across all main screens (Friends, Chats, Calls, Settings)
        if (!shouldShowFullCallScreen && !isInPipMode && profile != null) {
            ConnectivityStatusBanner(
                state = connectivityBannerState,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }

        // Modern Dark Glassmorphic Floating Toast Overlay (bottom above controls during active calls, top elsewhere)
        if (!isInPipMode) {
            ModernFloatingToastHost(
                toast = activeToast,
                onDismiss = { clearModernToast() },
                anchorBottom = shouldShowFullCallScreen,
                modifier = Modifier.align(
                    if (shouldShowFullCallScreen) Alignment.BottomCenter else Alignment.TopCenter
                )
            )
        }

        // Topmost solid pure-white full-screen flash glow (100% brightness) on THIS phone while
        // the remote peer captures our front-camera photo — stays brightly lit until photo is taken!
        AnimatedVisibility(
            visible = activeCall.isScreenFlashGlowing,
            enter = fadeIn(tween(25)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .testTag("front_camera_screen_flash_overlay")
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
