package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneMissed
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.call.ActiveCallUiState
import com.example.data.local.CallType
import com.example.ui.theme.CallAcceptGreen
import com.example.ui.theme.CallBackdropBottom
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.EmeraldPrimaryDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Formats call talk duration nicely for the Call Ended screen (e.g., "04:18" or "1h 02m 15s").
 */
fun formatTalkDuration(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val seconds = safe % 60L
    return if (hours > 0L) {
        String.format("%dh %02dm %02ds", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}

/**
 * Flagship cinematic full-screen Incoming Call overlay:
 * - Animated ambient radial glow (emerald for voice, sapphire-teal for video)
 * - 3 staggered concentric sonar ripples around the circular peer avatar
 * - Frosted E2EE badge, crisp caller typography, pulsing call-type chip
 * - Sleek frosted glass bottom dock with pulsing Accept and crisp Decline controls
 */
@Composable
fun ProfessionalIncomingCallOverlay(
    callState: ActiveCallUiState,
    onDecline: () -> Unit,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isVideo = callState.callType == CallType.VIDEO
    val accentColor = if (isVideo) Color(0xFF0EA5E9) else EmeraldPrimaryDark
    val glowTop = if (isVideo) Color(0xFF082F49) else Color(0xFF06352A)
    val glowMid = if (isVideo) Color(0xFF071926) else Color(0xFF071B18)

    val infinite = rememberInfiniteTransition(label = "incoming_call_aura")
    val ripplePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2700, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "incoming_ripple_phase"
    )
    val dotAlpha by infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "incoming_dot_alpha"
    )
    val acceptPulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "accept_button_pulse"
    )

    val entranceScale = remember { Animatable(0.92f) }
    val entranceAlpha = remember { Animatable(0f) }
    LaunchedEffect(callState.callId) {
        launch { entranceAlpha.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
        launch {
            entranceScale.animateTo(
                1f,
                spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            )
        }
    }

    val displayName = callState.peerUsername.ifBlank { "Incoming Caller" }
    val declineLabel = stringResource(R.string.action_decline)
    val acceptLabel = stringResource(R.string.action_accept)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(glowTop, glowMid, CallBackdropBottom)
                )
            )
            .graphicsLayer { alpha = entranceAlpha.value }
    ) {
        // Subtle breathing radial aura behind the caller avatar
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.39f)
            val auraRadius = size.minDimension * (0.62f + 0.05f * kotlin.math.sin(ripplePhase * 2f * Math.PI.toFloat()))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.24f),
                        accentColor.copy(alpha = 0.07f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = auraRadius
                ),
                radius = auraRadius,
                center = center
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(18.dp))

            // Frosted End-to-End Encrypted Pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "End-to-end encrypted",
                    tint = OnlinePulseGreen,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "End-to-end encrypted",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.2.sp
                    ),
                    color = Color.White.copy(alpha = 0.88f)
                )
            }

            Spacer(modifier = Modifier.weight(0.85f))

            // Concentric Sonar Ripple Arena + Circular Peer Avatar
            Box(
                modifier = Modifier
                    .size(248.dp)
                    .graphicsLayer {
                        scaleX = entranceScale.value
                        scaleY = entranceScale.value
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseR = 64.dp.toPx()
                    val maxR = size.minDimension / 2f

                    repeat(3) { idx ->
                        val p = (ripplePhase + idx / 3f) % 1f
                        val r = baseR + (maxR - baseR) * p
                        val alpha = (1f - p) * (1f - p) * 0.42f
                        drawCircle(
                            color = accentColor.copy(alpha = alpha),
                            radius = r,
                            center = center,
                            style = Stroke(width = (1.6f + (1f - p) * 1.4f).dp.toPx())
                        )
                    }
                    // Soft translucent halo right outside the avatar edge
                    drawCircle(
                        color = Color.White.copy(alpha = 0.12f),
                        radius = baseR + 6.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .clip(CircleShape)
                        .border(2.5.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    OurCallAvatar(
                        username = displayName,
                        isOnline = true,
                        deviceId = callState.peerDeviceId,
                        size = 128.dp
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Caller Name
            Text(
                text = displayName,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            if (callState.peerUsername.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "@${callState.peerUsername}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.15.sp
                    ),
                    color = Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Incoming Call Type Badge Pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accentColor.copy(alpha = 0.16f))
                    .border(1.dp, accentColor.copy(alpha = 0.36f), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .graphicsLayer { alpha = dotAlpha }
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Icon(
                    imageVector = if (isVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isVideo) {
                        stringResource(R.string.incoming_video_call)
                    } else {
                        stringResource(R.string.incoming_audio_call)
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.weight(1.25f))

            // Frosted Bottom Action Dock (Decline / Accept)
            Row(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(40.dp))
                    .background(Color.Black.copy(alpha = 0.38f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(40.dp))
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Decline Control
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .springPressScale(pressedScale = 0.88f, onClick = onDecline)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFFF87171), CallCrimsonDark)
                                )
                            )
                            .semantics {
                                role = Role.Button
                                contentDescription = declineLabel
                            }
                            .testTag("decline_call_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CallEnd,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Text(
                        text = declineLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = Color.White.copy(alpha = 0.88f)
                    )
                }

                // Subtle center indicator dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 22.dp)
                ) {
                    repeat(3) { idx ->
                        val p = ((ripplePhase * 2f) - idx * 0.25f).let { ((it % 1f) + 1f) % 1f }
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .graphicsLayer { alpha = 0.2f + 0.55f * (1f - p) }
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }
                }

                // Accept Control with pulsing sonar ring
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .graphicsLayer {
                                    val s = 1f + acceptPulse * 0.42f
                                    scaleX = s
                                    scaleY = s
                                    alpha = (1f - acceptPulse) * 0.48f
                                }
                                .clip(CircleShape)
                                .background(CallAcceptGreen)
                        )
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .springPressScale(pressedScale = 0.88f, onClick = onAccept)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(Color(0xFF34D399), CallAcceptGreen)
                                    )
                                )
                                .semantics {
                                    role = Role.Button
                                    contentDescription = acceptLabel
                                }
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
                    Text(
                        text = acceptLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = Color.White.copy(alpha = 0.92f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

/**
 * Smooth animated full-screen Call Ended view displaying:
 * - Graceful staggered entrance (backdrop fade, avatar spring, status badge pop, text glide)
 * - Outcome-tinted ambient gradient (calm emerald for completed talks, muted crimson for missed/declined)
 * - Animated settling ring arc around the caller avatar
 * - Prominent talk duration pill (exact MM:SS or Xh Ym Zs when talked > 0s)
 * - Subtle shrinking progress bar before returning cleanly to the app (or tap to dismiss immediately)
 */
@Composable
fun ProfessionalCallEndedOverlay(
    callState: ActiveCallUiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reason = callState.endReasonMessage?.trim().orEmpty()
    val reasonLower = reason.lowercase()
    val didTalk = callState.elapsedSeconds > 0L
    val isMissedOrRejected = !didTalk && (
        reasonLower.contains("reject") ||
            reasonLower.contains("declin") ||
            reasonLower.contains("busy") ||
            reasonLower.contains("missed") ||
            reasonLower.contains("no answer") ||
            reasonLower.contains("lost")
        )

    val statusTitle = when {
        reasonLower.contains("busy") -> "Line Busy"
        reasonLower.contains("reject") || reasonLower.contains("declin") -> "Call Declined"
        reasonLower.contains("missed") -> "Missed Call"
        reasonLower.contains("no answer") -> "No Answer"
        reasonLower.contains("lost") -> "Connection Lost"
        else -> "Call Ended"
    }

    val statusDetail = when {
        reason.isNotBlank() && !reason.equals(statusTitle, ignoreCase = true) && !reason.equals("Call ended", ignoreCase = true) -> reason
        didTalk -> if (callState.callType == CallType.VIDEO) "Video call completed" else "Voice call completed"
        else -> if (callState.callType == CallType.VIDEO) "Video call" else "Voice call"
    }

    val accentColor = when {
        didTalk -> EmeraldPrimaryDark
        isMissedOrRejected -> CallCrimsonDark
        else -> Color(0xFF64748B)
    }
    val glowTop = when {
        didTalk -> Color(0xFF062E25)
        isMissedOrRejected -> Color(0xFF2D0D12)
        else -> Color(0xFF111820)
    }

    val bgAlpha = remember { Animatable(0f) }
    val avatarScale = remember { Animatable(0.84f) }
    val arcProgress = remember { Animatable(0f) }
    val badgeScale = remember { Animatable(0f) }
    val infoAlpha = remember { Animatable(0f) }
    val infoOffsetY = remember { Animatable(18f) }
    val exitTimerProgress = remember { Animatable(1f) }

    LaunchedEffect(callState.callId, reason) {
        bgAlpha.snapTo(0f)
        avatarScale.snapTo(0.84f)
        arcProgress.snapTo(0f)
        badgeScale.snapTo(0f)
        infoAlpha.snapTo(0f)
        infoOffsetY.snapTo(18f)
        exitTimerProgress.snapTo(1f)

        launch { bgAlpha.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
        launch {
            avatarScale.animateTo(
                1f,
                spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
            )
        }
        launch { arcProgress.animateTo(1f, tween(680, easing = FastOutSlowInEasing)) }
        launch {
            delay(110L)
            badgeScale.animateTo(
                1f,
                spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
            )
        }
        launch {
            delay(160L)
            launch { infoAlpha.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
            launch { infoOffsetY.animateTo(0f, tween(380, easing = FastOutSlowInEasing)) }
        }
        launch {
            exitTimerProgress.animateTo(0f, tween(2750, easing = LinearEasing))
        }
    }

    val displayName = callState.peerUsername.ifBlank { "Peer" }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(glowTop, Color(0xFF0A0F14), CallBackdropBottom)
                )
            )
            .graphicsLayer { alpha = bgAlpha.value }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .testTag("call_ended_overlay")
    ) {
        // Soft radial ambient glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.41f)
            val radius = size.minDimension * 0.58f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.2f),
                        accentColor.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(22.dp))

            // Quiet Call Type Header
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.07f))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (callState.callType == CallType.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (callState.callType == CallType.VIDEO) "Video Call" else "Voice Call",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color.White.copy(alpha = 0.78f)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Animated Avatar with Settling Arc Ring + Outcome Badge
            Box(
                modifier = Modifier
                    .size(148.dp)
                    .graphicsLayer {
                        scaleX = avatarScale.value
                        scaleY = avatarScale.value
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 3.dp.toPx()
                    val inset = strokeW / 2f + 4.dp.toPx()
                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    // Subtle base track
                    drawArc(
                        color = Color.White.copy(alpha = 0.08f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW)
                    )
                    // Animated settling arc
                    drawArc(
                        color = accentColor.copy(alpha = 0.85f),
                        startAngle = -90f,
                        sweepAngle = 360f * arcProgress.value,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(116.dp)
                        .clip(CircleShape)
                        .graphicsLayer { alpha = if (didTalk) 0.94f else 0.86f },
                    contentAlignment = Alignment.Center
                ) {
                    OurCallAvatar(
                        username = displayName,
                        isOnline = false,
                        deviceId = callState.peerDeviceId,
                        size = 116.dp
                    )
                }

                // Corner Status Badge
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 8.dp)
                        .graphicsLayer {
                            scaleX = badgeScale.value
                            scaleY = badgeScale.value
                        }
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (didTalk) CallCrimsonDark else accentColor)
                        .border(3.dp, Color(0xFF0A0F14), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isMissedOrRejected && !reasonLower.contains("busy")) {
                            Icons.Filled.PhoneMissed
                        } else {
                            Icons.Filled.CallEnd
                        },
                        contentDescription = statusTitle,
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Staggered Title, Detail & Talk Duration Pill
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = infoAlpha.value
                    translationY = infoOffsetY.value
                }
            ) {
                Text(
                    text = statusTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (statusDetail.isNotBlank() && !statusDetail.equals("Video call", ignoreCase = true) && !statusDetail.equals("Voice call", ignoreCase = true)) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = statusDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.58f),
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Talk Duration Glass Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(accentColor.copy(alpha = if (didTalk) 0.16f else 0.12f))
                        .border(
                            1.dp,
                            accentColor.copy(alpha = if (didTalk) 0.42f else 0.28f),
                            RoundedCornerShape(18.dp)
                        )
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = if (didTalk) OnlinePulseGreen else Color.White.copy(alpha = 0.68f),
                        modifier = Modifier.size(18.dp)
                    )
                    if (didTalk) {
                        Text(
                            text = "Talked for",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = formatTalkDuration(callState.elapsedSeconds),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = if (isMissedOrRejected) "Not connected" else "00:00",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = if (isMissedOrRejected) null else MonoFontFamily,
                                fontWeight = FontWeight.Medium
                            ),
                            color = Color.White.copy(alpha = 0.76f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1.25f))

            // Smooth Auto-Return Progress Bar + Optional Instant Done Pill
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = infoAlpha.value }
            ) {
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(exitTimerProgress.value.coerceIn(0f, 1f))
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(accentColor.copy(alpha = 0.85f))
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Close call ended screen"
                        }
                        .testTag("dismiss_call_ended_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Done",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}
