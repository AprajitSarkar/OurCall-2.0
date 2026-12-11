package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.p2p.ConnectivityBannerState
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.OnlinePulseGreen

/**
 * Top internet connectivity notice shown across all main screens (Friends, Chats, Calls, Settings).
 * Displays "No internet connection" while offline, switches automatically to "Online" when internet
 * returns, and smoothly hides itself after 2 seconds.
 */
@Composable
fun ConnectivityStatusBanner(
    state: ConnectivityBannerState,
    modifier: Modifier = Modifier
) {
    val isVisible = state != ConnectivityBannerState.HIDDEN
    val isOnlineState = state == ConnectivityBannerState.ONLINE_RECOVERED
    val containerColor by animateColorAsState(
        targetValue = if (isOnlineState) Color(0xFF14532D) else CallCrimsonDark,
        animationSpec = tween(220),
        label = "connectivity_banner_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (isOnlineState) OnlinePulseGreen else Color(0xFFFCA5A5),
        animationSpec = tween(220),
        label = "connectivity_banner_tint"
    )

    AnimatedVisibility(
        visible = isVisible,
        enter = expandVertically(animationSpec = tween(220)) + fadeIn(animationSpec = tween(180)),
        exit = shrinkVertically(animationSpec = tween(220)) + fadeOut(animationSpec = tween(180)),
        modifier = modifier
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(top = 6.dp)
    ) {
        Surface(
            color = containerColor.copy(alpha = 0.96f),
            shape = RoundedCornerShape(50),
            shadowElevation = 6.dp,
            modifier = Modifier.testTag(
                if (isOnlineState) "connectivity_banner_online" else "connectivity_banner_offline"
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isOnlineState) Icons.Filled.CloudDone else Icons.Filled.WifiOff,
                    contentDescription = if (isOnlineState) "Online" else "No internet connection",
                    tint = iconTint,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isOnlineState) "Online" else "No internet connection",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }
    }
}
