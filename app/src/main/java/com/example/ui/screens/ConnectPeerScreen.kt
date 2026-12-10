package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.CallType
import com.example.data.local.FriendEntity
import com.example.p2p.DiscoveredPeer
import com.example.p2p.InternetSignalingRelay
import com.example.ui.InviteSessionUiState
import com.example.ui.components.HairlineDivider
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.TappableQrCode
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pair & Room tab:
 * - Collapsible "Pair Device" card (collapsed by default) with 5-digit code + Tappable QR (tap to enlarge),
 *   plus 5-digit entry and QR scan.
 * - Collapsible "Join or Create Room" card (collapsed by default) — creating/joining immediately opens
 *   RoomLobbyScreen showing the Room Code + tappable Room QR.
 * - Collapsible "Recent Connectivity" section (collapsed by default) showing pairing direction
 *   and 1-tap Chat & Video Call actions.
 * - Direct Cross-Network serverless WebRTC Call Invite with tappable QR.
 */
@Composable
fun ConnectPeerPane(
    discoveredPeers: List<DiscoveredPeer>,
    friends: List<FriendEntity>,
    isLocalActive: Boolean,
    myUsername: String = "",
    myPairCode: String,
    myPairQrUri: String,
    inviteState: InviteSessionUiState,
    onRegeneratePairCode: () -> Unit,
    onPairWithCode: (String) -> Unit,
    onOpenQrScanner: () -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onOpenChat: (FriendEntity) -> Unit,
    onVideoCall: (FriendEntity) -> Unit,
    onSendFriendRequest: (DiscoveredPeer) -> Unit,
    onGenerateInvite: (CallType) -> Unit,
    onSubmitInviteCode: (String) -> Unit,
    onAcceptScannedOffer: () -> Unit,
    onDismissScannedOffer: () -> Unit,
    onResetInvite: () -> Unit,
    onCopyFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var pairDeviceExpanded by remember { mutableStateOf(false) }
    var roomExpanded by remember { mutableStateOf(false) }
    var recentExpanded by remember { mutableStateOf(false) }
    var friendCodeInput by remember { mutableStateOf("") }
    var roomCodeInput by remember { mutableStateOf("") }
    var pastedInviteCode by remember { mutableStateOf("") }

    val recentFriends = remember(friends) {
        friends.sortedByDescending { it.addedAt }.take(12)
    }
    val discoveredIds = remember(discoveredPeers) { discoveredPeers.map { it.deviceId }.toSet() }
    val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    // Accept/Reject confirmation for scanned WebRTC call offer
    inviteState.pendingScannedOffer?.let { offer ->
        AlertDialog(
            onDismissRequest = onDismissScannedOffer,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Accept Encrypted Call?") },
            text = {
                Text(
                    text = "${offer.username} invited you to a direct ${
                        if (offer.callType == CallType.VIDEO) "Video" else "Voice"
                    } call. Accepting adds ${offer.username} to your Friends list and generates a signed Reply Code.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = onAcceptScannedOffer,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("accept_invite_offer_button")
                ) {
                    Text(stringResource(R.string.action_accept))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = onDismissScannedOffer,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(stringResource(R.string.action_reject))
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Collapsible Pair Device Card (Clean non-swiping layout + Tappable Enlarge QR)
            item(key = "pair_device_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pairDeviceExpanded = !pairDeviceExpanded }
                                .padding(horizontal = 18.dp, vertical = 16.dp)
                                .testTag("pair_device_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QrCode2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Pair Device",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "@username, 5-digit code, or QR • Works on Wi-Fi & internet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (pairDeviceExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (pairDeviceExpanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = pairDeviceExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                HairlineDivider(startIndent = 0.dp)

                                // 5-Digit Pair Code Card
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (myUsername.isNotBlank()) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .clickable {
                                                        clipboard.setText(AnnotatedString("@$myUsername"))
                                                        onCopyFeedback("Username @$myUsername copied")
                                                    }
                                                    .testTag("permanent_username_chip")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "Permanent ID: @$myUsername",
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                        color = MaterialTheme.colorScheme.primary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Filled.ContentCopy,
                                                        contentDescription = "Copy username",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Text(
                                            text = "YOUR 5-DIGIT PAIR CODE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = myPairCode,
                                            style = MaterialTheme.typography.displaySmall.copy(
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 6.sp
                                            ),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FilledTonalButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(myPairCode))
                                                    onCopyFeedback("Pair code $myPairCode copied")
                                                },
                                                shape = RoundedCornerShape(50),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("copy_pair_code_button")
                                            ) {
                                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = "Copy",
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            FilledTonalButton(
                                                onClick = onRegeneratePairCode,
                                                shape = RoundedCornerShape(50),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("new_pair_code_button")
                                            ) {
                                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = "New",
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    val shareText = buildString {
                                                        append("Pair with me on OurCall\n")
                                                        if (myUsername.isNotBlank()) append("Username: @$myUsername\n")
                                                        append("5-Digit Code: $myPairCode")
                                                        if (myPairQrUri.isNotBlank()) append("\n$myPairQrUri")
                                                    }
                                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_SUBJECT, "Pair with me on OurCall")
                                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                                    }
                                                    val chooser = Intent.createChooser(shareIntent, "Share OurCall Invite").apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                    val launched = runCatching {
                                                        context.startActivity(chooser)
                                                        true
                                                    }.getOrDefault(false)
                                                    if (!launched) {
                                                        clipboard.setText(AnnotatedString(shareText))
                                                        onCopyFeedback("Pair invite copied to clipboard")
                                                    }
                                                },
                                                shape = RoundedCornerShape(50),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("share_pair_code_button")
                                            ) {
                                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = "Share",
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        if (myPairQrUri.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            TappableQrCode(
                                                content = myPairQrUri,
                                                title = "Your Signed Pairing QR",
                                                subtitle = "Code $myPairCode • Scan from another OurCall device to pair E2EE keys",
                                                previewSize = 180.dp,
                                                showTapHint = true
                                            )
                                        }
                                    }
                                }

                                // Enter friend's 5-digit code OR permanent @username, or scan QR
                                val canSubmitPair = remember(friendCodeInput) {
                                    InternetSignalingRelay.isValidPairCode(friendCodeInput) ||
                                        InternetSignalingRelay.isValidUsernameKey(friendCodeInput)
                                }
                                fun submitFriendPair() {
                                    val candidate = friendCodeInput.trim()
                                    if (InternetSignalingRelay.isValidPairCode(candidate) ||
                                        InternetSignalingRelay.isValidUsernameKey(candidate)
                                    ) {
                                        onPairWithCode(candidate)
                                        friendCodeInput = ""
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = friendCodeInput,
                                        onValueChange = { next ->
                                            val cleaned = next.filterIndexed { idx, ch ->
                                                ch.isLetterOrDigit() || ch == '_' || (ch == '@' && idx == 0)
                                            }
                                            friendCodeInput = cleaned.take(25)
                                        },
                                        placeholder = {
                                            Text(
                                                text = "5-digit code or @username",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = { submitFriendPair() }),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("pair_five_digit_input")
                                    )
                                    Button(
                                        onClick = { submitFriendPair() },
                                        enabled = canSubmitPair,
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        modifier = Modifier
                                            .height(54.dp)
                                            .testTag("pair_submit_button")
                                    ) {
                                        Text("Pair", maxLines = 1, softWrap = false)
                                    }
                                    IconButton(
                                        onClick = onOpenQrScanner,
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer)
                                            .testTag("pair_scan_qr_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.QrCodeScanner,
                                            contentDescription = "Scan QR",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Collapsible Join or Create Room Card (Collapsed by default)
            item(key = "room_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { roomExpanded = !roomExpanded }
                                .padding(horizontal = 18.dp, vertical = 16.dp)
                                .testTag("room_lobby_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MeetingRoom,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Join or Create Room",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Shows Room Code & tappable Room QR instantly on create/join",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (roomExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (roomExpanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = roomExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                HairlineDivider(startIndent = 0.dp)
                                Button(
                                    onClick = onCreateRoom,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("create_room_button")
                                ) {
                                    Icon(Icons.Filled.MeetingRoom, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Create New Room Lobby")
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = roomCodeInput,
                                        onValueChange = { roomCodeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                                        placeholder = { Text("Enter Room Code") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            onJoinRoom(roomCodeInput)
                                            roomCodeInput = ""
                                        },
                                        enabled = roomCodeInput.length >= 4,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.height(54.dp)
                                    ) {
                                        Text("Join")
                                    }
                                    IconButton(
                                        onClick = onOpenQrScanner,
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.QrCodeScanner,
                                            contentDescription = "Scan Room QR",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Collapsible Recent Connectivity Card (Collapsed by default)
            item(key = "recent_connectivity_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { recentExpanded = !recentExpanded }
                                .padding(horizontal = 18.dp, vertical = 16.dp)
                                .testTag("recent_connectivity_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Recent Connectivity",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = if (recentFriends.isEmpty()) "No paired devices yet"
                                    else "${recentFriends.size} paired device(s) • Tap to view direction",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (recentExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (recentExpanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = recentExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HairlineDivider(startIndent = 0.dp)
                                if (recentFriends.isEmpty()) {
                                    Text(
                                        text = "Paired friends and room connections appear here with how you connected.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                } else {
                                    recentFriends.forEachIndexed { idx, friend ->
                                        val isOnline = friend.friendDeviceId in discoveredIds
                                        val sourceLabel = friend.pairingSource.ifBlank { "Paired E2EE" }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            OurCallAvatar(username = friend.username, isOnline = isOnline, size = 42.dp)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = friend.username,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "$sourceLabel • ${dateFmt.format(Date(friend.addedAt))}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(onClick = { onOpenChat(friend) }) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                                    contentDescription = "Chat with ${friend.username}",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            IconButton(onClick = { onVideoCall(friend) }) {
                                                Icon(
                                                    imageVector = Icons.Filled.Videocam,
                                                    contentDescription = "Video call ${friend.username}",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        if (idx < recentFriends.lastIndex) {
                                            HairlineDivider(startIndent = 52.dp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Direct Cross-Network Serverless WebRTC Call Invite
            item(key = "direct_call_invite_section") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "DIRECT CROSS-NETWORK CALL",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Start a zero-server WebRTC call across different networks with signed QR / Invite codes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onGenerateInvite(CallType.VIDEO) },
                                enabled = !inviteState.isGenerating,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("create_video_invite_button")
                            ) {
                                Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Video Invite")
                            }
                            FilledTonalButton(
                                onClick = { onGenerateInvite(CallType.AUDIO) },
                                enabled = !inviteState.isGenerating,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("create_audio_invite_button")
                            ) {
                                Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Voice Invite")
                            }
                        }

                        if (inviteState.isGenerating) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "Gathering P2P routes & signing keys…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        val activeCode = inviteState.generatedAnswerCode ?: inviteState.generatedOfferCode
                        if (!activeCode.isNullOrBlank()) {
                            val isReply = inviteState.generatedAnswerCode != null
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = if (isReply) "Show or send this Reply Code back" else "Share Invite QR, then scan their Reply",
                                    style = MaterialTheme.typography.titleSmall,
                                    textAlign = TextAlign.Center
                                )
                                TappableQrCode(
                                    content = activeCode,
                                    title = if (isReply) "Signed Reply QR" else "Encrypted Call Invite QR",
                                    subtitle = "Tap outside or Close when done scanning",
                                    previewSize = 196.dp,
                                    showTapHint = true
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(activeCode))
                                            onCopyFeedback("Signed code copied")
                                        },
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy Code")
                                    }
                                    TextButton(onClick = onResetInvite) {
                                        Text("Reset")
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = pastedInviteCode,
                            onValueChange = { pastedInviteCode = it },
                            placeholder = { Text("Paste PC1:… / ourcall://pair… / ourcall://room…") },
                            minLines = 2,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("paste_invite_code_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenQrScanner,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("scan_qr_button")
                            ) {
                                Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan QR")
                            }
                            Button(
                                onClick = {
                                    if (pastedInviteCode.isNotBlank()) {
                                        onSubmitInviteCode(pastedInviteCode)
                                        pastedInviteCode = ""
                                    }
                                },
                                enabled = pastedInviteCode.isNotBlank(),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("connect_invite_code_button")
                            ) {
                                Text("Connect")
                            }
                        }

                        inviteState.statusNote?.let {
                            Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        inviteState.errorNote?.let {
                            Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
