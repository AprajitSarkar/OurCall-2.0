package com.example.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import com.example.call.ActiveCallUiState
import com.example.call.CallPhase
import com.example.data.local.CallType
import com.example.ui.theme.CallAcceptGreen
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlin.math.abs

enum class DynamicIslandMode {
    INCOMING,
    ONGOING_COMPACT,
    ONGOING_EXPANDED
}

data class CutoutGeometry(
    val hasTopCutout: Boolean = false,
    val isTopCenterCutout: Boolean = false,
    val cutoutWidthDp: Dp = 0.dp,
    val cutoutHeightDp: Dp = 0.dp,
    val cutoutTopDp: Dp = 8.dp
)

/**
 * Measures the device's real physical DisplayCutout (punch-hole, pill cutout, waterdrop notch,
 * or flat bezel) in real time and updates automatically across rotation or foldable unfolds.
 */
@Composable
fun rememberCutoutGeometry(): CutoutGeometry {
    val view = LocalView.current
    val density = LocalDensity.current
    var geometry by remember { mutableStateOf(CutoutGeometry()) }

    fun readCutout(): CutoutGeometry {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return CutoutGeometry()
        val insets = ViewCompat.getRootWindowInsets(view) ?: return CutoutGeometry()
        val cutout = insets.displayCutout ?: return CutoutGeometry()
        val safeTop = cutout.safeInsetTop
        val topRect = cutout.boundingRects.firstOrNull { rect ->
            rect.width() > 0 && rect.height() > 0 && rect.top <= safeTop
        } ?: return CutoutGeometry()
        val screenWidthPx = view.width.coerceAtLeast(1)
        val cutoutCenterX = topRect.left + topRect.width() / 2f
        val screenCenterX = screenWidthPx / 2f
        // Consider it a center punch-hole/Dynamic Island cutout if within 12% of horizontal center
        // and narrower than 45% of screen width (so wide traditional notches don't split awkwardly).
        val isCentered = abs(cutoutCenterX - screenCenterX) <= screenWidthPx * 0.12f &&
            topRect.width() <= screenWidthPx * 0.45f

        return with(density) {
            CutoutGeometry(
                hasTopCutout = true,
                isTopCenterCutout = isCentered,
                cutoutWidthDp = topRect.width().toDp(),
                cutoutHeightDp = topRect.height().toDp(),
                cutoutTopDp = topRect.top.toDp().coerceAtLeast(4.dp)
            )
        }
    }

    DisposableEffect(view, density) {
        geometry = readCutout()
        val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            geometry = readCutout()
        }
        view.addOnLayoutChangeListener(layoutListener)
        onDispose {
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }

    return geometry
}

/**
 * Hardware-adaptive Dynamic Island overlay that wraps seamlessly around punch-hole cameras,
 * pill cutouts, notches, or flat bezels on every Android phone, tablet, and foldable.
 *
 * - INCOMING: springs outward from the camera cutout into an interactive Accept/Decline capsule;
 *   tap anywhere on the island or swipe down to open full-screen incoming view.
 * - ONGOING_COMPACT: pure OLED black capsule wrapping the camera lens (animated emerald audio bars
 *   on the left + live monospace timer on the right). Tap to toggle inline controls; swipe down to expand.
 * - ONGOING_EXPANDED: expanded obsidian Dynamic Island showing peer name, live timer, Mute, Speaker,
 *   Full-Screen expand, and End Call directly over any screen.
 */
@Composable
fun DynamicIslandCallOverlay(
    callState: ActiveCallUiState,
    mode: DynamicIslandMode,
    onToggleCompactExpanded: () -> Unit,
    onExpandFullScreen: () -> Unit,
    onAcceptIncoming: () -> Unit,
    onDeclineIncoming: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cutout = rememberCutoutGeometry()

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter
    ) {
        val availableWidth = maxWidth
        val expandedWidth = (availableWidth - 20.dp).coerceIn(280.dp, 384.dp)
        val compactCutoutSpacer = if (cutout.isTopCenterCutout) {
            (cutout.cutoutWidthDp + 14.dp).coerceIn(28.dp, 96.dp)
        } else {
            10.dp
        }
        val compactWidth = if (cutout.isTopCenterCutout) {
            (132.dp + compactCutoutSpacer).coerceAtMost(expandedWidth)
        } else {
            164.dp
        }
        val compactHeight = if (cutout.isTopCenterCutout) {
            (cutout.cutoutHeightDp + 10.dp).coerceIn(36.dp, 48.dp)
        } else {
            36.dp
        }

        val targetWidth = when (mode) {
            DynamicIslandMode.ONGOING_COMPACT -> compactWidth
            DynamicIslandMode.INCOMING -> expandedWidth
            DynamicIslandMode.ONGOING_EXPANDED -> expandedWidth
        }
        val targetHeight = when (mode) {
            DynamicIslandMode.ONGOING_COMPACT -> compactHeight
            DynamicIslandMode.INCOMING -> 96.dp
            DynamicIslandMode.ONGOING_EXPANDED -> 132.dp
        }
        val targetCornerRadius = when (mode) {
            DynamicIslandMode.ONGOING_COMPACT -> 50.dp
            DynamicIslandMode.INCOMING -> 34.dp
            DynamicIslandMode.ONGOING_EXPANDED -> 34.dp
        }
        val topOffset = when {
            cutout.isTopCenterCutout -> (cutout.cutoutTopDp - 4.dp).coerceAtLeast(4.dp)
            cutout.hasTopCutout -> (cutout.cutoutTopDp + cutout.cutoutHeightDp + 6.dp).coerceAtMost(54.dp)
            else -> 10.dp
        }

        val springSpec = remember {
            spring<Dp>(dampingRatio = 0.74f, stiffness = 380f)
        }
        val animatedWidth by animateDpAsState(targetValue = targetWidth, animationSpec = springSpec, label = "island_w")
        val animatedHeight by animateDpAsState(targetValue = targetHeight, animationSpec = springSpec, label = "island_h")
        val animatedCorner by animateDpAsState(targetValue = targetCornerRadius, animationSpec = springSpec, label = "island_r")

        val borderColor = when (mode) {
            DynamicIslandMode.INCOMING -> OnlinePulseGreen.copy(alpha = 0.45f)
            DynamicIslandMode.ONGOING_COMPACT -> Color.White.copy(alpha = 0.18f)
            DynamicIslandMode.ONGOING_EXPANDED -> OnlinePulseGreen.copy(alpha = 0.30f)
        }

        var accumulatedDragY by remember(mode) { mutableStateOf(0f) }

        Surface(
            color = Color.Black,
            shape = RoundedCornerShape(animatedCorner),
            shadowElevation = if (mode == DynamicIslandMode.ONGOING_COMPACT) 8.dp else 20.dp,
            modifier = Modifier
                .padding(top = topOffset)
                .size(width = animatedWidth, height = animatedHeight)
                .border(1.dp, borderColor, RoundedCornerShape(animatedCorner))
                .clip(RoundedCornerShape(animatedCorner))
                .pointerInput(mode) {
                    detectVerticalDragGestures(
                        onDragStart = { accumulatedDragY = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            accumulatedDragY += dragAmount
                        },
                        onDragEnd = {
                            if (accumulatedDragY > 56f) {
                                onExpandFullScreen()
                            } else if (accumulatedDragY < -40f && mode == DynamicIslandMode.ONGOING_EXPANDED) {
                                onToggleCompactExpanded()
                            }
                            accumulatedDragY = 0f
                        }
                    )
                }
                .clickable {
                    when (mode) {
                        DynamicIslandMode.INCOMING -> onExpandFullScreen()
                        DynamicIslandMode.ONGOING_COMPACT -> onToggleCompactExpanded()
                        DynamicIslandMode.ONGOING_EXPANDED -> onExpandFullScreen()
                    }
                }
                .testTag("dynamic_island_capsule")
        ) {
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                },
                label = "island_content_transition"
            ) { currentMode ->
                when (currentMode) {
                    DynamicIslandMode.INCOMING -> IncomingIslandContent(
                        callState = callState,
                        onAccept = onAcceptIncoming,
                        onDecline = onDeclineIncoming
                    )
                    DynamicIslandMode.ONGOING_COMPACT -> OngoingCompactIslandContent(
                        callState = callState,
                        cutoutCenterSpacer = compactCutoutSpacer,
                        isCenterCutout = cutout.isTopCenterCutout
                    )
                    DynamicIslandMode.ONGOING_EXPANDED -> OngoingExpandedIslandContent(
                        callState = callState,
                        onToggleMute = onToggleMute,
                        onToggleSpeaker = onToggleSpeaker,
                        onExpandFullScreen = onExpandFullScreen,
                        onEndCall = onEndCall
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingIslandContent(
    callState: ActiveCallUiState,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "island_incoming_pulse")
    val acceptPulse by infinite.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(720, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "accept_pulse"
    )

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OurCallAvatar(
            username = callState.peerUsername,
            isOnline = true,
            size = 48.dp
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = callState.peerUsername,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (callState.callType == CallType.VIDEO) "Incoming video • Tap to open" else "Incoming voice • Tap to open",
                style = MaterialTheme.typography.bodySmall,
                color = OnlinePulseGreen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .springPressScale(pressedScale = 0.88f, onClick = onDecline)
                .clip(CircleShape)
                .background(CallCrimsonDark)
                .semantics {
                    role = Role.Button
                    contentDescription = "Decline call"
                }
                .testTag("island_decline_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.CallEnd,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .graphicsLayer {
                    scaleX = acceptPulse
                    scaleY = acceptPulse
                }
                .springPressScale(pressedScale = 0.88f, onClick = onAccept)
                .clip(CircleShape)
                .background(CallAcceptGreen)
                .semantics {
                    role = Role.Button
                    contentDescription = "Accept call"
                }
                .testTag("island_accept_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (callState.callType == CallType.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun OngoingCompactIslandContent(
    callState: ActiveCallUiState,
    cutoutCenterSpacer: Dp,
    isCenterCutout: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Left side of camera cutout: live animated emerald waveform or muted badge
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (callState.isMuted) {
                Icon(
                    imageVector = Icons.Filled.MicOff,
                    contentDescription = "Muted",
                    tint = CallCrimsonDark,
                    modifier = Modifier.size(15.dp)
                )
            } else {
                LiveIslandVoiceBars()
            }
            if (!isCenterCutout) {
                Text(
                    text = callState.peerUsername,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(56.dp)
                )
            }
        }

        // Physical camera punch-hole dead-zone spacer when wrapping center cutout
        Spacer(modifier = Modifier.width(cutoutCenterSpacer))

        // Right side of camera cutout: live tabular call duration timer
        val timerLabel = when (callState.phase) {
            CallPhase.CONNECTED -> formatIslandDuration(callState.elapsedSeconds)
            CallPhase.RECONNECTING -> "${callState.reconnectSecondsRemaining}s"
            CallPhase.OUTGOING_RINGING -> "Ring"
            else -> "Sync"
        }
        Text(
            text = timerLabel,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
            ),
            color = if (callState.phase == CallPhase.RECONNECTING) Color(0xFFF59E0B) else OnlinePulseGreen,
            maxLines = 1
        )
    }
}

@Composable
private fun OngoingExpandedIslandContent(
    callState: ActiveCallUiState,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onExpandFullScreen: () -> Unit,
    onEndCall: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OurCallAvatar(username = callState.peerUsername, isOnline = true, size = 38.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = callState.peerUsername,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when (callState.phase) {
                        CallPhase.CONNECTED -> formatIslandDuration(callState.elapsedSeconds)
                        CallPhase.RECONNECTING -> "Reconnecting… ${callState.reconnectSecondsRemaining}s"
                        else -> "Connecting…"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = if (callState.phase == CallPhase.RECONNECTING) Color(0xFFF59E0B) else OnlinePulseGreen
                )
            }
            LiveIslandVoiceBars()
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IslandQuickButton(
                icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                contentDescription = if (callState.isMuted) "Unmute" else "Mute",
                active = callState.isMuted,
                testTag = "island_mute_button",
                onClick = onToggleMute
            )
            IslandQuickButton(
                icon = Icons.Filled.VolumeUp,
                contentDescription = "Speaker",
                active = callState.audioRoute.isSpeakerOn,
                testTag = "island_speaker_button",
                onClick = onToggleSpeaker
            )
            IslandQuickButton(
                icon = Icons.Filled.OpenInFull,
                contentDescription = "Expand call",
                active = false,
                testTag = "island_expand_button",
                onClick = onExpandFullScreen
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .springPressScale(pressedScale = 0.88f, onClick = onEndCall)
                    .clip(CircleShape)
                    .background(CallCrimsonDark)
                    .semantics {
                        role = Role.Button
                        contentDescription = "End call"
                    }
                    .testTag("island_end_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.CallEnd,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun IslandQuickButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val bg = if (active) Color.White else Color.White.copy(alpha = 0.14f)
    val tint = if (active) Color.Black else Color.White
    Box(
        modifier = Modifier
            .size(48.dp)
            .springPressScale(pressedScale = 0.88f, onClick = onClick)
            .clip(CircleShape)
            .background(bg)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 4-bar GPU-accelerated emerald audio waveform indicator running smoothly at 120Hz+.
 */
@Composable
private fun LiveIslandVoiceBars() {
    val infinite = rememberInfiniteTransition(label = "island_voice_bars")
    val bar1 by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bar1"
    )
    val bar2 by infinite.animateFloat(
        initialValue = 0.95f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bar2"
    )
    val bar3 by infinite.animateFloat(
        initialValue = 0.40f,
        targetValue = 0.90f,
        animationSpec = infiniteRepeatable(tween(370, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bar3"
    )
    val bar4 by infinite.animateFloat(
        initialValue = 0.80f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(480, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bar4"
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(bar1, bar2, bar3, bar4).forEach { scaleY ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(14.dp)
                    .graphicsLayer { this.scaleY = scaleY }
                    .clip(RoundedCornerShape(50))
                    .background(OnlinePulseGreen)
            )
        }
    }
}

private fun formatIslandDuration(totalSeconds: Long): String {
    val hrs = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return if (hrs > 0) {
        String.format("%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format("%02d:%02d", mins, secs)
    }
}
