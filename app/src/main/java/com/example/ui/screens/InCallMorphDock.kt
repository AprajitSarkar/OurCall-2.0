package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.call.ActiveCallUiState
import com.example.call.AudioEndpointType
import com.example.call.InCallMediaKind
import com.example.data.local.CallType
import com.example.data.local.ScreenshotCaptureMode
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class DockMorphMode {
    NONE,
    VOLUME,
    SCREENSHOT,
    SHARE,
    VIDEO,
    MIC
}

private enum class WaveDirection {
    LEFT_TO_RIGHT,
    RIGHT_TO_LEFT,
    CENTER_LEFT,
    CENTER_RIGHT
}

/**
 * Fixed-footprint glassmorphic bottom dock that morphs smoothly into inline quick controls
 * when any primary button is long-pressed (Volume slider, Screenshot mode+flash split, Share
 * media/text icons, Video/Peer camera controls, and Mic/Peer mic controls) without ever
 * changing its width or height.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MorphingCallDock(
    callState: ActiveCallUiState,
    morphMode: DockMorphMode,
    onMorphModeChange: (DockMorphMode) -> Unit,
    canCaptureScreenshot: Boolean,
    screenshotCapturing: Boolean,
    isVideoCall: Boolean,
    onToggleVideo: () -> Unit,
    onOpenShareSheet: () -> Unit,
    onLaunchQuickShareMedia: (InCallMediaKind) -> Unit,
    onOpenTextShareDialog: () -> Unit,
    onToggleMute: () -> Unit,
    onRemoteToggleMic: () -> Unit,
    onOpenAudioSheet: () -> Unit,
    onSetCallAudioVolume: (Float) -> Unit,
    onCaptureScreenshot: (ScreenshotCaptureMode?) -> Unit,
    onToggleScreenshotFlash: () -> Unit,
    onRemoteFlipCamera: () -> Unit,
    onRemoteToggleCameraPower: () -> Unit,
    onRemoteToggleBackFlash: (Boolean) -> Unit,
    onOpenPeerFlashControls: () -> Unit = {},
    onEndCall: () -> Unit,
    onDockVerticalDragDelta: (Float) -> Unit,
    onDockVerticalDragEnd: () -> Unit,
    onUserActivity: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var interactionTick by remember { mutableIntStateOf(0) }

    // Auto-revert timer: 2s for Volume slider, 3s for all other long-press morph menus
    LaunchedEffect(morphMode, interactionTick) {
        if (morphMode != DockMorphMode.NONE) {
            val timeoutMs = if (morphMode == DockMorphMode.VOLUME) 2_000L else 3_000L
            delay(timeoutMs)
            onMorphModeChange(DockMorphMode.NONE)
        }
    }

    val audioIcon = when (callState.audioRoute.activeEndpoint?.type) {
        AudioEndpointType.BLUETOOTH -> Icons.Filled.BluetoothAudio
        AudioEndpointType.WIRED_HEADSET -> Icons.Filled.Headset
        AudioEndpointType.USB_HEADSET -> Icons.Filled.Usb
        AudioEndpointType.SPEAKER -> Icons.Filled.VolumeUp
        else -> Icons.Filled.PhoneInTalk
    }

    val hasVideoButton = callState.callType == CallType.VIDEO
    val hasScreenshotButton = isVideoCall
    val primaryButtonCount = 3 + (if (hasVideoButton) 1 else 0) + (if (hasScreenshotButton) 1 else 0)
    val idealDockWidth = (24 + primaryButtonCount * 48 + 50 + primaryButtonCount * 9).dp
    val fixedDockHeight = 70.dp

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val fixedDockWidth = minOf(idealDockWidth, maxWidth)

        Surface(
            color = Color(0xBD0D141F),
            shape = RoundedCornerShape(34.dp),
            modifier = Modifier
                .size(width = fixedDockWidth, height = fixedDockHeight)
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(34.dp)
                )
                .testTag("call_morphing_dock")
        ) {
            AnimatedContent(
                targetState = morphMode,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    (fadeIn(tween(150)) togetherWith fadeOut(tween(100)))
                        .using(SizeTransform(clip = true) { _, _ -> snap() })
                },
                label = "dock_morph_content"
            ) { activeMode ->
                when (activeMode) {
                    DockMorphMode.NONE -> {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        if (callState.callType == CallType.VIDEO) {
                            DockPrimaryActionButton(
                                icon = if (callState.isVideoEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                contentDescription = "Toggle camera (long-press for camera controls)",
                                active = !callState.isVideoEnabled,
                                activeContainer = Color.White,
                                activeContent = Color.Black,
                                testTag = "call_video_button",
                                onClick = {
                                    onUserActivity()
                                    onToggleVideo()
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onUserActivity()
                                    interactionTick++
                                    onMorphModeChange(DockMorphMode.VIDEO)
                                }
                            )
                        }

                        DockPrimaryActionButton(
                            icon = Icons.Filled.AttachFile,
                            contentDescription = "Share media or text in call (long-press for quick icons)",
                            active = false,
                            testTag = "call_share_media_button",
                            onClick = {
                                onUserActivity()
                                onOpenShareSheet()
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onUserActivity()
                                interactionTick++
                                onMorphModeChange(DockMorphMode.SHARE)
                            }
                        )

                        DockPrimaryActionButton(
                            icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = "Toggle microphone (long-press for peer mic)",
                            active = callState.isMuted,
                            activeContainer = Color.White,
                            activeContent = Color.Black,
                            testTag = "call_mute_button",
                            onClick = {
                                onUserActivity()
                                onToggleMute()
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onUserActivity()
                                interactionTick++
                                onMorphModeChange(DockMorphMode.MIC)
                            }
                        )

                        DockPrimaryActionButton(
                            icon = audioIcon,
                            contentDescription = "Audio output and mixer (long-press for quick volume bar)",
                            active = callState.audioRoute.isSpeakerOn || callState.audioRoute.activeEndpoint?.type == AudioEndpointType.BLUETOOTH,
                            activeContainer = Color.White,
                            activeContent = Color.Black,
                            testTag = "call_audio_route_button",
                            onClick = {
                                onUserActivity()
                                onOpenAudioSheet()
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onUserActivity()
                                interactionTick++
                                onMorphModeChange(DockMorphMode.VOLUME)
                            }
                        )

                        if (isVideoCall) {
                            DockPrimaryActionButton(
                                icon = if (callState.screenshotCaptureMode == ScreenshotCaptureMode.REMOTE_CAMERA_HD) {
                                    Icons.Filled.PhotoCamera
                                } else {
                                    Icons.Filled.ScreenshotMonitor
                                },
                                contentDescription = "Capture screenshot (long-press for mode and flash)",
                                active = screenshotCapturing || callState.screenshotFlashEnabled,
                                activeContainer = if (screenshotCapturing) OnlinePulseGreen else Color(0x33F59E0B),
                                activeContent = if (screenshotCapturing) Color.Black else Color(0xFFFBBF24),
                                testTag = "call_screenshot_button",
                                onClick = {
                                    onUserActivity()
                                    if (canCaptureScreenshot && !screenshotCapturing) {
                                        onCaptureScreenshot(null)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onUserActivity()
                                    interactionTick++
                                    onMorphModeChange(DockMorphMode.SCREENSHOT)
                                }
                            )
                        }

                        // Hang up
                        Surface(
                            onClick = onEndCall,
                            shape = CircleShape,
                            color = CallCrimsonDark,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("call_hangup_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.CallEnd,
                                    contentDescription = "End call",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                DockMorphMode.VOLUME -> {
                    VolumeMorphBar(
                        volume = callState.callAudioVolume,
                        onVolumeChange = { next ->
                            interactionTick++
                            onUserActivity()
                            onSetCallAudioVolume(next)
                        },
                        onToggleMuteVolume = {
                            interactionTick++
                            onUserActivity()
                            onSetCallAudioVolume(if (callState.callAudioVolume > 0.02f) 0f else 1.0f)
                        }
                    )
                }

                DockMorphMode.SCREENSHOT -> {
                    ScreenshotMorphBar(
                        activeMode = callState.screenshotCaptureMode,
                        flashEnabled = callState.screenshotFlashEnabled,
                        onSelectAndCapture = { chosenMode ->
                            onUserActivity()
                            onMorphModeChange(DockMorphMode.NONE)
                            onCaptureScreenshot(chosenMode)
                        },
                        onToggleFlashOnly = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            interactionTick++
                            onUserActivity()
                            onToggleScreenshotFlash()
                        }
                    )
                }

                DockMorphMode.SHARE -> {
                    ShareMorphBar(
                        onPickMedia = { kind ->
                            onUserActivity()
                            onMorphModeChange(DockMorphMode.NONE)
                            onLaunchQuickShareMedia(kind)
                        },
                        onOpenText = {
                            onUserActivity()
                            onMorphModeChange(DockMorphMode.NONE)
                            onOpenTextShareDialog()
                        }
                    )
                }

                DockMorphMode.VIDEO -> {
                    val peerFlashActive = if (callState.peerTelemetry.isFrontCamera) {
                        callState.peerTelemetry.frontFlashStyle != com.example.call.FrontFlashStyle.OFF
                    } else {
                        callState.peerTelemetry.isTorchEnabled
                    }
                    VideoControlsMorphBar(
                        isLocalCamOn = callState.isVideoEnabled,
                        isPeerCamOn = callState.peerTelemetry.isCameraEnabled,
                        isPeerBackCamera = !callState.peerTelemetry.isFrontCamera,
                        isPeerTorchOn = peerFlashActive,
                        onToggleLocalCam = {
                            interactionTick++
                            onUserActivity()
                            onToggleVideo()
                            onMorphModeChange(DockMorphMode.NONE)
                        },
                        onFlipPeerCam = {
                            interactionTick++
                            onUserActivity()
                            onRemoteFlipCamera()
                            onMorphModeChange(DockMorphMode.NONE)
                        },
                        onTogglePeerCam = {
                            interactionTick++
                            onUserActivity()
                            onRemoteToggleCameraPower()
                            onMorphModeChange(DockMorphMode.NONE)
                        },
                        onTogglePeerFlash = {
                            interactionTick++
                            onUserActivity()
                            if (!callState.peerTelemetry.isFrontCamera) {
                                onRemoteToggleBackFlash(!callState.peerTelemetry.isTorchEnabled)
                            } else {
                                onMorphModeChange(DockMorphMode.NONE)
                                onOpenPeerFlashControls()
                            }
                        }
                    )
                }

                DockMorphMode.MIC -> {
                    MicControlsMorphBar(
                        isLocalMuted = callState.isMuted,
                        isPeerMuted = callState.peerTelemetry.isMicMuted,
                        onToggleLocalMic = {
                            onUserActivity()
                            onToggleMute()
                            onMorphModeChange(DockMorphMode.NONE)
                        },
                        onTogglePeerMic = {
                            onUserActivity()
                            onRemoteToggleMic()
                            onMorphModeChange(DockMorphMode.NONE)
                        }
                    )
                }
            }
        }
    }
}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockPrimaryActionButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    activeContainer: Color = Color.White,
    activeContent: Color = Color.Black,
    testTag: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val bg = if (active) activeContainer else Color.White.copy(alpha = 0.14f)
    val fg = if (active) activeContent else Color.White
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(bg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun WaveEntranceItem(
    delayMs: Long,
    direction: WaveDirection,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (delayMs > 0L) delay(delayMs)
        revealed = true
    }
    val progress by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.76f,
            stiffness = 580f
        ),
        label = "wave_item_progress"
    )
    val startOffsetX = when (direction) {
        WaveDirection.LEFT_TO_RIGHT -> -28f
        WaveDirection.RIGHT_TO_LEFT -> 28f
        WaveDirection.CENTER_LEFT -> 30f
        WaveDirection.CENTER_RIGHT -> -30f
    }
    Box(
        modifier = modifier.graphicsLayer {
            val inv = 1f - progress
            translationX = startOffsetX * inv
            scaleX = 0.86f + (0.14f * progress)
            scaleY = 0.86f + (0.14f * progress)
            alpha = progress.coerceIn(0f, 1f)
        },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun VolumeMorphBar(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onToggleMuteVolume: () -> Unit
) {
    val pct = (volume * 100).roundToInt()
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .testTag("dock_morph_volume_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        WaveEntranceItem(delayMs = 45L, direction = WaveDirection.RIGHT_TO_LEFT) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable(onClick = onToggleMuteVolume)
                    .testTag("dock_volume_mute_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (pct == 0) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                    contentDescription = "Mute or unmute call volume",
                    tint = if (pct == 0) CallCrimsonDark else OnlinePulseGreen,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        WaveEntranceItem(
            delayMs = 20L,
            direction = WaveDirection.RIGHT_TO_LEFT,
            modifier = Modifier.weight(1f)
        ) {
            Slider(
                value = volume.coerceIn(0f, 1.5f),
                onValueChange = onVolumeChange,
                valueRange = 0f..1.5f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = OnlinePulseGreen,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dock_morph_volume_slider")
            )
        }
        WaveEntranceItem(delayMs = 0L, direction = WaveDirection.RIGHT_TO_LEFT) {
            Text(
                text = "${pct}%",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                modifier = Modifier.width(42.dp)
            )
        }
    }
}

@Composable
private fun ScreenshotMorphBar(
    activeMode: ScreenshotCaptureMode,
    flashEnabled: Boolean,
    onSelectAndCapture: (ScreenshotCaptureMode) -> Unit,
    onToggleFlashOnly: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .testTag("dock_morph_screenshot_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 50% Video Call Screenshot mode
        WaveEntranceItem(
            delayMs = 56L,
            direction = WaveDirection.RIGHT_TO_LEFT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val isSelected = activeMode == ScreenshotCaptureMode.VIDEO_STREAM
            Surface(
                onClick = { onSelectAndCapture(ScreenshotCaptureMode.VIDEO_STREAM) },
                shape = RoundedCornerShape(24.dp),
                color = if (isSelected) OnlinePulseGreen.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.11f),
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = if (isSelected) 1.2.dp else 0.7.dp,
                        color = if (isSelected) OnlinePulseGreen else Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(24.dp)
                    )
                    .testTag("dock_screenshot_video_mode_btn")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.ScreenshotMonitor,
                        contentDescription = "Video screenshot",
                        tint = if (isSelected) OnlinePulseGreen else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Video",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 50% Camera Photo (Full Sensor HD) mode
        WaveEntranceItem(
            delayMs = 28L,
            direction = WaveDirection.RIGHT_TO_LEFT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val isSelected = activeMode == ScreenshotCaptureMode.REMOTE_CAMERA_HD
            Surface(
                onClick = { onSelectAndCapture(ScreenshotCaptureMode.REMOTE_CAMERA_HD) },
                shape = RoundedCornerShape(24.dp),
                color = if (isSelected) OnlinePulseGreen.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.11f),
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = if (isSelected) 1.2.dp else 0.7.dp,
                        color = if (isSelected) OnlinePulseGreen else Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(24.dp)
                    )
                    .testTag("dock_screenshot_camera_mode_btn")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoCamera,
                        contentDescription = "Camera photo",
                        tint = if (isSelected) OnlinePulseGreen else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Camera",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Dedicated 3rd Flash Toggle button (ONLY toggles Camera Photo Flash ON/OFF — never triggers capture)
        WaveEntranceItem(
            delayMs = 0L,
            direction = WaveDirection.RIGHT_TO_LEFT,
            modifier = Modifier.fillMaxHeight()
        ) {
            Surface(
                onClick = onToggleFlashOnly,
                shape = CircleShape,
                color = if (flashEnabled) Color(0xFFF59E0B) else Color.White.copy(alpha = 0.12f),
                modifier = Modifier
                    .size(48.dp)
                    .border(
                        width = 1.dp,
                        color = if (flashEnabled) Color(0xFFFDE68A) else Color.White.copy(alpha = 0.16f),
                        shape = CircleShape
                    )
                    .testTag("dock_screenshot_flash_toggle_btn")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (flashEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = if (flashEnabled) "Camera photo flash ON" else "Camera photo flash OFF",
                        tint = if (flashEnabled) Color.Black else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareMorphBar(
    onPickMedia: (InCallMediaKind) -> Unit,
    onOpenText: () -> Unit
) {
    val entries = listOf(
        Triple("Image", Icons.Filled.Image, Color(0xFF38BDF8)) to { onPickMedia(InCallMediaKind.IMAGE) },
        Triple("Video", Icons.Filled.VideoFile, Color(0xFFA855F7)) to { onPickMedia(InCallMediaKind.VIDEO) },
        Triple("Audio", Icons.Filled.Audiotrack, Color(0xFFF59E0B)) to { onPickMedia(InCallMediaKind.AUDIO) },
        Triple("File", Icons.Filled.InsertDriveFile, OnlinePulseGreen) to { onPickMedia(InCallMediaKind.FILE) },
        Triple("Text", Icons.Filled.ContentPaste, Color(0xFFFB7185)) to onOpenText
    )

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("dock_morph_share_bar"),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        entries.forEachIndexed { idx, (meta, action) ->
            val (label, icon, accent) = meta
            WaveEntranceItem(
                delayMs = idx * 28L,
                direction = WaveDirection.LEFT_TO_RIGHT,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(onClick = action)
                        .testTag("dock_share_quick_${label.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = "Share $label",
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoControlsMorphBar(
    isLocalCamOn: Boolean,
    isPeerCamOn: Boolean,
    isPeerBackCamera: Boolean,
    isPeerTorchOn: Boolean,
    onToggleLocalCam: () -> Unit,
    onFlipPeerCam: () -> Unit,
    onTogglePeerCam: () -> Unit,
    onTogglePeerFlash: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("dock_morph_video_bar"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WaveEntranceItem(
            delayMs = 0L,
            direction = WaveDirection.LEFT_TO_RIGHT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            MorphControlChip(
                icon = if (isLocalCamOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                label = if (isLocalCamOn) "My Cam" else "Cam Off",
                highlighted = !isLocalCamOn,
                highlightColor = Color.White,
                highlightContent = Color.Black,
                testTag = "dock_video_my_cam",
                onClick = onToggleLocalCam
            )
        }
        WaveEntranceItem(
            delayMs = 28L,
            direction = WaveDirection.LEFT_TO_RIGHT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            MorphControlChip(
                icon = Icons.Filled.Cameraswitch,
                label = "Flip Peer",
                highlighted = false,
                testTag = "dock_video_flip_peer",
                onClick = onFlipPeerCam
            )
        }
        WaveEntranceItem(
            delayMs = 56L,
            direction = WaveDirection.LEFT_TO_RIGHT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            MorphControlChip(
                icon = if (isPeerCamOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                label = if (isPeerCamOn) "Peer Cam" else "Peer Off",
                highlighted = !isPeerCamOn,
                highlightColor = CallCrimsonDark,
                highlightContent = Color.White,
                testTag = "dock_video_peer_cam",
                onClick = onTogglePeerCam
            )
        }
        WaveEntranceItem(
            delayMs = 84L,
            direction = WaveDirection.LEFT_TO_RIGHT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            MorphControlChip(
                icon = if (isPeerTorchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                label = if (isPeerTorchOn) "Flash On" else "Flash",
                highlighted = isPeerTorchOn,
                highlightColor = Color(0xFFF59E0B),
                highlightContent = Color.Black,
                testTag = "dock_video_peer_flash",
                onClick = onTogglePeerFlash
            )
        }
    }
}

@Composable
private fun MicControlsMorphBar(
    isLocalMuted: Boolean,
    isPeerMuted: Boolean,
    onToggleLocalMic: () -> Unit,
    onTogglePeerMic: () -> Unit
) {
    // Center-outward simultaneous left & right wave animation
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .testTag("dock_morph_mic_bar"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WaveEntranceItem(
            delayMs = 0L,
            direction = WaveDirection.CENTER_LEFT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            MorphControlChip(
                icon = if (isLocalMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                label = if (isLocalMuted) "Unmute Me" else "Mute Me",
                highlighted = isLocalMuted,
                highlightColor = Color.White,
                highlightContent = Color.Black,
                testTag = "dock_mic_my_mic",
                onClick = onToggleLocalMic
            )
        }
        WaveEntranceItem(
            delayMs = 0L,
            direction = WaveDirection.CENTER_RIGHT,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            MorphControlChip(
                icon = if (isPeerMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                label = if (isPeerMuted) "Unmute Peer" else "Mute Peer",
                highlighted = isPeerMuted,
                highlightColor = CallCrimsonDark,
                highlightContent = Color.White,
                testTag = "dock_mic_peer_mic",
                onClick = onTogglePeerMic
            )
        }
    }
}

@Composable
private fun MorphControlChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    highlightColor: Color = OnlinePulseGreen,
    highlightContent: Color = Color.Black,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = if (highlighted) highlightColor else Color.White.copy(alpha = 0.12f),
        modifier = Modifier
            .fillMaxSize()
            .border(
                width = 0.8.dp,
                color = if (highlighted) highlightColor.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(22.dp)
            )
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) highlightContent else Color.White,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (highlighted) highlightContent else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Sleek dark glass dialog for sharing text directly to the peer's clipboard during an active call.
 */
@Composable
fun InCallTextShareDialog(
    peerUsername: String,
    onDismiss: () -> Unit,
    onSendText: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color(0xF5111824),
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .padding(horizontal = 20.dp)
                .imePadding()
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(26.dp))
                .testTag("incall_text_share_dialog")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Share Text to Clipboard",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Text(
                            text = "Instantly copies to @$peerUsername's clipboard",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f)
                        )
                    }
                    Surface(
                        onClick = {
                            val clip = clipboard.getText()?.text.orEmpty()
                            if (clip.isNotBlank()) {
                                text = clip
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = OnlinePulseGreen.copy(alpha = 0.18f),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .border(1.dp, OnlinePulseGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .testTag("incall_text_paste_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentPaste,
                                contentDescription = "Paste from clipboard",
                                tint = OnlinePulseGreen,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Paste",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = OnlinePulseGreen
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = {
                        Text(
                            "Type or paste text, link, or code…",
                            color = Color.White.copy(alpha = 0.45f)
                        )
                    },
                    minLines = 3,
                    maxLines = 6,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = OnlinePulseGreen,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.20f),
                        cursorColor = OnlinePulseGreen,
                        focusedContainerColor = Color.White.copy(alpha = 0.05f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.04f)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("incall_text_share_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("incall_text_cancel_button")
                    ) {
                        Text("Cancel", color = Color.White)
                    }
                    Button(
                        onClick = {
                            if (text.isNotBlank()) {
                                onSendText(text.trim())
                                onDismiss()
                            }
                        },
                        enabled = text.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OnlinePulseGreen,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .heightIn(min = 48.dp)
                            .testTag("incall_text_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Send & Copy", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Smooth, finger-tracked bottom sheet overlay whose vertical position follows the user's finger
 * 1:1 from the bottom edge of the screen during swipe-up and swipe-down gestures, with proportional
 * backdrop dimming and spring settling.
 */
@Composable
fun InteractiveFingerTrackedSheet(
    sheetOffsetPx: Animatable<Float, AnimationVector1D>,
    sheetHeightPx: Float,
    onMeasuredHeightPx: (Float) -> Unit,
    onRequestClose: () -> Unit,
    onRequestOpen: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val safeHeight = sheetHeightPx.coerceAtLeast(1f)
    val openFraction = (1f - (sheetOffsetPx.value / safeHeight)).coerceIn(0f, 1f)
    val isVisible = openFraction > 0.005f

    if (isVisible) {
        BackHandler(enabled = openFraction > 0.2f) {
            onRequestClose()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Proportional dim scrim that intercepts taps to dismiss when open
        if (isVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f * openFraction))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onRequestClose
                    )
                    .testTag("finger_sheet_scrim")
            )
        }

        // Bottom sheet container anchored at bottom and offset smoothly by sheetOffsetPx
        Surface(
            color = Color(0xF6101620),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            shadowElevation = if (isVisible) 18.dp else 0.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .offset { IntOffset(0, sheetOffsetPx.value.roundToInt()) }
                .onSizeChanged { measured ->
                    if (measured.height > 0) {
                        onMeasuredHeightPx(measured.height.toFloat())
                    }
                }
                .graphicsLayer {
                    alpha = if (openFraction > 0.002f) 1f else 0f
                }
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.12f * openFraction),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                )
                .testTag("finger_tracked_controls_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                // Dedicated draggable handle area so dragging down smoothly tracks finger 1:1
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(safeHeight) {
                            detectVerticalDragGestures(
                                onVerticalDrag = { _, dragAmount ->
                                    scope.launch {
                                        val next = (sheetOffsetPx.value + dragAmount).coerceIn(0f, safeHeight)
                                        sheetOffsetPx.snapTo(next)
                                    }
                                },
                                onDragEnd = {
                                    if (sheetOffsetPx.value > safeHeight * 0.28f) {
                                        onRequestClose()
                                    } else {
                                        onRequestOpen()
                                    }
                                },
                                onDragCancel = {
                                    if (sheetOffsetPx.value > safeHeight * 0.28f) {
                                        onRequestClose()
                                    } else {
                                        onRequestOpen()
                                    }
                                }
                            )
                        }
                        .padding(top = 12.dp, bottom = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(4.5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.34f))
                    )
                }

                content()
            }
        }
    }
}
