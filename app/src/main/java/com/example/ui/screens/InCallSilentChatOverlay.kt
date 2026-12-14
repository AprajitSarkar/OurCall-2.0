package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.CallType
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.location.LocationMessagePayload
import com.example.ui.theme.CallHudGlassBorder
import com.example.ui.theme.OnlinePulseGreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Transparent In-Call Silent Mode Chat Overlay:
 * - Background is 100% clear live video (zero scrim / zero darkening).
 * - Displays ONLY messages sent or received during the current call's silent session (never old history).
 * - Incoming peer messages appear on the left side like live comments; outgoing on the right.
 * - Bottom bar matches the call dock footprint and contains ONLY the text field and Send button.
 */
@Composable
fun InCallSilentChatOverlay(
    messages: List<ChatMessageEntity>,
    sessionStartedAtMillis: Long,
    isPeerTyping: Boolean,
    draftText: String,
    onDraftTextChange: (String) -> Unit,
    onSendText: (String) -> Unit,
    onTapBackground: () -> Unit,
    onMarkRead: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    val sessionMessages = remember(messages, sessionStartedAtMillis) {
        if (sessionStartedAtMillis <= 0L) {
            emptyList()
        } else {
            messages.filter { msg ->
                msg.createdAt >= sessionStartedAtMillis &&
                    msg.messageType != ChatMessageType.CALL_LOG.name
            }
        }
    }

    LaunchedEffect(sessionMessages.size, isPeerTyping) {
        onMarkRead()
        val total = sessionMessages.size + if (isPeerTyping) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem((total - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("in_call_silent_chat_overlay"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 100% Clear Live Video + Current-Session Messages ONLY (left-side incoming, right-side outgoing)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Transparent)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onTapBackground() })
                },
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 56.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)
        ) {
            items(sessionMessages, key = { it.messageId }) { msg ->
                SilentChatBubble(msg = msg, timeFmt = timeFmt)
            }

            if (isPeerTyping) {
                item(key = "silent_typing_dots") {
                    SilentTypingIndicatorBubble()
                }
            }
        }

        // Exact same footprint & position as MorphingCallDock: ONLY Text Field + Send Button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = Color(0xA60D1518),
                shape = RoundedCornerShape(33.dp),
                modifier = Modifier
                    .widthIn(max = 392.dp)
                    .fillMaxWidth()
                    .heightIn(min = 66.dp)
                    .border(1.dp, CallHudGlassBorder, RoundedCornerShape(33.dp))
                    .testTag("silent_mode_input_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 9.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (draftText.isEmpty()) {
                            Text(
                                text = "Message",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.62f)
                            )
                        }
                        BasicTextField(
                            value = draftText,
                            onValueChange = onDraftTextChange,
                            maxLines = 3,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = Color.White
                            ),
                            cursorBrush = SolidColor(OnlinePulseGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("silent_chat_text_input")
                        )
                    }

                    val canSend = draftText.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (canSend) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            )
                            .clickable(enabled = canSend) {
                                val textToSend = draftText.trim()
                                if (textToSend.isNotEmpty()) {
                                    onSendText(textToSend)
                                }
                            }
                            .testTag("silent_chat_send_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send message",
                            tint = if (canSend) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.55f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SilentChatBubble(
    msg: ChatMessageEntity,
    timeFmt: SimpleDateFormat
) {
    val bubbleColor = if (msg.isOutgoing) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.74f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.74f)
    }
    val textColor = if (msg.isOutgoing) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val align = if (msg.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart

    val displayText = remember(msg.messageType, msg.textContent, msg.fileName, msg.isViewOnce, msg.isViewed) {
        when (msg.messageType) {
            ChatMessageType.TEXT.name -> msg.textContent
            ChatMessageType.IMAGE.name -> when {
                msg.isViewOnce && msg.isViewed -> "Expired photo"
                msg.isViewOnce -> "View-once photo"
                msg.textContent.isNotBlank() -> "Photo • ${msg.textContent}"
                else -> "Photo"
            }
            ChatMessageType.VIDEO.name -> when {
                msg.isViewOnce && msg.isViewed -> "Expired video"
                msg.isViewOnce -> "View-once video"
                msg.textContent.isNotBlank() -> "Video • ${msg.textContent}"
                else -> "Video"
            }
            ChatMessageType.VOICE_NOTE.name -> "Voice note"
            ChatMessageType.AUDIO.name -> "Audio • ${msg.fileName ?: "track"}"
            ChatMessageType.FILE.name -> "File • ${msg.fileName ?: "attachment"}"
            ChatMessageType.LIVE_LOCATION.name -> {
                val loc = LocationMessagePayload.fromJson(msg.textContent)
                if (loc?.isLiveActive() == true) "Live location" else "Live location ended"
            }
            ChatMessageType.LOCATION.name -> "Shared location"
            else -> msg.textContent
        }
    }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = align) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (msg.isOutgoing) 16.dp else 4.dp,
                bottomEnd = if (msg.isOutgoing) 4.dp else 16.dp
            ),
            modifier = Modifier
                .widthIn(min = 96.dp, max = 304.dp)
                .border(
                    width = 0.6.dp,
                    color = Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (msg.isOutgoing) 16.dp else 4.dp,
                        bottomEnd = if (msg.isOutgoing) 4.dp else 16.dp
                    )
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (msg.messageType == ChatMessageType.LOCATION.name || msg.messageType == ChatMessageType.LIVE_LOCATION.name) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = null,
                            tint = OnlinePulseGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = textColor
                        )
                    }
                } else {
                    Text(
                        text = displayText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = timeFmt.format(Date(msg.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.72f)
                    )
                    if (msg.isOutgoing) {
                        val (tickIcon, tickTint) = when (msg.deliveryStatus) {
                            ChatDeliveryStatus.DELIVERED.name -> Icons.Filled.DoneAll to OnlinePulseGreen
                            ChatDeliveryStatus.SENT.name -> Icons.Filled.Done to textColor.copy(alpha = 0.75f)
                            else -> Icons.Filled.Schedule to textColor.copy(alpha = 0.65f)
                        }
                        Icon(
                            imageVector = tickIcon,
                            contentDescription = null,
                            tint = tickTint,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SilentInlineCallLogPill(
    msg: ChatMessageEntity,
    timeFmt: SimpleDateFormat
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.68f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (msg.callType == CallType.VIDEO.name) Icons.Filled.Videocam else Icons.Filled.Call,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "${msg.textContent} • ${timeFmt.format(Date(msg.createdAt))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun SilentTypingIndicatorBubble() {
    val infinite = rememberInfiniteTransition(label = "silent_typing")
    val a1 by infinite.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "d1"
    )
    val a2 by infinite.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450, delayMillis = 150, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "d2"
    )
    val a3 by infinite.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450, delayMillis = 300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "d3"
    )

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.74f),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 16.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(a1, a2, a3).forEach { alpha ->
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(OnlinePulseGreen.copy(alpha = alpha))
                    )
                }
            }
        }
    }
}
