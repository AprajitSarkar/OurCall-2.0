package com.example.ui.components

import android.app.Activity
import android.os.Build
import android.view.Display
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chat.AvatarStore
import com.example.p2p.PeerPresenceState
import com.example.ui.theme.OnlinePulseGreen
import com.example.ui.theme.PeerAvatarPalettes
import com.example.ui.theme.PresenceAwayAmber
import kotlin.math.abs

/**
 * Configures the Android Activity window to unlock the highest display refresh rate
 * supported by the hardware (e.g., 90Hz, 120Hz, 144Hz, 165Hz) at native screen resolution.
 */
object HighRefreshRateHelper {

    fun enableMaxRefreshRate(activity: Activity): Float {
        return try {
            val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display
            } else {
                @Suppress("DEPRECATION")
                activity.windowManager.defaultDisplay
            }
            val currentMode = display?.mode ?: return 60f
            val bestMode = display.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: display.supportedModes.maxByOrNull { it.refreshRate }
                ?: currentMode

            val applyMode = {
                val lp = activity.window.attributes
                if (lp.preferredDisplayModeId != bestMode.modeId || lp.preferredRefreshRate != bestMode.refreshRate) {
                    lp.preferredDisplayModeId = bestMode.modeId
                    lp.preferredRefreshRate = bestMode.refreshRate
                    activity.window.attributes = lp
                }
            }
            applyMode()
            activity.window.decorView.post {
                runCatching { applyMode() }
            }
            bestMode.refreshRate
        } catch (_: Exception) {
            60f
        }
    }
}

/**
 * GPU-accelerated 120Hz+ tactile spring press scale modifier without layout thrashing.
 */
fun Modifier.springPressScale(
    pressedScale: Float = 0.94f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.68f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "spring_press_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Signal / WhatsApp-style refined deterministic gradient monogram avatar with smooth
 * online presence indicator ring.
 */
@Composable
fun OurCallAvatar(
    username: String,
    isOnline: Boolean,
    size: Dp = 50.dp,
    modifier: Modifier = Modifier,
    deviceId: String? = null,
    isSelf: Boolean = false,
    presenceState: PeerPresenceState? = null
) {
    val context = LocalContext.current
    val myAvatarVer by AvatarStore.myAvatarVersion.collectAsState()
    val peerAvatarVersions by AvatarStore.peerAvatarVersions.collectAsState()

    val resolvedPeerId = remember(deviceId, username, isSelf, peerAvatarVersions) {
        if (isSelf) null else (deviceId?.takeIf { it.isNotBlank() } ?: AvatarStore.resolveDeviceIdForUsername(username))
    }
    val relevantVersion = if (isSelf) {
        myAvatarVer
    } else {
        resolvedPeerId?.let { peerAvatarVersions[it] } ?: 0L
    }
    val avatarBitmap = remember(isSelf, resolvedPeerId, relevantVersion) {
        val file = when {
            isSelf -> AvatarStore.getMyAvatarFile(context)
            !resolvedPeerId.isNullOrBlank() -> AvatarStore.getPeerAvatarFile(context, resolvedPeerId)
            else -> null
        }
        if (file != null) AvatarStore.loadCachedBitmap(file, relevantVersion) else null
    }

    val avatarImageBitmap = remember(avatarBitmap) {
        avatarBitmap?.asImageBitmap()
    }

    val initials = remember(username) {
        val cleaned = username.trim()
        if (cleaned.isEmpty()) "O"
        else cleaned.split('_', ' ', '-').filter { it.isNotEmpty() }.let { parts ->
            if (parts.size >= 2) "${parts[0].first()}${parts[1].first()}".uppercase()
            else cleaned.take(2).uppercase()
        }
    }
    val palette = remember(username) {
        val idx = abs(username.lowercase().hashCode()) % PeerAvatarPalettes.size
        PeerAvatarPalettes[idx]
    }

    Box(modifier = modifier.size(size)) {
        if (avatarImageBitmap != null) {
            Image(
                bitmap = avatarImageBitmap,
                contentDescription = "$username profile photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(colors = listOf(palette.first, palette.second))
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = (size.value * 0.36f).sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.3.sp
                    ),
                    color = Color.White
                )
            }
        }
        val effectivePresence = presenceState ?: if (isOnline) PeerPresenceState.ONLINE else PeerPresenceState.OFFLINE
        if (effectivePresence != PeerPresenceState.OFFLINE) {
            val dotColor = if (effectivePresence == PeerPresenceState.AWAY) PresenceAwayAmber else OnlinePulseGreen
            Box(
                modifier = Modifier
                    .size((size.value * 0.28f).dp.coerceAtLeast(13.dp))
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(2.2.dp, MaterialTheme.colorScheme.background, CircleShape)
            )
        }
    }
}

/**
 * Subtle breathing emerald dot for live E2EE / Wi-Fi active state.
 */
@Composable
fun BreathingStatusDot(
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "status_dot")
    val alpha by infinite.animateFloat(
        initialValue = if (active) 0.5f else 0.4f,
        targetValue = if (active) 1f else 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_alpha"
    )
    Box(
        modifier = modifier
            .size(8.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(CircleShape)
            .background(if (active) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant)
    )
}

/**
 * Native 0.5dp hairline inset divider (Signal / WhatsApp list rhythm).
 */
@Composable
fun HairlineDivider(
    startIndent: Dp = 78.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}
