package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.OnlinePulseGreen

data class ToastNotification(
    val id: Long = System.nanoTime(),
    val message: String
)

/**
 * Modern dark glassmorphic floating pill toast rendered above all screens (including ActiveCallScreen).
 * Never queues a backlog: each new message immediately replaces the previous one and auto-dismisses cleanly.
 */
@Composable
fun ModernFloatingToastHost(
    toast: ToastNotification?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    anchorBottom: Boolean = false
) {
    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn(spring(stiffness = 500f)) + slideInVertically(
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f)
        ) { if (anchorBottom) it else -it },
        exit = fadeOut(spring(stiffness = 520f)) + slideOutVertically(
            animationSpec = spring(stiffness = 500f)
        ) { if (anchorBottom) it else -it },
        modifier = if (anchorBottom) {
            modifier
                .navigationBarsPadding()
                .padding(bottom = 112.dp, start = 20.dp, end = 20.dp)
        } else {
            modifier
                .displayCutoutPadding()
                .padding(top = 56.dp, start = 20.dp, end = 20.dp)
        }
    ) {
        val current = toast ?: return@AnimatedVisibility
        val lower = current.message.lowercase()
        val isError = lower.contains("failed") ||
            lower.contains("error") ||
            lower.contains("unable") ||
            lower.contains("invalid") ||
            lower.contains("denied") ||
            lower.contains("interrupted") ||
            lower.contains("expired") ||
            lower.contains("mismatch") ||
            lower.contains("rejected") ||
            lower.contains("busy")
        val isSuccess = lower.contains("shared") ||
            lower.contains("saved") ||
            lower.contains("copied") ||
            lower.contains("reconnected") ||
            lower.contains("synced") ||
            lower.contains("started") ||
            lower.contains("enabled") ||
            lower.contains("turned on") ||
            lower.contains("flash on") ||
            lower.contains("linked") ||
            lower.contains("quality:")

        val accentColor = when {
            isError -> CallCrimsonDark
            isSuccess -> OnlinePulseGreen
            else -> Color(0xFF38BDF8)
        }
        val icon = when {
            isError -> Icons.Filled.ErrorOutline
            isSuccess -> Icons.Filled.CheckCircle
            else -> Icons.Filled.Info
        }

        Surface(
            color = Color(0xF0111822),
            shape = RoundedCornerShape(50),
            shadowElevation = 14.dp,
            modifier = Modifier
                .widthIn(min = 120.dp, max = 360.dp)
                .border(
                    width = 1.dp,
                    color = accentColor.copy(alpha = 0.42f),
                    shape = RoundedCornerShape(50)
                )
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onDismiss)
                .testTag("modern_floating_toast")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = current.message,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
