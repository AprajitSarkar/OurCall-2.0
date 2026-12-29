package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.call.InCallMediaKind
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.location.LocationGeoUtils
import com.example.location.LocationMessagePayload
import com.example.ui.components.LinkifiedChatText
import com.example.ui.components.rememberChatLinkColor
import com.example.ui.theme.CallHudGlassBorder
import com.example.ui.theme.OnlinePulseGreen
import com.example.ui.theme.ReadReceiptBlue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Transparent In-Call Silent Mode Chat Overlay:
 * - Background is 100% clear live video (zero scrim / zero darkening).
 * - Displays ONLY messages sent or received during the current call's silent session.
 * - Incoming peer messages appear on the left like live comments; outgoing on the right.
 * - Includes compact `+` attach strip for Live Location, Clipboard, Photo, Video, Audio, and Files.
 */
@Composable
fun InCallSilentChatOverlay(
    messages: List<ChatMessageEntity>,
    sessionStartedAtMillis: Long,
    isPeerTyping: Boolean,
    draftText: String,
    onDraftTextChange: (String) -> Unit,
    onSendText: (String) -> Unit,
    onOpenLocationPicker: () -> Unit,
    onOpenClipboardShare: () -> Unit,
    onPickMedia: (InCallMediaKind) -> Unit,
    onOpenLocationMessage: (ChatMessageEntity) -> Unit,
    onAttachMenuOpenChanged: (Boolean) -> Unit,
    onTapBackground: () -> Unit,
    onMarkRead: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    var showAttachStrip by remember { mutableStateOf(false) }

    LaunchedEffect(showAttachStrip) {
        onAttachMenuOpenChanged(showAttachStrip)
    }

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

    val reversedSessionMessages = remember(sessionMessages) { sessionMessages.asReversed() }

    LaunchedEffect(sessionMessages.size) {
        onMarkRead()
    }

    val bottomInsets = WindowInsets.navigationBars
        .union(WindowInsets.ime)
        .only(WindowInsetsSides.Bottom)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .statusBarsPadding()
            .windowInsetsPadding(bottomInsets)
            .testTag("in_call_silent_chat_overlay"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 100% Clear Live Video + Current-Session Messages ONLY (floating typing pill never shifts messages!)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = {
                            if (showAttachStrip) {
                                showAttachStrip = false
                            } else {
                                onTapBackground()
                            }
                        })
                    },
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 56.dp, bottom = 34.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)
            ) {
                items(reversedSessionMessages, key = { it.messageId }) { msg ->
                    SilentChatBubble(
                        msg = msg,
                        timeFmt = timeFmt,
                        onOpenLocation = { onOpenLocationMessage(msg) },
                        onTapPlainText = {
                            if (showAttachStrip) {
                                showAttachStrip = false
                            } else {
                                onTapBackground()
                            }
                        }
                    )
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isPeerTyping,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 4.dp)
            ) {
                SilentTypingIndicatorBubble()
            }
        }

        // Expandable Translucent Quick-Attach Strip (Live Location, Clipboard, Photo, Video, Audio, File)
        AnimatedVisibility(
            visible = showAttachStrip,
            enter = fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            Surface(
                color = Color(0xB30D1518),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .widthIn(max = 392.dp)
                    .fillMaxWidth()
                    .border(1.dp, CallHudGlassBorder, RoundedCornerShape(22.dp))
                    .testTag("silent_chat_attach_strip")
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SilentAttachActionItem(
                        icon = Icons.Filled.ShareLocation,
                        label = "Location",
                        accent = OnlinePulseGreen,
                        testTag = "silent_attach_location",
                        onClick = {
                            showAttachStrip = false
                            onOpenLocationPicker()
                        }
                    )
                    SilentAttachActionItem(
                        icon = Icons.Filled.ContentPaste,
                        label = "Clipboard",
                        accent = Color(0xFF38BDF8),
                        testTag = "silent_attach_clipboard",
                        onClick = {
                            showAttachStrip = false
                            onOpenClipboardShare()
                        }
                    )
                    SilentAttachActionItem(
                        icon = Icons.Filled.Image,
                        label = "Photo",
                        accent = Color(0xFFA78BFA),
                        testTag = "silent_attach_photo",
                        onClick = {
                            showAttachStrip = false
                            onPickMedia(InCallMediaKind.IMAGE)
                        }
                    )
                    SilentAttachActionItem(
                        icon = Icons.Filled.Videocam,
                        label = "Video",
                        accent = Color(0xFFF472B6),
                        testTag = "silent_attach_video",
                        onClick = {
                            showAttachStrip = false
                            onPickMedia(InCallMediaKind.VIDEO)
                        }
                    )
                    SilentAttachActionItem(
                        icon = Icons.Filled.Audiotrack,
                        label = "Audio",
                        accent = Color(0xFFFBBF24),
                        testTag = "silent_attach_audio",
                        onClick = {
                            showAttachStrip = false
                            onPickMedia(InCallMediaKind.AUDIO)
                        }
                    )
                    SilentAttachActionItem(
                        icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                        label = "File",
                        accent = Color(0xFF34D399),
                        testTag = "silent_attach_file",
                        onClick = {
                            showAttachStrip = false
                            onPickMedia(InCallMediaKind.FILE)
                        }
                    )
                }
            }
        }

        // Exact same footprint & position as MorphingCallDock: Attach + Text Field + Send Button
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
                        .padding(start = 9.dp, end = 9.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // + Attach / Close button (48dp touch target)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (showAttachStrip) OnlinePulseGreen.copy(alpha = 0.24f)
                                else Color.White.copy(alpha = 0.10f)
                            )
                            .clickable { showAttachStrip = !showAttachStrip }
                            .testTag("silent_chat_attach_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (showAttachStrip) Icons.Filled.Close else Icons.Filled.Add,
                            contentDescription = if (showAttachStrip) "Close attachments" else "Share location, clipboard, or media",
                            tint = if (showAttachStrip) OnlinePulseGreen else Color.White
                        )
                    }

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
                                    showAttachStrip = false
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
private fun SilentAttachActionItem(
    icon: ImageVector,
    label: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.18f))
                .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.90f),
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun SilentChatBubble(
    msg: ChatMessageEntity,
    timeFmt: SimpleDateFormat,
    onOpenLocation: () -> Unit,
    onTapPlainText: () -> Unit
) {
    val isLocationMsg = msg.messageType == ChatMessageType.LOCATION.name ||
        msg.messageType == ChatMessageType.LIVE_LOCATION.name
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
                if (loc?.isLiveActive() == true) {
                    val dur = LocationGeoUtils.formatRemainingTime(loc.remainingMillis(), loc.isAlwaysLive)
                    "Live location ($dur) • Tap map"
                } else {
                    "Live location ended • Tap map"
                }
            }
            ChatMessageType.LOCATION.name -> "Shared location • Tap map"
            else -> msg.textContent
        }
    }

    val bubbleShape = RoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomStart = if (msg.isOutgoing) 16.dp else 4.dp,
        bottomEnd = if (msg.isOutgoing) 4.dp else 16.dp
    )

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = align) {
        Surface(
            color = bubbleColor,
            shape = bubbleShape,
            modifier = Modifier
                .widthIn(min = 96.dp, max = 304.dp)
                .clip(bubbleShape)
                .then(
                    if (isLocationMsg) Modifier.clickable(onClick = onOpenLocation)
                    else Modifier
                )
                .border(
                    width = 0.6.dp,
                    color = if (isLocationMsg) OnlinePulseGreen.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f),
                    shape = bubbleShape
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isLocationMsg) {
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
                    LinkifiedChatText(
                        text = displayText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor,
                        linkColor = rememberChatLinkColor(onTranslucentDarkBubble = true),
                        onPlainTextClick = onTapPlainText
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
                            ChatDeliveryStatus.READ.name -> Icons.Filled.DoneAll to ReadReceiptBlue
                            ChatDeliveryStatus.DELIVERED.name -> Icons.Filled.DoneAll to textColor.copy(alpha = 0.72f)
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
