package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.p2p.IncomingChatBanner
import com.example.ui.theme.OnlinePulseGreen

/**
 * WhatsApp-style floating top heads-up message banner shown inside OurCall whenever a message
 * or missed call arrives for a chat the user isn't currently viewing.
 * Tap to jump directly into that conversation; swipe up or tap X to dismiss.
 */
@Composable
fun IncomingMessagePopupHost(
    banner: IncomingChatBanner?,
    onOpenChat: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = banner != null,
        enter = fadeIn(spring(stiffness = 500f)) + slideInVertically(
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f)
        ) { -it },
        exit = fadeOut(spring(stiffness = 520f)) + slideOutVertically(
            animationSpec = spring(stiffness = 500f)
        ) { -it },
        modifier = modifier
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(top = 10.dp, start = 14.dp, end = 14.dp)
    ) {
        val current = banner ?: return@AnimatedVisibility
        Surface(
            color = Color(0xF5121B22),
            shape = RoundedCornerShape(20.dp),
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .border(
                    width = 1.dp,
                    color = OnlinePulseGreen.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(20.dp)
                )
                .clip(RoundedCornerShape(20.dp))
                .pointerInput(current.id) {
                    var dragTotal = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            dragTotal += dragAmount
                            if (dragTotal < -36f) {
                                onDismiss()
                            }
                        }
                    )
                }
                .clickable {
                    onDismiss()
                    onOpenChat(current.peerDeviceId)
                }
                .testTag("incoming_message_popup_banner")
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OurCallAvatar(
                    username = current.peerUsername,
                    deviceId = current.peerDeviceId,
                    isOnline = true,
                    size = 42.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = current.peerUsername,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "now",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnlinePulseGreen,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    Text(
                        text = current.previewText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD5E1E8),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("incoming_message_popup_dismiss")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Dismiss notification",
                        tint = Color(0xFF9FB0BC),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
