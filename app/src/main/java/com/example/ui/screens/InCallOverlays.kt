package com.example.ui.screens

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.ExifInterface
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface as AndroidSurface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LooksOne
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PresentToAll
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.call.ActiveCallUiState
import com.example.call.ActiveInCallTransfer
import com.example.call.InCallMediaKind
import com.example.call.InCallPopupMedia
import com.example.call.PendingFileOffer
import com.example.chat.ChatMediaStorage
import com.example.data.local.FpsOption
import com.example.data.local.ResolutionOption
import com.example.data.local.ScreenshotCaptureMode
import com.example.ui.components.HairlineDivider
import com.example.ui.components.SelfDestructTimerPicker
import com.example.ui.components.SelfDestructTimerUtil
import com.example.ui.components.springPressScale
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.delay
import java.io.File

/**
 * Edge-to-edge emerald progress bar pinned in the top status area during active in-call
 * media/file transfers. Tapping expands smoothly via spring animation to show %, transferred/
 * remaining bytes, live transfer speed, and a Cancel button.
 */
@Composable
fun TopTransferProgressBar(
    transfer: ActiveInCallTransfer,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember(transfer.transferId) { mutableStateOf(false) }
    val animatedProgress by animateFloatAsState(
        targetValue = transfer.progress,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 300f),
        label = "transfer_progress"
    )
    val percent = (animatedProgress * 100f).toInt().coerceIn(0, 100)
    val remaining = (transfer.totalBytes - transfer.transferredBytes).coerceAtLeast(0L)
    val showMinimalLineOnly = transfer.isCompactBarOnly && !expanded

    if (showMinimalLineOnly) {
        // Minimal sleek emerald green line only at the very top edge — tap anywhere on the top strip to expand details
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(36.dp)
                .clickable { expanded = true }
                .testTag("top_transfer_progress_bar"),
            contentAlignment = Alignment.TopCenter
        ) {
            LinearProgressIndicator(
                progress = { animatedProgress },
                color = OnlinePulseGreen,
                trackColor = Color.White.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
            )
        }
        return
    }

    Surface(
        color = Color(0xF00B1117),
        shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 380f))
            .testTag("top_transfer_progress_bar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Full-width top-edge emerald progress bar across the absolute top of the screen
            LinearProgressIndicator(
                progress = { animatedProgress },
                color = OnlinePulseGreen,
                trackColor = Color.White.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .displayCutoutPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${if (transfer.isOutgoing) "Sending" else "Receiving"} ${transfer.fileName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$percent%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = OnlinePulseGreen
                    )
                }
                if (expanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${ChatMediaStorage.formatBytes(transfer.transferredBytes)} / ${ChatMediaStorage.formatBytes(transfer.totalBytes)} (${ChatMediaStorage.formatBytes(remaining)} left)",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                            Text(
                                text = "Speed: ${ChatMediaStorage.formatBytes(transfer.speedBytesPerSec)}/s",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = OnlinePulseGreen
                            )
                        }
                        TextButton(onClick = onCancel) {
                            Text("Cancel", color = CallCrimsonDark, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Redesigned In-Call Control Sheet opened by swiping up from the bottom OR tapping the top-right 3-dot icon:
 * - Top: Quick circular icons for switching peer camera, toggling peer camera, switching local camera, toggling local camera.
 * - Middle: Every settings section collapsed by default (Video & Screen Quality; Privacy, Screen Share & PiP).
 * - Bottom: Only Peer Device Details expanded by default (Live RTT Ping, Network, Battery, View State, App Version).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InCallMoreOptionsSheet(
    callState: ActiveCallUiState,
    isAdmin: Boolean = false,
    onDismiss: () -> Unit,
    onUpdateCameraQuality: (ResolutionOption, FpsOption) -> Unit,
    onUpdateScreenShareQuality: (ResolutionOption, FpsOption) -> Unit,
    onSwitchLocalCamera: () -> Unit,
    onToggleLocalVideo: () -> Unit,
    onRemoteFlipCamera: () -> Unit,
    onRemoteToggleCameraPower: () -> Unit,
    onRemoteToggleBackFlash: (Boolean) -> Unit = {},
    onRequestScreenShare: () -> Unit,
    onStopScreenShare: () -> Unit,
    onTogglePrivacyShield: () -> Unit,
    onSelectScreenshotCaptureMode: (ScreenshotCaptureMode) -> Unit,
    onToggleScreenshotFlash: () -> Unit = {},
    onEnterPipMode: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        InCallMoreOptionsContent(
            callState = callState,
            isAdmin = isAdmin,
            onDismiss = onDismiss,
            onUpdateCameraQuality = onUpdateCameraQuality,
            onUpdateScreenShareQuality = onUpdateScreenShareQuality,
            onSwitchLocalCamera = onSwitchLocalCamera,
            onToggleLocalVideo = onToggleLocalVideo,
            onRemoteFlipCamera = onRemoteFlipCamera,
            onRemoteToggleCameraPower = onRemoteToggleCameraPower,
            onRemoteToggleBackFlash = onRemoteToggleBackFlash,
            onRequestScreenShare = onRequestScreenShare,
            onStopScreenShare = onStopScreenShare,
            onTogglePrivacyShield = onTogglePrivacyShield,
            onSelectScreenshotCaptureMode = onSelectScreenshotCaptureMode,
            onToggleScreenshotFlash = onToggleScreenshotFlash,
            onEnterPipMode = onEnterPipMode
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InCallMoreOptionsContent(
    callState: ActiveCallUiState,
    isAdmin: Boolean = false,
    onDismiss: () -> Unit,
    onUpdateCameraQuality: (ResolutionOption, FpsOption) -> Unit,
    onUpdateScreenShareQuality: (ResolutionOption, FpsOption) -> Unit,
    onSwitchLocalCamera: () -> Unit,
    onToggleLocalVideo: () -> Unit,
    onRemoteFlipCamera: () -> Unit,
    onRemoteToggleCameraPower: () -> Unit,
    onRemoteToggleBackFlash: (Boolean) -> Unit,
    onOpenFlashControls: (Boolean) -> Unit = {},
    onRequestScreenShare: () -> Unit,
    onStopScreenShare: () -> Unit,
    onTogglePrivacyShield: () -> Unit,
    onSelectScreenshotCaptureMode: (ScreenshotCaptureMode) -> Unit,
    onToggleScreenshotFlash: () -> Unit,
    onToggleSilentMode: () -> Unit = {},
    onEnterPipMode: () -> Unit
) {
    // Every setting collapsed by default; ONLY Device Details at the bottom expanded by default
    var qualityExpanded by remember { mutableStateOf(false) }
    var screenshotModeExpanded by remember { mutableStateOf(false) }
    var privacyExpanded by remember { mutableStateOf(false) }
    var detailsExpanded by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .animateContentSize(spring(dampingRatio = 0.82f, stiffness = 360f))
            .testTag("in_call_more_options_sheet"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Quick Controls Row (Cameras + Live Peer Back Flash + Screen Cast)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Top
        ) {
            QuickCameraActionTile(
                icon = Icons.Filled.Cameraswitch,
                label = "Flip Peer",
                active = false,
                testTag = "quick_flip_peer_cam",
                modifier = Modifier.weight(1f),
                onClick = onRemoteFlipCamera
            )
            QuickCameraActionTile(
                icon = if (callState.peerTelemetry.isCameraEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                label = if (callState.peerTelemetry.isCameraEnabled) "Peer Off" else "Peer On",
                active = !callState.peerTelemetry.isCameraEnabled,
                testTag = "quick_toggle_peer_cam",
                modifier = Modifier.weight(1f),
                onClick = onRemoteToggleCameraPower
            )
            val peerFlashOn = if (callState.peerTelemetry.isFrontCamera) {
                callState.peerTelemetry.frontFlashStyle != com.example.call.FrontFlashStyle.OFF
            } else {
                callState.peerTelemetry.isTorchEnabled
            }
            QuickCameraActionTile(
                icon = if (peerFlashOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                label = if (peerFlashOn) "Flash On" else "Peer Flash",
                active = peerFlashOn,
                activeAccent = Color(0xFFF59E0B),
                testTag = "quick_peer_back_flash",
                modifier = Modifier.weight(1f),
                onClick = {
                    if (!callState.peerTelemetry.isFrontCamera) {
                        onRemoteToggleBackFlash(!callState.peerTelemetry.isTorchEnabled)
                    } else {
                        onOpenFlashControls(true)
                    }
                }
            )
            QuickCameraActionTile(
                icon = Icons.Filled.FlipCameraAndroid,
                label = "Flip Mine",
                active = false,
                testTag = "quick_flip_local_cam",
                modifier = Modifier.weight(1f),
                onClick = onSwitchLocalCamera
            )
            QuickCameraActionTile(
                icon = if (callState.isVideoEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                label = if (callState.isVideoEnabled) "Cam Off" else "Cam On",
                active = !callState.isVideoEnabled,
                testTag = "quick_toggle_local_cam",
                modifier = Modifier.weight(1f),
                onClick = onToggleLocalVideo
            )
            QuickCameraActionTile(
                icon = if (callState.isLocalScreenSharing) Icons.Filled.StopScreenShare else Icons.Filled.PresentToAll,
                label = if (callState.isLocalScreenSharing) "Stop Cast" else "Cast",
                active = callState.isLocalScreenSharing,
                testTag = "quick_screen_cast_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onDismiss()
                    if (callState.isLocalScreenSharing) onStopScreenShare() else onRequestScreenShare()
                }
            )
        }

        // Silent Mode (Transparent In-Call Chat) toggle card
        Surface(
            color = if (callState.isSilentModeEnabled) {
                OnlinePulseGreen.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
            },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = if (callState.isSilentModeEnabled) {
                        OnlinePulseGreen.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    },
                    shape = RoundedCornerShape(16.dp)
                )
                .clickable {
                    val turningOn = !callState.isSilentModeEnabled
                    onToggleSilentMode()
                    if (turningOn) onDismiss()
                }
                .testTag("in_call_silent_mode_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ChatBubbleOutline,
                        contentDescription = null,
                        tint = if (callState.isSilentModeEnabled) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        Text(
                            text = "Silent Mode",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (callState.isSilentModeEnabled) {
                                "ON • Transparent live chat shows when controls hide"
                            } else {
                                "Type messages over live video without speaking"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = callState.isSilentModeEnabled,
                    onCheckedChange = {
                        val turningOn = !callState.isSilentModeEnabled
                        onToggleSilentMode()
                        if (turningOn) onDismiss()
                    },
                    modifier = Modifier.testTag("in_call_silent_mode_switch")
                )
            }
        }

        // Always-visible Admin Privacy Shield (Block Screenshots & Screen Recording) row
        if (isAdmin) {
            Surface(
                color = if (callState.isPrivacyShieldActive) {
                    OnlinePulseGreen.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = if (callState.isPrivacyShieldActive) {
                            OnlinePulseGreen.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        },
                        shape = RoundedCornerShape(16.dp)
                    )
                    .testTag("in_call_admin_privacy_shield_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = if (callState.isPrivacyShieldActive) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column {
                            Text(
                                text = "Block Screenshots (Admin)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (callState.isPrivacyShieldActive) {
                                    "Privacy Shield ON • Screenshots & recording blocked"
                                } else {
                                    "Privacy Shield OFF • Tap to block call screenshots"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = callState.isPrivacyShieldActive,
                        onCheckedChange = { onTogglePrivacyShield() },
                        modifier = Modifier.testTag("in_call_privacy_shield_switch")
                    )
                }
            }
        }

            HairlineDivider()

            // Section 1 (Collapsed by default): Peer Camera Video Quality & Screen Share Quality
            val peerMaxFps = callState.peerTelemetry.maxCameraFps.coerceIn(15, 120)
            CollapsibleCallSection(
                title = "Camera & Screen Quality",
                subtitle = "@${callState.peerUsername} ${callState.cameraResolution.label} ${callState.cameraFps.label} • Screen ${callState.screenShareResolution.label} ${callState.screenShareFps.label}",
                icon = Icons.Filled.Tune,
                expanded = qualityExpanded,
                testTag = "section_video_quality",
                onToggle = { qualityExpanded = !qualityExpanded }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Controls @${callState.peerUsername}'s live camera stream (max ${peerMaxFps} FPS supported on their lens).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "@${callState.peerUsername}'s Camera Quality",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = OnlinePulseGreen
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ResolutionOption.entries.forEach { res ->
                            FilterChip(
                                selected = callState.cameraResolution == res,
                                onClick = { onUpdateCameraQuality(res, callState.cameraFps) },
                                label = { Text(res.label, maxLines = 1, softWrap = false) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FpsOption.entries.forEach { fps ->
                            val isAbovePeerMax = fps.fps > peerMaxFps
                            val fpsChipLabel = if (isAbovePeerMax) "${fps.label} (→${peerMaxFps})" else fps.label
                            FilterChip(
                                selected = callState.cameraFps == fps,
                                onClick = { onUpdateCameraQuality(callState.cameraResolution, fps) },
                                label = { Text(fpsChipLabel, maxLines = 1, softWrap = false) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    HairlineDivider()

                    Text(
                        text = "Screen Share Quality",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = OnlinePulseGreen
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ResolutionOption.entries.forEach { res ->
                            FilterChip(
                                selected = callState.screenShareResolution == res,
                                onClick = { onUpdateScreenShareQuality(res, callState.screenShareFps) },
                                label = { Text(res.label, maxLines = 1, softWrap = false) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FpsOption.entries.forEach { fps ->
                            FilterChip(
                                selected = callState.screenShareFps == fps,
                                onClick = { onUpdateScreenShareQuality(callState.screenShareResolution, fps) },
                                label = { Text(fps.label, maxLines = 1, softWrap = false) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
            }

            // Section 2 (Collapsed by default): Screenshot Mode (Image Capture Mode)
            CollapsibleCallSection(
                title = "Screenshot Mode",
                subtitle = callState.screenshotCaptureMode.label,
                icon = Icons.Filled.PhotoCamera,
                expanded = screenshotModeExpanded,
                testTag = "section_screenshot_mode",
                onToggle = { screenshotModeExpanded = !screenshotModeExpanded }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Image Capture Mode",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = OnlinePulseGreen
                    )
                    Text(
                        text = "Choose how the quick screenshot button captures the other person's camera.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ScreenshotCaptureMode.entries.forEach { mode ->
                        val selected = callState.screenshotCaptureMode == mode
                        val tag = if (mode == ScreenshotCaptureMode.VIDEO_STREAM) {
                            "screenshot_mode_video_stream"
                        } else {
                            "screenshot_mode_remote_hd"
                        }
                        Surface(
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) {
                                        OnlinePulseGreen.copy(alpha = 0.78f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                    },
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectScreenshotCaptureMode(mode) }
                                .testTag(tag)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (selected) {
                                        Icons.Filled.CheckCircle
                                    } else {
                                        Icons.Filled.RadioButtonUnchecked
                                    },
                                    contentDescription = if (selected) "${mode.label} selected" else "Select ${mode.label}",
                                    tint = if (selected) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    HairlineDivider()

                    // Camera Photo Flash toggle (applies exclusively to Camera Photo / Full Sensor HD mode)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (callState.screenshotFlashEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                contentDescription = null,
                                tint = if (callState.screenshotFlashEnabled) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column {
                                Text(
                                    text = "Camera Photo Flash",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Screen glow on front camera • LED on back camera",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = callState.screenshotFlashEnabled,
                            onCheckedChange = { onToggleScreenshotFlash() },
                            modifier = Modifier.testTag("in_call_screenshot_flash_switch")
                        )
                    }
                }
            }

            // Section 3 (Collapsed by default): Screen Share & PiP
            CollapsibleCallSection(
                title = "Screen Share & PiP",
                subtitle = if (callState.isLocalScreenSharing) "Sharing Screen" else "Share screen or minimize call",
                icon = Icons.Filled.PresentToAll,
                expanded = privacyExpanded,
                testTag = "section_privacy_screen_pip",
                onToggle = { privacyExpanded = !privacyExpanded }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                if (callState.isLocalScreenSharing) onStopScreenShare() else onRequestScreenShare()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sheet_screen_share_button")
                        ) {
                            Icon(
                                imageVector = if (callState.isLocalScreenSharing) Icons.Filled.StopScreenShare else Icons.Filled.PresentToAll,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (callState.isLocalScreenSharing) "Stop Share" else "Share Screen", maxLines = 1)
                        }
                        Button(
                            onClick = {
                                onDismiss()
                                onEnterPipMode()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sheet_pip_button")
                        ) {
                            Icon(Icons.Filled.PictureInPictureAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("System PiP", maxLines = 1)
                        }
                    }
                }
            }

            // Section 3 (Bottom — ONLY section expanded by default): Peer Device Details
            CollapsibleCallSection(
                title = "${callState.peerUsername} Device Details",
                subtitle = if (callState.telemetry.pingRttMs > 0) "${callState.telemetry.pingRttMs} ms • ${callState.peerTelemetry.networkType}" else callState.peerTelemetry.networkType,
                icon = Icons.Filled.Info,
                expanded = detailsExpanded,
                testTag = "section_device_details",
                onToggle = { detailsExpanded = !detailsExpanded }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryRow(
                        icon = Icons.Filled.NetworkPing,
                        label = "Live RTT Ping",
                        value = if (callState.telemetry.pingRttMs > 0) "${callState.telemetry.pingRttMs} ms" else "Measuring…"
                    )
                    TelemetryRow(
                        icon = Icons.Filled.Wifi,
                        label = "Peer Network",
                        value = callState.peerTelemetry.networkType
                    )
                    TelemetryRow(
                        icon = if (callState.peerTelemetry.isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                        label = "Peer Battery",
                        value = if (callState.peerTelemetry.batteryPercent >= 0) {
                            "${callState.peerTelemetry.batteryPercent}%${if (callState.peerTelemetry.isCharging) " • Charging" else ""}"
                        } else "Syncing…"
                    )
                    TelemetryRow(
                        icon = Icons.Filled.PictureInPictureAlt,
                        label = "Peer View State",
                        value = when {
                            callState.peerTelemetry.isInPipMode -> "Picture-in-Picture"
                            callState.peerTelemetry.isScreenSharing -> "Sharing Screen"
                            else -> "Active In-Call"
                        }
                    )
                    TelemetryRow(
                        icon = Icons.Filled.Info,
                        label = "Peer App Version",
                        value = if (callState.peerTelemetry.appVersion.isNotBlank()) {
                            "v${callState.peerTelemetry.appVersion}"
                        } else "Syncing…"
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
        }
}

@Composable
private fun QuickCameraActionTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    activeAccent: Color = CallCrimsonDark,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .springPressScale(pressedScale = 0.88f, onClick = onClick)
                .clip(CircleShape)
                .background(
                    if (active) activeAccent.copy(alpha = 0.22f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                )
                .border(
                    width = 1.dp,
                    color = if (active) activeAccent.copy(alpha = 0.72f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    shape = CircleShape
                )
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeAccent else OnlinePulseGreen,
                modifier = Modifier.size(21.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CollapsibleCallSection(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    testTag: String,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(icon, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!expanded && subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(icon: ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = MonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * In-Call 4-Option Share sheet: Image, Video, Audio, File + View-Once & customizable self-destruct timer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InCallShareSheet(
    viewOnce: Boolean,
    timerSeconds: Long,
    onToggleViewOnce: (Boolean) -> Unit,
    onTimerSecondsChanged: (Long) -> Unit,
    onDismiss: () -> Unit,
    onPickKind: (InCallMediaKind) -> Unit,
    onPickText: () -> Unit = {}
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Share in Call", style = MaterialTheme.typography.titleLarge)

            SelfDestructTimerPicker(
                isViewOnce = viewOnce,
                onViewOnceChanged = onToggleViewOnce,
                timerSeconds = timerSeconds,
                onTimerSecondsChanged = onTimerSecondsChanged,
                isFileItem = false,
                darkOverlayStyle = false
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShareOptionTile(Icons.Filled.Image, "Image", Modifier.weight(1f)) {
                    onDismiss(); onPickKind(InCallMediaKind.IMAGE)
                }
                ShareOptionTile(Icons.Filled.VideoFile, "Video", Modifier.weight(1f)) {
                    onDismiss(); onPickKind(InCallMediaKind.VIDEO)
                }
                ShareOptionTile(Icons.Filled.Audiotrack, "Audio", Modifier.weight(1f)) {
                    onDismiss(); onPickKind(InCallMediaKind.AUDIO)
                }
                ShareOptionTile(Icons.Filled.AttachFile, "File", Modifier.weight(1f)) {
                    onDismiss(); onPickKind(InCallMediaKind.FILE)
                }
                ShareOptionTile(Icons.Filled.ContentPaste, "Text", Modifier.weight(1f)) {
                    onDismiss(); onPickText()
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ShareOptionTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = label, tint = OnlinePulseGreen, modifier = Modifier.size(26.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/**
 * Full-screen in-call popup overlay for received Image (pinch-to-zoom), Video, auto-playing Audio,
 * and One-Click Expiring Files. Supports View-Once countdown auto-close and FLAG_SECURE.
 */
@Composable
fun InCallPopupOverlay(
    media: InCallPopupMedia,
    isPrivacyShieldActive: Boolean,
    onSave: () -> Unit,
    onOpenOneClickFile: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity

    DisposableEffect(media.transferId, media.isViewOnce, isPrivacyShieldActive) {
        if (media.isViewOnce) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (media.isViewOnce && !isPrivacyShieldActive) {
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    val hasAutoTimer = media.isViewOnce &&
        media.viewOnceDurationSeconds >= SelfDestructTimerUtil.MIN_TIMER_SECONDS &&
        media.kind != InCallMediaKind.FILE
    var remainingSeconds by remember(media.transferId) {
        mutableLongStateOf(media.viewOnceDurationSeconds)
    }

    LaunchedEffect(media.transferId, hasAutoTimer) {
        if (hasAutoTimer) {
            var left = media.viewOnceDurationSeconds
            remainingSeconds = left
            while (left > 0L) {
                delay(1000L)
                left--
                remainingSeconds = left
            }
            onDismiss()
        }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f))
            .displayCutoutPadding()
            .navigationBarsPadding()
            .testTag("in_call_popup_overlay")
    ) {
        when (media.kind) {
            InCallMediaKind.IMAGE -> {
                val ctx = LocalContext.current
                val bitmap = remember(media.filePath) {
                    decodeSafeDisplayBitmap(ctx, media.filePath, maxDim = 2048)?.asImageBitmap()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = media.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .transformable(transformState)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Image,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = "Unable to decode ${media.fileName}",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Unsupported image format or incomplete file.",
                            color = Color.White.copy(alpha = 0.68f),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            InCallMediaKind.VIDEO -> {
                InCallTextureVideoPlayer(
                    filePath = media.filePath,
                    modifier = Modifier.fillMaxSize()
                )
            }
            InCallMediaKind.AUDIO -> {
                val ctx = LocalContext.current
                var isPlaying by remember { mutableStateOf(true) }
                val player = remember(media.filePath) {
                    val playbackPath = ChatMediaStorage.prepareEphemeralPlaybackFile(ctx, media.filePath, media.fileName)?.absolutePath ?: media.filePath
                    MediaPlayer().apply {
                        try {
                            setDataSource(playbackPath)
                            prepare()
                            start()
                        } catch (_: Exception) {
                        }
                    }
                }
                DisposableEffect(player) {
                    onDispose {
                        try { player.stop(); player.release() } catch (_: Exception) {}
                    }
                }
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(OnlinePulseGreen.copy(alpha = 0.2f))
                            .border(1.5.dp, OnlinePulseGreen, CircleShape)
                            .clickable {
                                if (player.isPlaying) {
                                    player.pause(); isPlaying = false
                                } else {
                                    player.start(); isPlaying = true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play/Pause audio",
                            tint = OnlinePulseGreen,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    Text(media.fileName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Shared by ${media.senderUsername}",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            InCallMediaKind.FILE -> {
                // One-Click Expiring File Popup
                Surface(
                    color = Color(0xFF161D24),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp)
                        .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFF59E0B).copy(alpha = 0.16f))
                                .border(1.5.dp, Color(0xFFF59E0B), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LooksOne,
                                contentDescription = "One-Click File",
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Text(
                            text = media.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "One-Click File from @${media.senderUsername}.\nTap OK to open it now. Once opened, it will be marked \"This file is expired\" and automatically deleted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onOpenOneClickFile,
                            colors = ButtonDefaults.buttonColors(containerColor = OnlinePulseGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_one_click_incall_file_button")
                        ) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("OK — Open & Expire")
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Dismiss & Delete Now", color = Color.White.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }

        // Top overlay header + live countdown progress bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            if (hasAutoTimer && media.viewOnceDurationSeconds > 0L) {
                val frac = (remainingSeconds.toFloat() / media.viewOnceDurationSeconds.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    color = Color(0xFFF59E0B),
                    trackColor = Color.White.copy(alpha = 0.18f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = media.senderUsername,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White
                    )
                    Text(
                        text = when {
                            hasAutoTimer -> "Auto-closes in ${SelfDestructTimerUtil.formatCountdownClock(remainingSeconds)}"
                            media.isViewOnce && media.kind == InCallMediaKind.FILE -> "One-Click File • Auto-deletes after opening"
                            media.isViewOnce -> "View Once • Auto-deletes on close"
                            else -> media.fileName
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (media.isViewOnce) Color(0xFFF59E0B) else Color.White.copy(alpha = 0.75f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hasAutoTimer) {
                        Surface(
                            color = Color(0xFFF59E0B).copy(alpha = 0.22f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.65f), RoundedCornerShape(50))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Filled.Timer, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(14.dp))
                                Text(
                                    text = SelfDestructTimerUtil.formatCountdownClock(remainingSeconds),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = MonoFontFamily,
                                    color = Color(0xFFFDE68A)
                                )
                            }
                        }
                    }
                    if (!media.isViewOnce && media.kind != InCallMediaKind.FILE) {
                        IconButton(onClick = onSave) {
                            Icon(Icons.Filled.Download, contentDescription = "Save to gallery", tint = Color.White)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close viewer", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
fun PendingFileOfferDialog(
    offer: PendingFileOffer,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDecline,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            Icon(
                imageVector = if (offer.isViewOnce) Icons.Filled.LooksOne else Icons.Filled.AttachFile,
                contentDescription = null,
                tint = if (offer.isViewOnce) Color(0xFFF59E0B) else OnlinePulseGreen
            )
        },
        title = { Text(if (offer.isViewOnce) "Incoming One-Click File" else "Incoming File") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "@${offer.senderUsername} wants to share ${offer.fileName} (${ChatMediaStorage.formatBytes(offer.totalBytes)}). Accept direct P2P transfer?"
                )
                if (offer.isViewOnce) {
                    Text(
                        text = "One-Click View-Once: after downloading and tapping OK to open, this file will expire and auto-delete.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFF59E0B)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onAccept) { Text("Accept") }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text("Decline") }
        }
    )
}

/**
 * Decodes images safely with inSampleSize downsampling and EXIF orientation correction so high-MP
 * camera photos never trigger OpenGL max-texture-size black screens or OOM crashes.
 */
private fun decodeSafeDisplayBitmap(context: android.content.Context, filePath: String, maxDim: Int = 2048): Bitmap? {
    return try {
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) return null
        val decryptedBytes = ChatMediaStorage.readDecryptedBytes(context, file) ?: return null
        if (decryptedBytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(decryptedBytes, 0, decryptedBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while ((bounds.outWidth / inSampleSize) > maxDim || (bounds.outHeight / inSampleSize) > maxDim) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(decryptedBytes, 0, decryptedBytes.size, decodeOpts) ?: return null

        val orientation = try {
            ExifInterface(java.io.ByteArrayInputStream(decryptedBytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return raw
        }

        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated != raw) {
            raw.recycle()
        }
        rotated
    } catch (_: Exception) {
        null
    }
}

/**
 * TextureView-backed video player that composites cleanly ABOVE WebRTC SurfaceViewRenderers
 * without Z-order black-screen clipping, while preserving the video's native aspect ratio.
 */
@Composable
private fun InCallTextureVideoPlayer(
    filePath: String,
    modifier: Modifier = Modifier
) {
    val playerHolder = remember(filePath) { arrayOfNulls<MediaPlayer>(1) }
    val surfaceHolder = remember(filePath) { arrayOfNulls<AndroidSurface>(1) }
    var isPlaying by remember(filePath) { mutableStateOf(true) }
    var hasPlaybackError by remember(filePath) { mutableStateOf(false) }

    DisposableEffect(filePath) {
        onDispose {
            try {
                playerHolder[0]?.stop()
            } catch (_: Exception) {
            }
            try {
                playerHolder[0]?.release()
            } catch (_: Exception) {
            }
            playerHolder[0] = null
            try {
                surfaceHolder[0]?.release()
            } catch (_: Exception) {
            }
            surfaceHolder[0] = null
        }
    }

    Box(
        modifier = modifier.clickable {
            val mp = playerHolder[0] ?: return@clickable
            try {
                if (mp.isPlaying) {
                    mp.pause()
                    isPlaying = false
                } else {
                    mp.start()
                    isPlaying = true
                }
            } catch (_: Exception) {
            }
        },
        contentAlignment = Alignment.Center
    ) {
        if (hasPlaybackError) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.VideoFile,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = "Unable to decode video preview",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        val textureView = this
                        isOpaque = false
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            private fun applyAspectTransform(view: TextureView, videoW: Int, videoH: Int) {
                                if (videoW <= 0 || videoH <= 0 || view.width <= 0 || view.height <= 0) return
                                val viewW = view.width.toFloat()
                                val viewH = view.height.toFloat()
                                val videoRatio = videoW.toFloat() / videoH.toFloat()
                                val viewRatio = viewW / viewH
                                val scaleX: Float
                                val scaleY: Float
                                if (videoRatio > viewRatio) {
                                    scaleX = 1f
                                    scaleY = viewRatio / videoRatio
                                } else {
                                    scaleX = videoRatio / viewRatio
                                    scaleY = 1f
                                }
                                val m = Matrix()
                                m.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
                                view.setTransform(m)
                            }

                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                val androidSurface = AndroidSurface(st)
                                surfaceHolder[0] = androidSurface
                                try {
                                    val playbackPath = ChatMediaStorage.prepareEphemeralPlaybackFile(ctx, filePath)?.absolutePath ?: filePath
                                    val mp = MediaPlayer().apply {
                                        setDataSource(playbackPath)
                                        setSurface(androidSurface)
                                        isLooping = true
                                        setOnVideoSizeChangedListener { _, vw, vh ->
                                            applyAspectTransform(textureView, vw, vh)
                                        }
                                        setOnPreparedListener { ready ->
                                            applyAspectTransform(textureView, ready.videoWidth, ready.videoHeight)
                                            ready.start()
                                            isPlaying = true
                                        }
                                        setOnErrorListener { _, _, _ ->
                                            hasPlaybackError = true
                                            true
                                        }
                                        prepareAsync()
                                    }
                                    playerHolder[0] = mp
                                } catch (_: Exception) {
                                    hasPlaybackError = true
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                val mp = playerHolder[0] ?: return
                                try {
                                    applyAspectTransform(textureView, mp.videoWidth, mp.videoHeight)
                                } catch (_: Exception) {
                                }
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                try {
                                    playerHolder[0]?.stop()
                                    playerHolder[0]?.release()
                                } catch (_: Exception) {
                                }
                                playerHolder[0] = null
                                try {
                                    surfaceHolder[0]?.release()
                                } catch (_: Exception) {
                                }
                                surfaceHolder[0] = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            if (!isPlaying) {
                Surface(
                    color = Color(0x99000000),
                    shape = CircleShape
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Resume video",
                        tint = Color.White,
                        modifier = Modifier
                            .padding(14.dp)
                            .size(34.dp)
                    )
                }
            }
        }
    }
}

