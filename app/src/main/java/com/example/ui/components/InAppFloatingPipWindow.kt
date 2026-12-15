package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.call.ActiveCallUiState
import com.example.call.CallPhase
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.VideoSink
import kotlin.math.roundToInt

/**
 * Draggable, corner-snapping In-App Floating Picture-in-Picture (PiP) Video Window.
 * Appears whenever a video call (or screen share) is minimized inside the app so the user
 * can navigate Home, Chats, QR & Pair, or Settings while still seeing the live video call.
 */
@Composable
fun InAppFloatingPipWindow(
    callState: ActiveCallUiState,
    eglBase: EglBase,
    onAddRemoteCameraSink: (VideoSink) -> Unit,
    onRemoveRemoteCameraSink: (VideoSink) -> Unit,
    onAddRemoteScreenSink: (VideoSink) -> Unit,
    onRemoveRemoteScreenSink: (VideoSink) -> Unit,
    onExpandCall: () -> Unit,
    onToggleMute: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val pipWidthDp = 136.dp
        val pipHeightDp = 194.dp
        val marginDp = 14.dp
        val topSafeDp = 86.dp // Leave room below status bar & Dynamic Island
        val bottomSafeDp = 104.dp // Leave room above bottom navigation bar

        val containerW = with(density) { maxWidth.toPx() }
        val containerH = with(density) { maxHeight.toPx() }
        val pipW = with(density) { pipWidthDp.toPx() }
        val pipH = with(density) { pipHeightDp.toPx() }
        val marginPx = with(density) { marginDp.toPx() }
        val minX = marginPx
        val maxX = (containerW - pipW - marginPx).coerceAtLeast(minX)
        val minY = with(density) { topSafeDp.toPx() }
        val maxY = (containerH - pipH - with(density) { bottomSafeDp.toPx() }).coerceAtLeast(minY)

        // Default anchor: bottom-right corner (familiar WhatsApp / FaceTime position)
        val offsetX = remember(callState.callId) { Animatable(maxX) }
        val offsetY = remember(callState.callId) { Animatable(maxY) }

        LaunchedEffect(maxX, maxY) {
            offsetX.snapTo(offsetX.value.coerceIn(minX, maxX))
            offsetY.snapTo(offsetY.value.coerceIn(minY, maxY))
        }

        val showScreenStream = callState.hasRemoteScreenVideo
        val showCameraStream = !showScreenStream && callState.hasRemoteVideo && callState.peerTelemetry.isCameraEnabled

        Surface(
            color = Color(0xFF0A1014),
            shape = RoundedCornerShape(22.dp),
            shadowElevation = 18.dp,
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                .size(width = pipWidthDp, height = pipHeightDp)
                .border(
                    width = 1.4.dp,
                    color = OnlinePulseGreen.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(22.dp)
                )
                .clip(RoundedCornerShape(22.dp))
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
                            val midX = (minX + maxX) / 2f
                            val midY = (minY + maxY) / 2f
                            val targetX = if (offsetX.value < midX) minX else maxX
                            val targetY = if (offsetY.value < midY) minY else maxY
                            val spec = spring<Float>(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            scope.launch { offsetX.animateTo(targetX, spec) }
                            scope.launch { offsetY.animateTo(targetY, spec) }
                        }
                    )
                }
                .clickable(onClick = onExpandCall)
                .testTag("in_app_floating_pip_window")
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    showScreenStream -> {
                        key("${callState.callId}_inapp_pip_screen") {
                            WebRtcTextureView(
                                eglBase = eglBase,
                                mirror = false,
                                fitInside = true,
                                onAttachSink = onAddRemoteScreenSink,
                                onDetachSink = onRemoveRemoteScreenSink,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    showCameraStream -> {
                        key("${callState.callId}_inapp_pip_camera") {
                            WebRtcTextureView(
                                eglBase = eglBase,
                                mirror = false,
                                fitInside = false,
                                onAttachSink = onAddRemoteCameraSink,
                                onDetachSink = onRemoveRemoteCameraSink,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF10221C), Color(0xFF0A1115))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OurCallAvatar(
                                    username = callState.peerUsername,
                                    isOnline = callState.phase == CallPhase.CONNECTED,
                                    size = 54.dp
                                )
                                Text(
                                    text = if (callState.phase == CallPhase.CONNECTED) "Camera off" else "Connecting…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }
                }

                // Subtle top scrim with live dot + peer name + expand icon
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(OnlinePulseGreen)
                        )
                        Text(
                            text = callState.peerUsername,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.OpenInFull,
                        contentDescription = "Expand call",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Compact translucent bottom action row: Mute + End Call
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (callState.isMuted) Color.White else Color.Black.copy(alpha = 0.45f)
                            )
                            .clickable(onClick = onToggleMute)
                            .testTag("in_app_pip_mute_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = if (callState.isMuted) "Unmute" else "Mute",
                            tint = if (callState.isMuted) Color.Black else Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(CallCrimsonDark)
                            .clickable(onClick = onEndCall)
                            .testTag("in_app_pip_end_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CallEnd,
                            contentDescription = "End call",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}
