package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.example.p2p.PairingCodec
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
    var directCallExpanded by remember { mutableStateOf(false) }
    var recentExpanded by remember { mutableStateOf(false) }
    var friendCodeInput by remember { mutableStateOf("") }
    var roomCodeInput by remember { mutableStateOf("") }
    var pastedInviteCode by remember { mutableStateOf("") }

    // Auto-expand Direct Cross-Network Call when an active call invite/reply is generated
    LaunchedEffect(inviteState.isGenerating, inviteState.generatedOfferCode, inviteState.generatedAnswerCode) {
        if (inviteState.isGenerating ||
            !inviteState.generatedOfferCode.isNullOrBlank() ||
            !inviteState.generatedAnswerCode.isNullOrBlank()
        ) {
            directCallExpanded = true
        }
    }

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
            // 0. Direct Outside Pair Code Entry (always visible right at the top — zero scrolling/expanding)
            item(key = "quick_pair_entry_card") {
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
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "ENTER PAIR CODE OR @USERNAME",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Type a friend's 5-digit code or @username directly, or scan QR",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                textStyle = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submitFriendPair() }),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pair_five_digit_input")
                            )
                            Button(
                                onClick = { submitFriendPair() },
                                enabled = canSubmitPair,
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 18.dp),
                                modifier = Modifier
                                    .height(56.dp)
                                    .testTag("pair_submit_button")
                            ) {
                                Text(
                                    text = "Pair",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            IconButton(
                                onClick = onOpenQrScanner,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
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

            // 1. Bold Collapsible Pair Device Card (Your 5-Digit Code, @ID & Tappable Enlarge QR)
            item(key = "pair_device_card") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        )
                                    )
                                )
                                .clickable { pairDeviceExpanded = !pairDeviceExpanded }
                                .padding(horizontal = 16.dp, vertical = 16.dp)
                                .testTag("pair_device_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QrCode2,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Pair Device",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                )
                                Text(
                                    text = "Your 5-digit code, @ID & QR",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(myPairCode))
                                        onCopyFeedback("Pair code $myPairCode copied")
                                    }
                                    .testTag("pair_header_quick_copy_code")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = myPairCode,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 1.5.sp
                                        ),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copy pair code",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (pairDeviceExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (pairDeviceExpanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        AnimatedVisibility(visible = pairDeviceExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                HairlineDivider(startIndent = 0.dp)

                                // Bold 5-Digit Pair Code & QR Showcase Card
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(18.dp),
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        // 1. Bold QR Code FIRST when expanded
                                        if (myPairQrUri.isNotBlank()) {
                                            TappableQrCode(
                                                content = myPairQrUri,
                                                title = "Your Pairing QR",
                                                subtitle = "Tap QR to enlarge • Code $myPairCode",
                                                previewSize = 216.dp,
                                                showTapHint = true
                                            )
                                        }

                                        // 2. Permanent ID, 5-Digit Pair Code & Copy/New/Share BELOW the QR
                                        if (myUsername.isNotBlank()) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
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
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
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
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.2.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = myPairCode,
                                            style = MaterialTheme.typography.displaySmall.copy(
                                                fontSize = 38.sp,
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 7.sp
                                            ),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Button(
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
                                                    fontWeight = FontWeight.Bold,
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
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    val shareText = buildString {
                                                        append("Pair with me on OurCall — Code: $myPairCode")
                                                        if (myUsername.isNotBlank()) append(" (@$myUsername)")
                                                    }
                                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_SUBJECT, "Pair with me on OurCall")
                                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                                    }
                                                    val chooser = Intent.createChooser(shareIntent, "Share OurCall Code").apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                    val launched = runCatching {
                                                        context.startActivity(chooser)
                                                        true
                                                    }.getOrDefault(false)
                                                    if (!launched) {
                                                        clipboard.setText(AnnotatedString(myPairCode))
                                                        onCopyFeedback("Pair code $myPairCode copied")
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
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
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

            // 3. Collapsible Direct Cross-Network Call (Call Code Entry on Top, Create/Join on Expand)
            item(key = "direct_call_invite_section") {
                fun submitDirectCallCode() {
                    val trimmed = pastedInviteCode.trim()
                    if (trimmed.isNotBlank()) {
                        onSubmitInviteCode(trimmed)
                        pastedInviteCode = ""
                    }
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Collapsible Header Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { directCallExpanded = !directCallExpanded }
                                .padding(horizontal = 18.dp, vertical = 16.dp)
                                .testTag("direct_call_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Call,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Direct Cross-Network Call",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Enter a call code below or expand to create / join",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (directCallExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (directCallExpanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Always-visible Call Code Entry on Top (even when collapsed)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = pastedInviteCode,
                                    onValueChange = { pastedInviteCode = it },
                                    placeholder = {
                                        Text(
                                            text = "Enter 6-digit call code",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { submitDirectCallCode() }),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("paste_invite_code_input")
                                )
                                Button(
                                    onClick = { submitDirectCallCode() },
                                    enabled = pastedInviteCode.isNotBlank(),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    modifier = Modifier
                                        .height(54.dp)
                                        .testTag("connect_invite_code_button")
                                ) {
                                    Text(
                                        text = "Join",
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                IconButton(
                                    onClick = onOpenQrScanner,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .testTag("scan_qr_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.QrCodeScanner,
                                        contentDescription = "Scan Call QR",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            inviteState.statusNote?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            inviteState.errorNote?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        // Expanded Body: Create Call & Join Call Options + Active Bold Call QR
                        AnimatedVisibility(visible = directCallExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                HairlineDivider(startIndent = 0.dp)

                                Text(
                                    text = "CREATE CALL",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp
                                    ),
                                    color = MaterialTheme.colorScheme.primary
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
                                        Text("Video Call", maxLines = 1, softWrap = false)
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
                                        Text("Voice Call", maxLines = 1, softWrap = false)
                                    }
                                }

                                OutlinedButton(
                                    onClick = onOpenQrScanner,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("direct_call_join_qr_button")
                                ) {
                                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Join Call via QR Scan")
                                }

                                if (inviteState.isGenerating) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Text(
                                            text = "Creating encrypted call code & QR…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                val activeCode = inviteState.generatedAnswerCode ?: inviteState.generatedOfferCode
                                val activeShortCode = if (inviteState.generatedAnswerCode != null) {
                                    inviteState.shortAnswerCode
                                } else {
                                    inviteState.shortOfferCode
                                }
                                if (!activeCode.isNullOrBlank()) {
                                    val isReply = inviteState.generatedAnswerCode != null
                                    val copyableCode = activeShortCode?.takeIf { it.isNotBlank() } ?: activeCode
                                    val qrPayload = if (!activeShortCode.isNullOrBlank()) {
                                        PairingCodec.encodeCompactCallUri(activeShortCode)
                                    } else {
                                        activeCode
                                    }
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        TappableQrCode(
                                            content = qrPayload,
                                            title = if (isReply) "Reply Call QR" else "Direct Call QR",
                                            subtitle = if (!activeShortCode.isNullOrBlank()) {
                                                "Tap QR to enlarge • Code $activeShortCode"
                                            } else {
                                                "Tap QR to enlarge"
                                            },
                                            previewSize = 216.dp,
                                            showTapHint = true
                                        )
                                        Text(
                                            text = if (isReply) "Send this Reply Code back" else "Share this Call Code or QR, then enter their Reply",
                                            style = MaterialTheme.typography.titleSmall,
                                            textAlign = TextAlign.Center
                                        )
                                        if (!activeShortCode.isNullOrBlank()) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 12.dp, horizontal = 16.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = if (isReply) "6-DIGIT REPLY CODE" else "6-DIGIT CALL CODE",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    Text(
                                                        text = activeShortCode,
                                                        style = MaterialTheme.typography.headlineMedium.copy(
                                                            fontFamily = MonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            letterSpacing = 5.sp
                                                        ),
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilledTonalButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(copyableCode))
                                                    onCopyFeedback(
                                                        if (!activeShortCode.isNullOrBlank()) "Call code $activeShortCode copied"
                                                        else "Call code copied"
                                                    )
                                                },
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier.testTag("copy_invite_code_button")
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
                            }
                        }
                    }
                }
            }

            // 4. Collapsible Recent Connectivity Card (Always at the VERY LAST, collapsed by default)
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
                                            OurCallAvatar(
                                                username = friend.username,
                                                deviceId = friend.friendDeviceId,
                                                isOnline = isOnline,
                                                size = 42.dp
                                            )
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
        }
    }
}
