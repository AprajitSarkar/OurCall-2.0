package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.FriendEntity
import com.example.p2p.ActiveRoomLobby
import com.example.p2p.RoomParticipant
import com.example.ui.components.CustomAppStatusRow
import com.example.ui.components.HairlineDivider
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.TappableQrCode
import com.example.ui.components.springPressScale
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OurCallWallpaperCanvas

/**
 * Multi-participant Room Lobby screen (adaptive across Portrait and Landscape):
 * Immediately displays the Room Code and a tappable Room QR Code (taps pop up enlarged)
 * alongside live joined participants for 1-click encrypted Voice or Video calling.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoomLobbyScreen(
    room: ActiveRoomLobby,
    myDeviceId: String,
    onVoiceCallParticipant: (FriendEntity) -> Unit,
    onVideoCallParticipant: (FriendEntity) -> Unit,
    onLeaveRoom: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler { onLeaveRoom() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight
        val horizontalSafeInsets = WindowInsets.displayCutout
            .only(WindowInsetsSides.Horizontal)
            .union(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Horizontal))

        OurCallWallpaperCanvas(modifier = Modifier.fillMaxSize())

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.navigationBars.union(WindowInsets.navigationBarsIgnoringVisibility),
            topBar = {
                Column(modifier = Modifier.windowInsetsPadding(horizontalSafeInsets)) {
                    if (!isLandscape) {
                        CustomAppStatusRow()
                    }
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.88f)
                        ),
                        navigationIcon = {
                            IconButton(
                                onClick = onLeaveRoom,
                                modifier = Modifier.testTag("room_leave_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Leave room")
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = "Room ${room.roomCode}",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "${room.participants.size} participant(s) live",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(room.roomCode))
                                    onShowMessage("Room code ${room.roomCode} copied")
                                }
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy room code")
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .windowInsetsPadding(horizontalSafeInsets)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    ) {
                        RoomCodeQrCard(
                            room = room,
                            compactQr = true,
                            onCopyCode = {
                                clipboard.setText(AnnotatedString(room.roomCode))
                                onShowMessage("Room code ${room.roomCode} copied")
                            },
                            onShareRoom = {
                                val shareText = buildString {
                                    append("Join my OurCall Room: ${room.roomCode}")
                                    if (room.roomQrUri.isNotBlank()) {
                                        append("\n")
                                        append(room.roomQrUri)
                                    }
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share OurCall Room"))
                            },
                            onLeaveRoom = onLeaveRoom
                        )
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        itemsIndexed(room.participants, key = { _, p -> p.deviceId }) { idx, participant ->
                            RoomParticipantRow(
                                participant = participant,
                                isMe = participant.deviceId == myDeviceId,
                                isHost = participant.deviceId == room.hostDeviceId,
                                onVoiceCall = onVoiceCallParticipant,
                                onVideoCall = onVideoCallParticipant
                            )
                            if (idx < room.participants.lastIndex) {
                                HairlineDivider(startIndent = 78.dp)
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .windowInsetsPadding(horizontalSafeInsets),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        item {
                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                RoomCodeQrCard(
                                    room = room,
                                    compactQr = false,
                                    onCopyCode = {
                                        clipboard.setText(AnnotatedString(room.roomCode))
                                        onShowMessage("Room code ${room.roomCode} copied")
                                    },
                                    onShareRoom = {
                                        val shareText = buildString {
                                            append("Join my OurCall Room: ${room.roomCode}")
                                            if (room.roomQrUri.isNotBlank()) {
                                                append("\n")
                                                append(room.roomQrUri)
                                            }
                                        }
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share OurCall Room"))
                                    },
                                    onLeaveRoom = onLeaveRoom
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                        }

                        itemsIndexed(room.participants, key = { _, p -> p.deviceId }) { idx, participant ->
                            RoomParticipantRow(
                                participant = participant,
                                isMe = participant.deviceId == myDeviceId,
                                isHost = participant.deviceId == room.hostDeviceId,
                                onVoiceCall = onVoiceCallParticipant,
                                onVideoCall = onVideoCallParticipant
                            )
                            if (idx < room.participants.lastIndex) {
                                HairlineDivider(startIndent = 78.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomCodeQrCard(
    room: ActiveRoomLobby,
    compactQr: Boolean,
    onCopyCode: () -> Unit,
    onShareRoom: () -> Unit,
    onLeaveRoom: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compactQr) 14.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.MeetingRoom,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ROOM CODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = room.roomCode,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalButton(
                    onClick = onLeaveRoom,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Leave")
                }
            }

            if (room.roomQrUri.isNotBlank()) {
                TappableQrCode(
                    content = room.roomQrUri,
                    title = "Room ${room.roomCode} QR",
                    subtitle = "Scan from another phone (same Wi-Fi or internet) to join this room instantly",
                    previewSize = if (compactQr) 140.dp else 188.dp,
                    showTapHint = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onCopyCode,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Code")
                }
                FilledTonalButton(
                    onClick = onShareRoom,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share Room")
                }
            }
        }
    }
}

@Composable
private fun RoomParticipantRow(
    participant: RoomParticipant,
    isMe: Boolean,
    isHost: Boolean,
    onVoiceCall: (FriendEntity) -> Unit,
    onVideoCall: (FriendEntity) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        OurCallAvatar(username = participant.username, isOnline = true, size = 48.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isMe) "${participant.username} (You)" else participant.username,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Text(
                text = if (isHost) "Room Host • Ready" else "Connected in room",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!isMe) {
            val asFriend = FriendEntity(
                friendDeviceId = participant.deviceId,
                username = participant.username,
                publicKeyBase64 = participant.publicKeyBase64,
                safetyCode = "",
                lastHostAddress = participant.hostAddress,
                lastPort = participant.port
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .springPressScale { onVoiceCall(asFriend) },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Call, contentDescription = "Voice call", tint = MaterialTheme.colorScheme.primary)
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .springPressScale { onVideoCall(asFriend) },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Videocam, contentDescription = "Video call", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
