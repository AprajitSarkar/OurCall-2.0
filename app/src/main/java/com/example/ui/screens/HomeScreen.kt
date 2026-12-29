package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.crypto.CryptoManager
import com.example.data.local.CallDirection
import com.example.data.local.CallRecordEntity
import com.example.data.local.CallStatus
import com.example.data.local.CallType
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.data.local.FriendEntity
import com.example.data.local.LocalProfileEntity
import com.example.data.local.UserSettings
import com.example.p2p.DiscoveredPeer
import com.example.p2p.IncomingFriendRequest
import com.example.p2p.PeerPresenceState
import com.example.p2p.RtdbPresenceStatus
import com.example.ui.InviteSessionUiState
import com.example.ui.components.CustomAppStatusRow
import com.example.ui.components.FullscreenAvatarViewerDialog
import com.example.ui.components.HairlineDivider
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.OurCallBitmapCache
import com.example.ui.components.springPressScale
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import com.example.ui.theme.OurCallWallpaperCanvas
import com.example.ui.theme.PresenceAwayAmber
import com.example.ui.theme.ReadReceiptBlue
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CallHistoryGroup(
    val friendDeviceId: String,
    val friendUsername: String,
    val calls: List<CallRecordEntity>
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    profile: LocalProfileEntity?,
    friends: List<FriendEntity>,
    callHistory: List<CallRecordEntity>,
    latestChatByPeer: Map<String, ChatMessageEntity>,
    unreadCounts: Map<String, Int>,
    typingPeers: Set<String>,
    discoveredPeers: Map<String, DiscoveredPeer>,
    incomingFriendRequests: List<IncomingFriendRequest>,
    isLocalDiscoveryActive: Boolean,
    myPairCode: String,
    myPairQrUri: String,
    settings: UserSettings,
    inviteState: InviteSessionUiState,
    rtdbStatus: RtdbPresenceStatus = RtdbPresenceStatus(),
    onRetryRtdbSync: () -> Unit = {},
    snackbarHostState: SnackbarHostState,
    onOpenSettings: () -> Unit,
    onOpenChat: (FriendEntity) -> Unit,
    onToggleFavorite: (FriendEntity) -> Unit,
    onVoiceCall: (FriendEntity) -> Unit,
    onVideoCall: (FriendEntity) -> Unit,
    onSendFriendRequest: (DiscoveredPeer) -> Unit,
    onAcceptFriendRequest: (IncomingFriendRequest) -> Unit,
    onRejectFriendRequest: (IncomingFriendRequest) -> Unit,
    onRemoveFriend: (String) -> Unit,
    onRegeneratePairCode: () -> Unit,
    onPairWithCode: (String) -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onGenerateInvite: (CallType) -> Unit,
    onSubmitInviteCode: (String) -> Unit,
    onAcceptScannedOffer: () -> Unit,
    onDismissScannedOffer: () -> Unit,
    onResetInvite: () -> Unit,
    onDeleteCallRecords: (List<String>) -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val selectedTab = pagerState.currentPage

    var searchQuery by remember { mutableStateOf("") }
    var inspectedFriend by remember { mutableStateOf<FriendEntity?>(null) }
    var zoomedAvatarTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showFullQrScanner by remember { mutableStateOf(false) }

    zoomedAvatarTarget?.let { (peerName, peerDeviceId) ->
        FullscreenAvatarViewerDialog(
            username = peerName,
            deviceId = peerDeviceId,
            onDismiss = { zoomedAvatarTarget = null }
        )
    }

    if (showFullQrScanner) {
        QrScannerDialog(
            onCodeScanned = { raw ->
                showFullQrScanner = false
                onSubmitInviteCode(raw)
            },
            onDismiss = { showFullQrScanner = false }
        )
    }

    // Real-time Incoming Friend Request Popup Dialog
    incomingFriendRequests.firstOrNull()?.let { request ->
        AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            icon = { OurCallAvatar(username = request.fromUsername, isOnline = true, size = 56.dp) },
            title = { Text(text = request.fromUsername, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.friend_request_body, request.fromUsername),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                        Text(
                            text = "Key ${CryptoManager.computeShortFingerprint(request.fromPublicKeyBase64)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onAcceptFriendRequest(request) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("accept_friend_button")
                ) { Text(stringResource(R.string.action_accept)) }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { onRejectFriendRequest(request) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("reject_friend_button")
                ) { Text(stringResource(R.string.action_reject)) }
            }
        )
    }

    // Friend Details Dialog (tapped on Avatar): Added timestamp, Peer ID, Key fingerprint, Favorite, Call/Chat, Remove
    inspectedFriend?.let { friend ->
        val dateFmt = remember { SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { inspectedFriend = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            icon = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                zoomedAvatarTarget = friend.username to friend.friendDeviceId
                            }
                            .testTag("friend_profile_card_avatar_${friend.username}")
                    ) {
                        val cardPresence = discoveredPeers[friend.friendDeviceId]?.presenceState ?: PeerPresenceState.OFFLINE
                        OurCallAvatar(
                            username = friend.username,
                            deviceId = friend.friendDeviceId,
                            isOnline = cardPresence == PeerPresenceState.ONLINE,
                            presenceState = cardPresence,
                            size = 76.dp
                        )
                    }
                    Text(
                        text = "Tap photo to zoom",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(friend.username)
                    IconButton(onClick = {
                        onToggleFavorite(friend)
                        inspectedFriend = friend.copy(isFavorite = !friend.isFavorite)
                    }) {
                        Icon(
                            imageVector = if (friend.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = "Favorite",
                            tint = if (friend.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Added ${dateFmt.format(Date(friend.addedAt))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Peer ID: ${friend.friendDeviceId.take(12)}…",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("E2EE Safety Number", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = friend.safetyCode.ifBlank { CryptoManager.computeShortFingerprint(friend.publicKeyBase64) },
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                inspectedFriend = null
                                onOpenChat(friend)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        FilledTonalButton(
                            onClick = {
                                inspectedFriend = null
                                onVoiceCall(friend)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        FilledTonalButton(
                            onClick = {
                                inspectedFriend = null
                                onVideoCall(friend)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedFriend = null }) { Text("Done") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onRemoveFriend(friend.friendDeviceId)
                        inspectedFriend = null
                    }
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight
        val useNavRail = maxWidth >= 600.dp || isLandscape
        val horizontalSafeInsets = WindowInsets.displayCutout
            .only(WindowInsetsSides.Horizontal)
            .union(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Horizontal))

        OurCallWallpaperCanvas(modifier = Modifier.fillMaxSize())

        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.navigationBars.union(WindowInsets.navigationBarsIgnoringVisibility),
            topBar = {
                Column(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(horizontalSafeInsets)
                ) {
                    if (!isLandscape) {
                        CustomAppStatusRow()
                    }
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        ),
                        title = {
                            val headerTitle = when (selectedTab) {
                                0 -> stringResource(R.string.tab_friends)
                                1 -> stringResource(R.string.tab_calls)
                                else -> stringResource(R.string.tab_connect)
                            }
                            AnimatedContent(
                                targetState = headerTitle,
                                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                                label = "home_header_title"
                            ) { titleText ->
                                Text(
                                    text = titleText,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.4).sp
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = { showFullQrScanner = true },
                                modifier = Modifier.testTag("top_qr_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QrCodeScanner,
                                    contentDescription = "Scan QR Code",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("open_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = stringResource(R.string.tab_settings),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            tonalElevation = 0.dp
                        ) {
                            val itemColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                                colors = itemColors,
                                icon = { Icon(if (selectedTab == 0) Icons.Filled.People else Icons.Outlined.People, contentDescription = null) },
                                label = { Text(stringResource(R.string.tab_friends)) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                                colors = itemColors,
                                icon = { Icon(if (selectedTab == 1) Icons.Filled.History else Icons.Outlined.History, contentDescription = null) },
                                label = { Text(stringResource(R.string.tab_calls)) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                                colors = itemColors,
                                icon = { Icon(if (selectedTab == 2) Icons.Filled.QrCode2 else Icons.Outlined.QrCode2, contentDescription = null) },
                                label = { Text(stringResource(R.string.tab_connect)) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .windowInsetsPadding(horizontalSafeInsets)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        NavigationRailItem(
                            selected = selectedTab == 0,
                            onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                            icon = { Icon(Icons.Filled.People, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_friends)) }
                        )
                        NavigationRailItem(
                            selected = selectedTab == 1,
                            onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                            icon = { Icon(Icons.Filled.History, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_calls)) }
                        )
                        NavigationRailItem(
                            selected = selectedTab == 2,
                            onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                            icon = { Icon(Icons.Filled.QrCode2, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_connect)) }
                        )
                    }
                }

                // Swipeable HorizontalPager synchronized with Bottom Navigation / Rail
                Column(modifier = Modifier.weight(1f)) {
                    val showRtdbBanner = profile != null &&
                        (!rtdbStatus.errorMessage.isNullOrBlank() || rtdbStatus.needsRulesPublish)
                    if (showRtdbBanner) {
                        RtdbSyncWarningBanner(
                            rtdbStatus = rtdbStatus,
                            onRetry = onRetryRtdbSync,
                            onOpenSettings = onOpenSettings
                        )
                    }

                    val discoveredPeersList = remember(discoveredPeers) { discoveredPeers.values.toList() }
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 2,
                        modifier = Modifier.weight(1f)
                    ) { page ->
                    when (page) {
                        0 -> WhatsAppFriendsPane(
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            friends = friends,
                            latestChatByPeer = latestChatByPeer,
                            unreadCounts = unreadCounts,
                            typingPeers = typingPeers,
                            discoveredPeers = discoveredPeers,
                            onOpenChat = onOpenChat,
                            onVoiceCall = onVoiceCall,
                            onVideoCall = onVideoCall,
                            onInspectFriend = { inspectedFriend = it },
                            onSendFriendRequest = onSendFriendRequest,
                            onOpenQrPair = { scope.launch { pagerState.animateScrollToPage(2) } }
                        )
                        1 -> GroupedCallHistoryPane(
                            records = callHistory,
                            friends = friends,
                            onVoiceCallFriend = onVoiceCall,
                            onVideoCallFriend = onVideoCall,
                            onOpenChatFriend = onOpenChat,
                            onDeleteCallRecords = onDeleteCallRecords,
                            onShowMessage = onShowMessage
                        )
                        else -> ConnectPeerPane(
                            discoveredPeers = discoveredPeersList,
                            friends = friends,
                            isLocalActive = isLocalDiscoveryActive,
                            myUsername = profile?.username.orEmpty(),
                            myPairCode = myPairCode,
                            myPairQrUri = myPairQrUri,
                            inviteState = inviteState,
                            onRegeneratePairCode = onRegeneratePairCode,
                            onPairWithCode = onPairWithCode,
                            onOpenQrScanner = { showFullQrScanner = true },
                            onCreateRoom = onCreateRoom,
                            onJoinRoom = onJoinRoom,
                            onOpenChat = onOpenChat,
                            onVideoCall = onVideoCall,
                            onSendFriendRequest = onSendFriendRequest,
                            onGenerateInvite = onGenerateInvite,
                            onSubmitInviteCode = onSubmitInviteCode,
                            onAcceptScannedOffer = onAcceptScannedOffer,
                            onDismissScannedOffer = onDismissScannedOffer,
                            onResetInvite = onResetInvite,
                            onCopyFeedback = onShowMessage
                        )
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun RtdbSyncWarningBanner(
    rtdbStatus: RtdbPresenceStatus,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val messageText = when {
        rtdbStatus.needsRulesPublish ->
            "Online status blocked by Firebase Rules. Publish database.rules.json in Firebase Console, then tap Retry."
        !rtdbStatus.errorMessage.isNullOrBlank() ->
            rtdbStatus.errorMessage
        else ->
            "Unable to publish online status right now."
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .testTag("home_rtdb_error_banner")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = "Online sync warning",
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (rtdbStatus.needsRulesPublish) "Database Rules Blocked Sync" else "Online Sync Issue",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = messageText,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("home_rtdb_settings_button")
                ) {
                    Text("Details")
                }
                FilledTonalButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("home_rtdb_retry_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Retry")
                }
            }
        }
    }
}

@Composable
private fun WhatsAppFriendsPane(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    friends: List<FriendEntity>,
    latestChatByPeer: Map<String, ChatMessageEntity>,
    unreadCounts: Map<String, Int>,
    typingPeers: Set<String>,
    discoveredPeers: Map<String, DiscoveredPeer>,
    onOpenChat: (FriendEntity) -> Unit,
    onVoiceCall: (FriendEntity) -> Unit,
    onVideoCall: (FriendEntity) -> Unit,
    onInspectFriend: (FriendEntity) -> Unit,
    onSendFriendRequest: (DiscoveredPeer) -> Unit,
    onOpenQrPair: () -> Unit
) {
    val friendIds = remember(friends) { friends.map { it.friendDeviceId }.toSet() }
    val trimmed = searchQuery.trim()
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    val filteredFriends = remember(friends, trimmed, latestChatByPeer) {
        val base = if (trimmed.isEmpty()) friends
        else friends.filter { it.username.contains(trimmed, ignoreCase = true) }
        base.sortedWith(
            compareByDescending<FriendEntity> { it.isFavorite }
                .thenByDescending { latestChatByPeer[it.friendDeviceId]?.createdAt ?: it.lastSeenAt }
        )
    }

    val nearbyStrangers = remember(discoveredPeers, friendIds, trimmed) {
        discoveredPeers.values
            .filter { it.publicDiscoverable && it.deviceId !in friendIds }
            .filter { trimmed.isEmpty() || it.username.contains(trimmed, ignoreCase = true) }
            .sortedBy { it.username.lowercase() }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item(key = "inline_search") {
                InlineSearchPill(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = stringResource(R.string.search_peers_hint),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }

            if (nearbyStrangers.isNotEmpty()) {
                item(key = "nearby_header") {
                    Text(
                        text = "LOCAL NETWORK FOUND",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 6.dp)
                    )
                }

                itemsIndexed(nearbyStrangers, key = { _, p -> "nearby_${p.deviceId}" }) { idx, peer ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSendFriendRequest(peer) }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OurCallAvatar(username = peer.username, isOnline = true, size = 48.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = peer.username,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (peer.pairCode.isNotBlank()) "Same network • Offline ready • Code ${peer.pairCode}" else "Same network • Offline ready",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { onSendFriendRequest(peer) },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("add_friend_button_${peer.username}")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_add_friend), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (idx < nearbyStrangers.lastIndex) HairlineDivider(startIndent = 78.dp)
                }

                item(key = "nearby_divider") {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.6.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                }
            }

            if (filteredFriends.isEmpty() && nearbyStrangers.isEmpty()) {
                item(key = "empty_friends") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 72.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.People,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (trimmed.isEmpty()) stringResource(R.string.empty_friends_title) else "No match for \"$trimmed\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.empty_friends_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(
                            onClick = onOpenQrPair,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("empty_connect_button")
                        ) {
                            Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pair via 5-Digit Code or QR")
                        }
                    }
                }
            } else if (filteredFriends.isNotEmpty()) {
                itemsIndexed(filteredFriends, key = { _, f -> f.friendDeviceId }) { idx, friend ->
                    val peerPresence = discoveredPeers[friend.friendDeviceId]?.presenceState ?: PeerPresenceState.OFFLINE
                    val isOnline = peerPresence != PeerPresenceState.OFFLINE
                    val isTyping = friend.friendDeviceId in typingPeers
                    val latestMsg = latestChatByPeer[friend.friendDeviceId]
                    val unreadCount = unreadCounts[friend.friendDeviceId] ?: 0

                    PeerRow(
                        friend = friend,
                        isOnline = isOnline,
                        presenceState = peerPresence,
                        isTyping = isTyping,
                        latestMessage = latestMsg,
                        unreadCount = unreadCount,
                        timeFormatter = timeFmt,
                        onOpenChat = { onOpenChat(friend) },
                        onInspectAvatar = { onInspectFriend(friend) },
                        onVoiceCall = { onVoiceCall(friend) },
                        onVideoCall = { onVideoCall(friend) }
                    )
                    if (idx < filteredFriends.lastIndex) HairlineDivider(startIndent = 80.dp)
                }
            }
        }
    }
}

@Composable
private fun PeerRow(
    friend: FriendEntity,
    isOnline: Boolean,
    presenceState: PeerPresenceState,
    isTyping: Boolean,
    latestMessage: ChatMessageEntity?,
    unreadCount: Int,
    timeFormatter: SimpleDateFormat,
    onOpenChat: () -> Unit,
    onInspectAvatar: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenChat)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("friend_card_${friend.username}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Avatar tap opens Friend Details sheet
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onInspectAvatar)
                .testTag("friend_avatar_${friend.username}")
        ) {
            OurCallAvatar(
                username = friend.username,
                deviceId = friend.friendDeviceId,
                isOnline = isOnline,
                presenceState = presenceState,
                size = 52.dp
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = friend.username,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (friend.isFavorite) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = "Favorite",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = "End-to-end verified",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                }

                val timestampText = latestMessage?.createdAt?.let { timeFormatter.format(Date(it)) }
                    ?: if (!isOnline) timeFormatter.format(Date(friend.lastSeenAt)) else ""
                if (timestampText.isNotBlank()) {
                    Text(
                        text = timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (unreadCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isTyping) {
                    Text(
                        text = "typing…",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = OnlinePulseGreen,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                } else if (latestMessage != null) {
                    if (latestMessage.isOutgoing && latestMessage.messageType != ChatMessageType.CALL_LOG.name) {
                        when (latestMessage.deliveryStatus) {
                            ChatDeliveryStatus.WAITING_FOR_ONLINE.name,
                            ChatDeliveryStatus.SENDING.name -> {
                                Icon(
                                    imageVector = Icons.Filled.Schedule,
                                    contentDescription = "Pending",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            ChatDeliveryStatus.READ.name -> {
                                Icon(
                                    imageVector = Icons.Filled.DoneAll,
                                    contentDescription = "Read",
                                    tint = ReadReceiptBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            ChatDeliveryStatus.DELIVERED.name -> {
                                Icon(
                                    imageVector = Icons.Filled.DoneAll,
                                    contentDescription = "Delivered",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Filled.Done,
                                    contentDescription = "Sent",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }

                    // Inline mini photo thumbnail cached via LruCache for smooth 120Hz scrolling
                    if (latestMessage.messageType == ChatMessageType.IMAGE.name &&
                        !latestMessage.isViewOnce &&
                        !latestMessage.mediaPath.isNullOrBlank()
                    ) {
                        val thumb = remember(latestMessage.mediaPath) {
                            OurCallBitmapCache.getThumbnail(latestMessage.mediaPath, sampleSize = 8)
                        }
                        if (thumb != null) {
                            Image(
                                bitmap = thumb,
                                contentDescription = "Photo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }

                    val preview = when {
                        latestMessage.mediaMime.equals("image/gif", ignoreCase = true) ->
                            latestMessage.textContent.ifBlank { "GIF" }
                        latestMessage.messageType == ChatMessageType.IMAGE.name ->
                            if (latestMessage.isViewOnce) "Photo (View Once)" else latestMessage.textContent.ifBlank { "Photo" }
                        latestMessage.messageType == ChatMessageType.VIDEO.name ->
                            if (latestMessage.isViewOnce) "Video (View Once)" else latestMessage.textContent.ifBlank { "Video" }
                        latestMessage.isVoiceNote || latestMessage.messageType == ChatMessageType.VOICE_NOTE.name ->
                            "Voice note (${formatDuration(latestMessage.durationSeconds)})"
                        latestMessage.messageType == ChatMessageType.AUDIO.name ->
                            "Audio • ${latestMessage.fileName ?: "track"}"
                        latestMessage.messageType == ChatMessageType.FILE.name ->
                            "File • ${latestMessage.fileName ?: "attachment"}"
                        latestMessage.messageType == ChatMessageType.LIVE_LOCATION.name -> {
                            val loc = com.example.location.LocationMessagePayload.fromJson(latestMessage.textContent)
                            if (loc?.isLiveActive() == true) "Live location" else "Live location ended"
                        }
                        latestMessage.messageType == ChatMessageType.LOCATION.name ->
                            "Location"
                        latestMessage.messageType == ChatMessageType.CALL_LOG.name ->
                            "${latestMessage.textContent}${if (latestMessage.durationSeconds > 0) " • ${formatDuration(latestMessage.durationSeconds)}" else ""}"
                        else -> latestMessage.textContent
                    }
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    val isPendingOfflinePair = !isOnline &&
                        friend.pairingSource == com.example.p2p.LocalNetworkSignaling.PENDING_OFFLINE_PAIR_SOURCE
                    if (isPendingOfflinePair) {
                        Icon(
                            imageVector = Icons.Filled.Schedule,
                            contentDescription = "Pending online pairing",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = when {
                            presenceState == PeerPresenceState.ONLINE -> "Online • Tap to chat"
                            isPendingOfflinePair -> "Waiting for online to pair"
                            else -> "Last seen ${timeFormatter.format(Date(friend.lastSeenAt))}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (presenceState == PeerPresenceState.ONLINE) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (unreadCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(OnlinePulseGreen)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }

        // Quick 1-tap Voice & Video buttons
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .springPressScale(onClick = onVoiceCall)
                .testTag("voice_call_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Call, contentDescription = stringResource(R.string.action_voice_call), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .springPressScale(onClick = onVideoCall)
                .testTag("video_call_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Videocam, contentDescription = stringResource(R.string.action_video_call), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun InlineSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.height(44.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_username_input")
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Clear search",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .clickable { onQueryChange("") }
                )
            }
        }
    }
}

/**
 * Collapsible contact-grouped call history:
 * - Single tap opens a sleek action sheet (Video Call, Audio Call, Message)
 * - Long-press enters multi-select mode with Select All & Delete confirmation (no always-visible Clear button)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun GroupedCallHistoryPane(
    records: List<CallRecordEntity>,
    friends: List<FriendEntity>,
    onVoiceCallFriend: (FriendEntity) -> Unit,
    onVideoCallFriend: (FriendEntity) -> Unit,
    onOpenChatFriend: (FriendEntity) -> Unit,
    onDeleteCallRecords: (List<String>) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
    var expandedContactIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var drilldownGroup by remember { mutableStateOf<CallHistoryGroup?>(null) }
    var actionSheetRecord by remember { mutableStateOf<CallRecordEntity?>(null) }
    var selectedCallIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val inSelectionMode = selectedCallIds.isNotEmpty()
    if (inSelectionMode) {
        BackHandler { selectedCallIds = emptySet() }
    }

    val groups = remember(records) {
        records
            .groupBy { it.friendDeviceId }
            .map { (deviceId, calls) ->
                val sorted = calls.sortedByDescending { it.startedAt }
                CallHistoryGroup(
                    friendDeviceId = deviceId,
                    friendUsername = sorted.first().friendUsername,
                    calls = sorted
                )
            }
            .sortedByDescending { it.calls.first().startedAt }
    }

    fun resolveFriend(record: CallRecordEntity): FriendEntity? {
        return friends.firstOrNull { it.friendDeviceId == record.friendDeviceId }
    }

    fun quickRedial(record: CallRecordEntity) {
        val friend = resolveFriend(record)
        if (friend != null) {
            if (record.callType == CallType.VIDEO.name) onVideoCallFriend(friend) else onVoiceCallFriend(friend)
        } else {
            onShowMessage("Reconnect with ${record.friendUsername} first")
        }
    }

    // Tap Action Sheet (Video Call, Audio Call, Message)
    actionSheetRecord?.let { rec ->
        val friend = resolveFriend(rec)
        ModalBottomSheet(
            onDismissRequest = { actionSheetRecord = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OurCallAvatar(
                        username = rec.friendUsername,
                        deviceId = rec.friendDeviceId,
                        isOnline = false,
                        size = 46.dp
                    )
                    Column {
                        Text(
                            text = rec.friendUsername,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "${timeFormatter.format(Date(rec.startedAt))} • ${if (rec.callType == CallType.VIDEO.name) "Video" else "Audio"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HairlineDivider(startIndent = 0.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            actionSheetRecord = null
                            if (friend != null) onVideoCallFriend(friend) else onShowMessage("Reconnect with ${rec.friendUsername} first")
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Video")
                    }
                    FilledTonalButton(
                        onClick = {
                            actionSheetRecord = null
                            if (friend != null) onVoiceCallFriend(friend) else onShowMessage("Reconnect with ${rec.friendUsername} first")
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Audio")
                    }
                    FilledTonalButton(
                        onClick = {
                            actionSheetRecord = null
                            if (friend != null) onOpenChatFriend(friend) else onShowMessage("Reconnect with ${rec.friendUsername} first")
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chat")
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Delete ${selectedCallIds.size} call log(s)?") },
            text = {
                Text(
                    text = "Selected call history entries will be permanently removed from this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteCallRecords(selectedCallIds.toList())
                        selectedCallIds = emptySet()
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Contextual Multi-Select Action Bar (appears only after long-pressing)
        AnimatedVisibility(visible = inSelectionMode) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = { selectedCallIds = emptySet() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                    }
                    Text(
                        text = "${selectedCallIds.size} selected",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f)
                    )
                    val allIds = remember(records) { records.map { it.callId }.toSet() }
                    IconButton(
                        onClick = {
                            selectedCallIds = if (selectedCallIds.size == allIds.size) emptySet() else allIds
                        }
                    ) {
                        Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = "Delete selected calls",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        if (drilldownGroup != null) {
            val group = drilldownGroup!!
            BackHandler { drilldownGroup = null }
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = { drilldownGroup = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Calls")
                    }
                    OurCallAvatar(
                        username = group.friendUsername,
                        deviceId = group.friendDeviceId,
                        isOnline = false,
                        size = 36.dp
                    )
                    Column {
                        Text(group.friendUsername, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text("${group.calls.size} total calls", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HairlineDivider(startIndent = 0.dp)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    itemsIndexed(group.calls, key = { _, r -> r.callId }) { idx, record ->
                        val isSel = record.callId in selectedCallIds
                        SingleCallRow(
                            record = record,
                            timeFormatter = timeFormatter,
                            inSelectionMode = inSelectionMode,
                            isSelected = isSel,
                            onTap = {
                                if (inSelectionMode) {
                                    selectedCallIds = if (isSel) selectedCallIds - record.callId else selectedCallIds + record.callId
                                } else {
                                    actionSheetRecord = record
                                }
                            },
                            onLongPress = {
                                selectedCallIds = if (isSel) selectedCallIds - record.callId else selectedCallIds + record.callId
                            },
                            onQuickRedial = { quickRedial(record) }
                        )
                        if (idx < group.calls.lastIndex) HairlineDivider(startIndent = 78.dp)
                    }
                }
            }
            return
        }

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (groups.isEmpty()) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.empty_calls_title), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.empty_calls_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    itemsIndexed(groups, key = { _, g -> g.friendDeviceId }) { idx, group ->
                        if (group.calls.size == 1) {
                            val rec = group.calls.first()
                            val isSel = rec.callId in selectedCallIds
                            SingleCallRow(
                                record = rec,
                                timeFormatter = timeFormatter,
                                inSelectionMode = inSelectionMode,
                                isSelected = isSel,
                                onTap = {
                                    if (inSelectionMode) {
                                        selectedCallIds = if (isSel) selectedCallIds - rec.callId else selectedCallIds + rec.callId
                                    } else {
                                        actionSheetRecord = rec
                                    }
                                },
                                onLongPress = {
                                    selectedCallIds = if (isSel) selectedCallIds - rec.callId else selectedCallIds + rec.callId
                                },
                                onQuickRedial = { quickRedial(rec) }
                            )
                        } else {
                            val isExpanded = group.friendDeviceId in expandedContactIds
                            val latest = group.calls.first()
                            val groupIds = group.calls.map { it.callId }.toSet()
                            val allGroupSelected = groupIds.all { it in selectedCallIds }
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (allGroupSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                            else Color.Transparent
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                if (inSelectionMode) {
                                                    selectedCallIds = if (allGroupSelected) selectedCallIds - groupIds else selectedCallIds + groupIds
                                                } else {
                                                    expandedContactIds = if (isExpanded) {
                                                        expandedContactIds - group.friendDeviceId
                                                    } else {
                                                        expandedContactIds + group.friendDeviceId
                                                    }
                                                }
                                            },
                                            onLongClick = {
                                                selectedCallIds = if (allGroupSelected) selectedCallIds - groupIds else selectedCallIds + groupIds
                                            }
                                        )
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (inSelectionMode) {
                                        Icon(
                                            imageVector = if (allGroupSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                            contentDescription = null,
                                            tint = if (allGroupSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    OurCallAvatar(
                                        username = group.friendUsername,
                                        deviceId = group.friendDeviceId,
                                        isOnline = false,
                                        size = 48.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = group.friendUsername,
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(50)
                                            ) {
                                                Text(
                                                    text = "${group.calls.size}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "Latest: ${timeFormatter.format(Date(latest.startedAt))}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .springPressScale { quickRedial(latest) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (latest.callType == CallType.VIDEO.name) Icons.Filled.Videocam else Icons.Filled.Call,
                                            contentDescription = "Redial",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = isExpanded) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f))
                                            .padding(start = 24.dp, end = 12.dp, bottom = 8.dp)
                                    ) {
                                        group.calls.take(3).forEach { call ->
                                            val isSel = call.callId in selectedCallIds
                                            SingleCallRow(
                                                record = call,
                                                timeFormatter = timeFormatter,
                                                compact = true,
                                                inSelectionMode = inSelectionMode,
                                                isSelected = isSel,
                                                onTap = {
                                                    if (inSelectionMode) {
                                                        selectedCallIds = if (isSel) selectedCallIds - call.callId else selectedCallIds + call.callId
                                                    } else {
                                                        actionSheetRecord = call
                                                    }
                                                },
                                                onLongPress = {
                                                    selectedCallIds = if (isSel) selectedCallIds - call.callId else selectedCallIds + call.callId
                                                },
                                                onQuickRedial = { quickRedial(call) }
                                            )
                                        }
                                        if (group.calls.size > 3) {
                                            TextButton(
                                                onClick = { drilldownGroup = group },
                                                modifier = Modifier.align(Alignment.End)
                                            ) {
                                                Text("View all ${group.calls.size} calls →")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (idx < groups.lastIndex) HairlineDivider(startIndent = 78.dp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SingleCallRow(
    record: CallRecordEntity,
    timeFormatter: SimpleDateFormat,
    compact: Boolean = false,
    inSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onQuickRedial: () -> Unit
) {
    val isMissedOrDeclined = record.status != CallStatus.COMPLETED.name
    val isIncoming = record.direction == CallDirection.INCOMING.name
    val directionIcon = when {
        isMissedOrDeclined -> Icons.AutoMirrored.Filled.CallMissed
        isIncoming -> Icons.AutoMirrored.Filled.CallReceived
        else -> Icons.AutoMirrored.Filled.CallMade
    }
    val iconTint = if (isMissedOrDeclined) MaterialTheme.colorScheme.error else OnlinePulseGreen

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else Color.Transparent
            )
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (inSelectionMode) {
            Icon(
                imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!compact) {
            OurCallAvatar(
                username = record.friendUsername,
                deviceId = record.friendDeviceId,
                isOnline = false,
                size = 48.dp
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            if (!compact) {
                Text(
                    text = record.friendUsername,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isMissedOrDeclined) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(imageVector = directionIcon, contentDescription = null, tint = iconTint, modifier = Modifier.size(15.dp))
                val durationPart = if (record.durationSeconds > 0) {
                    " • ${formatDuration(record.durationSeconds)}"
                } else {
                    " • ${record.status.lowercase().replaceFirstChar { it.uppercase() }}"
                }
                Text(
                    text = "${timeFormatter.format(Date(record.startedAt))}$durationPart",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (!inSelectionMode) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .springPressScale(onClick = onQuickRedial),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (record.callType == CallType.VIDEO.name) Icons.Filled.Videocam else Icons.Filled.Call,
                    contentDescription = "Redial",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

fun formatDuration(totalSeconds: Long): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "%02d:%02d".format(mins, secs)
}
