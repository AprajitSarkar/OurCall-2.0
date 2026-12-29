package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.PulseCallApp
import com.example.backup.BackupUiState
import com.example.backup.EncryptedBackupManager
import com.example.backup.InspectedBackupHeader
import com.example.call.ActiveCallUiState
import com.example.call.CallSessionCoordinator
import com.example.data.PulseCallRepository
import com.example.data.local.ActiveCallRecoverySnapshot
import com.example.data.local.AppBackgroundStyle
import com.example.data.local.AppThemePreset
import com.example.data.local.CallRecordEntity
import com.example.data.local.CallType
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.data.local.FpsOption
import com.example.data.local.FriendEntity
import com.example.data.local.LocalProfileEntity
import com.example.data.local.ResolutionOption
import com.example.data.local.ThemeMode
import com.example.data.local.UserSettings
import com.example.data.local.VideoQualityPreset
import com.example.p2p.ActiveRoomLobby
import com.example.p2p.ConnectivityBannerState
import com.example.p2p.DiscoveredPeer
import com.example.p2p.IncomingFriendRequest
import com.example.p2p.InviteCodeCodec
import com.example.p2p.InviteKind
import com.example.p2p.LocalNetworkSignaling
import com.example.p2p.NetworkConnectivityMonitor
import com.example.p2p.PairingCodec
import com.example.p2p.RemoteUpdateSource
import com.example.p2p.RtdbPresenceStatus
import com.example.p2p.ServerlessInvitePayload
import com.example.p2p.UsernameClaimResult
import com.example.crypto.CryptoManager
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.update.ApkInstallResult
import com.example.update.GitHubReleaseInfo
import com.example.update.GitHubUpdateManager
import com.example.update.UpdateUiState
import android.content.Context
import android.net.Uri
import com.example.chat.AvatarStore
import com.example.location.ActiveLiveLocationShare
import com.example.location.DeviceLocationFix
import com.example.location.LiveLocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PeerVersionUpdateNotice(
    val peerDeviceId: String,
    val peerUsername: String,
    val peerVersion: String,
    val peerVersionCode: Int,
    val peerGithubRepo: String
)

data class InviteSessionUiState(
    val isGenerating: Boolean = false,
    val generatedOfferCode: String? = null,
    val shortOfferCode: String? = null,
    val generatedAnswerCode: String? = null,
    val shortAnswerCode: String? = null,
    val pendingScannedOffer: ServerlessInvitePayload? = null,
    val statusNote: String? = null,
    val errorNote: String? = null
)

class PulseCallViewModel(
    private val repository: PulseCallRepository,
    private val localSignaling: LocalNetworkSignaling,
    private val connectivityMonitor: NetworkConnectivityMonitor,
    val callCoordinator: CallSessionCoordinator,
    private val liveLocationManager: LiveLocationManager,
    private val updateManager: GitHubUpdateManager,
    private val backupManager: EncryptedBackupManager
) : ViewModel() {

    val profile: StateFlow<LocalProfileEntity?> = repository.profileFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val friends: StateFlow<List<FriendEntity>> = repository.friendsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val callHistory: StateFlow<List<CallRecordEntity>> = repository.callHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val latestChatByPeer: StateFlow<Map<String, ChatMessageEntity>> = repository.latestChatByPeerFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    val unreadCounts: StateFlow<Map<String, Int>> = repository.unreadCountsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    val settings: StateFlow<UserSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val activeCallRecovery: StateFlow<ActiveCallRecoverySnapshot?> = repository.activeCallRecoveryFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val discoveredPeers: StateFlow<Map<String, DiscoveredPeer>> = localSignaling.discoveredPeers
    val isLocalDiscoveryActive: StateFlow<Boolean> = localSignaling.isLocalActive
    val incomingFriendRequests: StateFlow<List<IncomingFriendRequest>> = localSignaling.incomingFriendRequests
    val incomingChatBanners = localSignaling.incomingChatBanners
    val typingPeers: StateFlow<Set<String>> = localSignaling.typingPeers
    val transferProgress: StateFlow<Map<String, Float>> = localSignaling.transferProgress
    val myPairCode: StateFlow<String> = localSignaling.myPairCode
    val activeRoom: StateFlow<ActiveRoomLobby?> = localSignaling.activeRoom
    val activeCall: StateFlow<ActiveCallUiState> = callCoordinator.callState
    val isAdmin: StateFlow<Boolean> = localSignaling.isAdmin
    val remoteUpdateSource: StateFlow<RemoteUpdateSource?> = localSignaling.remoteUpdateSource
    val rtdbStatus: StateFlow<RtdbPresenceStatus> = localSignaling.rtdbStatus
    fun retryRtdbSync() = localSignaling.retryRtdbSync()
    val currentLocationFix: StateFlow<DeviceLocationFix?> = liveLocationManager.currentLocation
    val isLocationProviderEnabled: StateFlow<Boolean> = liveLocationManager.isLocationProviderEnabled
    val activeLiveLocations: StateFlow<Map<String, ActiveLiveLocationShare>> = liveLocationManager.activeShares
    val updateState: StateFlow<UpdateUiState> = updateManager.state
    val backupState: StateFlow<BackupUiState> = backupManager.state
    val connectivityBannerState: StateFlow<ConnectivityBannerState> = connectivityMonitor.bannerState

    private val _myPairQrUri = MutableStateFlow("")
    val myPairQrUri: StateFlow<String> = _myPairQrUri.asStateFlow()

    private val _inviteUiState = MutableStateFlow(InviteSessionUiState())
    val inviteUiState: StateFlow<InviteSessionUiState> = _inviteUiState.asStateFlow()

    private val dismissedPeerVersions = MutableStateFlow<Set<String>>(emptySet())

    val peerNewerVersionPrompt: StateFlow<PeerVersionUpdateNotice?> = combine(
        discoveredPeers,
        activeCall,
        dismissedPeerVersions
    ) { peers, call, dismissed ->
        val localCode = BuildConfig.OURCALL_VERSION_CODE
        val callPeerNotice = if (
            call.peerDeviceId.isNotBlank() &&
            call.peerTelemetry.appVersionCode > localCode &&
            call.peerTelemetry.appVersion.isNotBlank()
        ) {
            PeerVersionUpdateNotice(
                peerDeviceId = call.peerDeviceId,
                peerUsername = call.peerUsername.ifBlank { "Peer" },
                peerVersion = call.peerTelemetry.appVersion,
                peerVersionCode = call.peerTelemetry.appVersionCode,
                peerGithubRepo = call.peerTelemetry.githubRepoSlug
            )
        } else null

        val candidate = callPeerNotice ?: peers.values
            .filter { it.appVersionCode > localCode && it.appVersion.isNotBlank() }
            .maxByOrNull { it.appVersionCode }
            ?.let { peer ->
                PeerVersionUpdateNotice(
                    peerDeviceId = peer.deviceId,
                    peerUsername = peer.username.ifBlank { "Peer" },
                    peerVersion = peer.appVersion,
                    peerVersionCode = peer.appVersionCode,
                    peerGithubRepo = peer.githubRepoSlug
                )
            }

        if (candidate != null && "${candidate.peerDeviceId}_${candidate.peerVersionCode}" !in dismissed) {
            candidate
        } else {
            null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    init {
        viewModelScope.launch {
            localSignaling.toastEvents.collect { msg -> _snackbarMessages.tryEmit(msg) }
        }
        viewModelScope.launch {
            callCoordinator.events.collect { msg -> _snackbarMessages.tryEmit(msg) }
        }
        viewModelScope.launch {
            liveLocationManager.events.collect { msg -> _snackbarMessages.tryEmit(msg) }
        }
        viewModelScope.launch {
            profile.collect { prof ->
                if (prof != null) {
                    localSignaling.syncIdentityNow(prof)
                    localSignaling.startIfReady()
                    refreshMyPairQrUri()
                }
            }
        }
        viewModelScope.launch {
            myPairCode.collect {
                refreshMyPairQrUri()
            }
        }
        viewModelScope.launch {
            repository.friendsFlow.collect { list ->
                list.forEach { f ->
                    AvatarStore.registerPeerUsername(f.friendDeviceId, f.username)
                }
            }
        }
    }

    private fun refreshMyPairQrUri() {
        viewModelScope.launch {
            val uri = localSignaling.buildMySignedPairQrUri()
            if (!uri.isNullOrBlank()) {
                _myPairQrUri.value = uri
            }
        }
    }

    fun isValidUsername(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.length in 3..24 && trimmed.matches(Regex("^[a-zA-Z0-9_]+$"))
    }

    fun saveUsername(
        username: String,
        onSaved: () -> Unit,
        onError: (message: String, canContinueOffline: Boolean) -> Unit = { _, _ -> }
    ) {
        val trimmed = username.trim()
        if (!isValidUsername(trimmed)) {
            onError("Use 3–24 letters, numbers, or underscores.", false)
            return
        }
        viewModelScope.launch {
            try {
                val (deviceId, keyPair) = withContext(Dispatchers.IO) {
                    val existing = repository.getProfileOnce()
                    val devId = existing?.deviceId ?: repository.getPersistentDeviceId()
                    val keys = if (existing != null && existing.publicKeyBase64.isNotBlank()) {
                        CryptoManager.EncodedKeyPair(existing.publicKeyBase64, existing.privateKeyBase64)
                    } else {
                        CryptoManager.generateIdentityKeyPair()
                    }
                    devId to keys
                }
                when (
                    val claim = withContext(Dispatchers.IO) {
                        localSignaling.claimUsername(
                            username = trimmed,
                            deviceId = deviceId,
                            publicKeyBase64 = keyPair.publicKeyBase64
                        )
                    }
                ) {
                    is UsernameClaimResult.Claimed -> {
                        withContext(Dispatchers.IO) {
                            repository.createOrUpdateProfile(trimmed, keyPair)
                        }
                        localSignaling.refreshAdvertising()
                        refreshMyPairQrUri()
                        onSaved()
                    }
                    is UsernameClaimResult.AlreadyTaken -> {
                        val message = "@$trimmed is already in use by another device. Please choose a different username."
                        onError(message, false)
                    }
                    is UsernameClaimResult.AuthUnavailable -> {
                        onError(claim.message, true)
                    }
                    is UsernameClaimResult.Error -> {
                        onError(claim.message, false)
                    }
                }
            } catch (t: Throwable) {
                AppDiagnosticsLogger.logError("Onboarding", "Failed saving username profile", t)
                val message = "Could not finish setup (${t.javaClass.simpleName}). Please try again."
                onError(message, true)
                _snackbarMessages.tryEmit(message)
            }
        }
    }

    fun saveUsernameOfflineFallback(username: String, onSaved: () -> Unit) {
        val trimmed = username.trim()
        if (!isValidUsername(trimmed)) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repository.createOrUpdateProfile(trimmed)
                }
                localSignaling.refreshAdvertising()
                refreshMyPairQrUri()
                onSaved()
            } catch (t: Throwable) {
                AppDiagnosticsLogger.logError("Onboarding", "Offline profile setup failed", t)
                _snackbarMessages.tryEmit("Could not finish local setup. Please try again.")
            }
        }
    }

    // --- Friends, Pairing & Multi-User Call Rooms ---

    fun sendFriendRequest(peer: DiscoveredPeer) = localSignaling.sendFriendRequest(peer)
    fun acceptFriendRequest(request: IncomingFriendRequest) = localSignaling.acceptFriendRequest(request)
    fun rejectFriendRequest(request: IncomingFriendRequest) = localSignaling.rejectFriendRequest(request)

    fun toggleFavorite(friend: FriendEntity) {
        viewModelScope.launch {
            repository.setFriendFavorite(friend.friendDeviceId, !friend.isFavorite)
        }
    }

    fun removeFriend(friendDeviceId: String) {
        viewModelScope.launch {
            repository.removeFriend(friendDeviceId)
            _snackbarMessages.tryEmit("Friend removed from this device")
        }
    }

    fun regeneratePairCode() {
        localSignaling.regeneratePairCode()
        refreshMyPairQrUri()
    }

    fun pairWithCode(codeOrUsername: String) {
        localSignaling.pairByCodeOrUsername(codeOrUsername)
    }

    fun createRoom() {
        localSignaling.createRoom()
    }

    fun joinRoom(roomCode: String) {
        localSignaling.joinRoom(roomCode)
    }

    fun leaveRoom() {
        localSignaling.leaveRoom()
    }

    fun startDirectCall(friend: FriendEntity, callType: CallType) {
        callCoordinator.startDirectFriendCall(friend, callType)
    }

    fun rejoinRecoveredCall(snapshot: ActiveCallRecoverySnapshot) {
        callCoordinator.rejoinCallFromRecovery(snapshot)
    }

    fun declineRecoveredCall(snapshot: ActiveCallRecoverySnapshot) {
        callCoordinator.declineCallRecovery(snapshot)
    }

    fun deleteCallRecords(callIds: List<String>) {
        viewModelScope.launch {
            repository.deleteCallRecordsByIds(callIds)
            _snackbarMessages.tryEmit("Deleted ${callIds.size} call log(s)")
        }
    }

    fun deleteChatMessages(messageIds: List<String>) {
        viewModelScope.launch {
            repository.deleteChatMessagesByIds(messageIds)
            _snackbarMessages.tryEmit("Deleted ${messageIds.size} message(s)")
        }
    }

    fun triggerRecoveryScan() {
        localSignaling.triggerRecoveryScan()
    }

    // --- P2P WhatsApp-Style Chat & Media ---

    fun observeChatMessages(peerDeviceId: String): Flow<List<ChatMessageEntity>> =
        repository.observeChatMessages(peerDeviceId)

    fun observeSharedMedia(peerDeviceId: String): Flow<List<ChatMessageEntity>> =
        repository.observeSharedMedia(peerDeviceId)

    fun openChat(peerDeviceId: String) {
        localSignaling.activeOpenChatPeerId = peerDeviceId
        localSignaling.pingPeerAndFlush(peerDeviceId)
        viewModelScope.launch {
            val cleared = repository.markPeerMessagesRead(peerDeviceId)
            if (cleared > 0) {
                localSignaling.sendChatReadReceipt(peerDeviceId)
            }
        }
    }

    fun markPeerMessagesRead(peerDeviceId: String) {
        viewModelScope.launch {
            val cleared = repository.markPeerMessagesRead(peerDeviceId)
            if (cleared > 0) {
                localSignaling.sendChatReadReceipt(peerDeviceId)
            }
        }
    }

    fun updateMyProfileAvatar(context: Context, uri: Uri) {
        viewModelScope.launch {
            val savedHash = withContext(Dispatchers.IO) {
                AvatarStore.saveMyAvatarFromUri(context, uri)
            }
            if (!savedHash.isNullOrBlank()) {
                localSignaling.broadcastMyAvatarToOnlinePeers()
                _snackbarMessages.tryEmit("Profile photo updated — syncing to online friends")
            } else {
                _snackbarMessages.tryEmit("Could not read that photo. Please try another image.")
            }
        }
    }

    fun updateMyProfileAvatarBitmap(context: Context, bitmap: android.graphics.Bitmap) {
        viewModelScope.launch {
            val savedHash = withContext(Dispatchers.IO) {
                AvatarStore.saveMyAvatarFromBitmap(context, bitmap).also {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
            if (!savedHash.isNullOrBlank()) {
                localSignaling.broadcastMyAvatarToOnlinePeers()
                _snackbarMessages.tryEmit("Profile photo updated — syncing to online friends")
            } else {
                _snackbarMessages.tryEmit("Could not save that photo. Please try again.")
            }
        }
    }

    fun removeMyProfileAvatar(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            AvatarStore.clearMyAvatar(context)
            localSignaling.broadcastMyAvatarRemoval()
            _snackbarMessages.tryEmit("Profile photo removed")
        }
    }

    fun closeChat(peerDeviceId: String) {
        if (localSignaling.activeOpenChatPeerId == peerDeviceId) {
            localSignaling.activeOpenChatPeerId = null
        }
        localSignaling.sendTypingStatus(peerDeviceId, false)
    }

    fun sendTypingStatus(peerDeviceId: String, isTyping: Boolean) {
        localSignaling.sendTypingStatus(peerDeviceId, isTyping)
    }

    fun sendChatText(
        peerDeviceId: String,
        text: String,
        replyToMessageId: String? = null,
        replyToSender: String? = null,
        replyToPreview: String? = null
    ) {
        localSignaling.sendChatText(
            peerDeviceId = peerDeviceId,
            text = text,
            replyToMessageId = replyToMessageId,
            replyToSender = replyToSender,
            replyToPreview = replyToPreview
        )
    }

    fun toggleMessageReaction(peerDeviceId: String, messageId: String, emoji: String) {
        viewModelScope.launch {
            val myDeviceId = repository.getProfileOnce()?.deviceId ?: repository.getPersistentDeviceId()
            val nextEmoji = repository.toggleMessageReaction(messageId, myDeviceId, emoji)
            localSignaling.sendMessageReaction(peerDeviceId, messageId, nextEmoji)
        }
    }

    fun hasLocationPermission(): Boolean = liveLocationManager.hasLocationPermission()

    fun acquireLocationPreview() = liveLocationManager.acquirePreviewTracking()

    fun releaseLocationPreview() = liveLocationManager.releasePreviewTracking()

    fun refreshLocationFix() {
        liveLocationManager.seedBestLastKnownLocation()
        liveLocationManager.requestFreshSingleFix()
    }

    fun sendCurrentLocation(
        peerDeviceId: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        caption: String = ""
    ) {
        liveLocationManager.sendCurrentLocation(peerDeviceId, latitude, longitude, accuracyMeters, caption)
        _snackbarMessages.tryEmit("Location sent")
    }

    fun startLiveLocationShare(
        peerDeviceId: String,
        durationMinutes: Int,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        caption: String = ""
    ) {
        liveLocationManager.startLiveLocationShare(
            peerDeviceId = peerDeviceId,
            durationMinutes = durationMinutes,
            initialLatitude = latitude,
            initialLongitude = longitude,
            initialAccuracyMeters = accuracyMeters,
            caption = caption
        )
        val label = com.example.location.LocationGeoUtils.formatDurationLabel(durationMinutes)
        _snackbarMessages.tryEmit("Live location sharing started ($label)")
    }

    fun stopLiveLocationShare(messageId: String) {
        liveLocationManager.stopLiveLocationShare(messageId)
        _snackbarMessages.tryEmit("Stopped sharing live location")
    }

    fun sendChatMedia(
        peerDeviceId: String,
        file: File,
        messageType: ChatMessageType,
        mimeType: String,
        caption: String,
        isViewOnce: Boolean,
        durationSeconds: Long,
        viewOnceDurationSeconds: Long = 0L
    ) {
        localSignaling.sendChatMedia(
            peerDeviceId = peerDeviceId,
            file = file,
            messageType = messageType,
            mimeType = mimeType,
            caption = caption,
            isViewOnce = isViewOnce,
            durationSeconds = durationSeconds,
            viewOnceDurationSeconds = viewOnceDurationSeconds
        )
    }

    fun cancelMediaTransfer(messageId: String) {
        localSignaling.cancelMediaTransfer(messageId)
    }

    fun consumeViewOnce(messageId: String) {
        viewModelScope.launch {
            repository.consumeViewOnceMessage(messageId)
        }
    }

    fun consumeOneClickFile(messageId: String, timerSeconds: Long) {
        viewModelScope.launch {
            val delayMs = timerSeconds.coerceAtLeast(10L).coerceAtMost(300L) * 1000L
            repository.consumeViewOnceMessageDelayedDelete(messageId, delayMs)
        }
    }

    // --- Unified QR / Code Scanner & Serverless Invite Handshake ---

    fun generateServerlessOffer(callType: CallType) {
        viewModelScope.launch {
            _inviteUiState.value.shortOfferCode?.let { localSignaling.clearShortCallCode(it) }
            _inviteUiState.value.shortAnswerCode?.let { localSignaling.clearShortCallCode(it) }
            _inviteUiState.value = InviteSessionUiState(
                isGenerating = true,
                statusNote = "Creating encrypted call code…"
            )
            val code = callCoordinator.createServerlessInviteOffer(callType)
            if (code != null) {
                val shortCode = withContext(Dispatchers.IO) {
                    localSignaling.publishShortCallCode(code)
                }
                _inviteUiState.value = InviteSessionUiState(
                    isGenerating = false,
                    generatedOfferCode = code,
                    shortOfferCode = shortCode,
                    statusNote = if (!shortCode.isNullOrBlank()) {
                        "Share code $shortCode or QR with your friend, then enter their 6-digit Reply Code."
                    } else {
                        "Share this QR with your friend, then scan their Reply QR."
                    }
                )
            } else {
                _inviteUiState.value = InviteSessionUiState(
                    isGenerating = false,
                    errorNote = "Could not create WebRTC offer. Check camera/microphone permissions."
                )
            }
        }
    }

    fun processScannedOrPastedCode(rawCode: String) {
        val trimmed = rawCode.trim()
        // 1a. Compact bold OurCall Room QR URI (ourcall://r/12345)
        PairingCodec.parseCompactRoomUri(trimmed)?.let { roomCode ->
            localSignaling.joinRoom(roomCode)
            return
        }
        // 1b. Legacy Signed OurCall Room QR URI (ourcall://room?d=...)
        if (trimmed.startsWith(PairingCodec.ROOM_URI_PREFIX, ignoreCase = true)) {
            val roomPayload = PairingCodec.decodeAndVerifyRoomUri(trimmed)
            if (roomPayload != null) {
                localSignaling.joinRoomByQrPayload(roomPayload)
                return
            } else {
                _snackbarMessages.tryEmit("Invalid or tampered OurCall Room QR code.")
                return
            }
        }
        // 2a. Compact bold OurCall Pair QR URI (ourcall://p/33056/username)
        PairingCodec.parseCompactPairUri(trimmed)?.let { (pairCode, username) ->
            localSignaling.pairByCompactQr(pairCode, username)
            return
        }
        // 2b. Legacy Signed OurCall Pair QR URI (ourcall://pair?d=...)
        if (trimmed.startsWith(PairingCodec.PAIR_URI_PREFIX, ignoreCase = true)) {
            val pairPayload = PairingCodec.decodeAndVerifyPairUri(trimmed)
            if (pairPayload != null) {
                localSignaling.pairBySignedPayload(pairPayload)
                return
            } else {
                _snackbarMessages.tryEmit("Invalid or tampered OurCall Pair QR code.")
                return
            }
        }
        // 3. Direct 5-digit pairing code or permanent @username
        if (trimmed.matches(Regex("^\\d{5}$")) || trimmed.startsWith("@")) {
            localSignaling.pairByCodeOrUsername(trimmed)
            return
        }
        // 4. Short 6-digit Direct Call Invite / Reply code (raw or compact ourcall://c/123456)
        val shortCallCode = PairingCodec.parseCompactCallUri(trimmed)
            ?: trimmed.takeIf { it.matches(Regex("^\\d{6}$")) }
        if (shortCallCode != null) {
            viewModelScope.launch {
                _inviteUiState.value = _inviteUiState.value.copy(
                    isGenerating = true,
                    errorNote = null,
                    statusNote = "Looking up call code $shortCallCode…"
                )
                val resolved = withContext(Dispatchers.IO) {
                    localSignaling.resolveShortCallCode(shortCallCode)
                }
                _inviteUiState.value = _inviteUiState.value.copy(isGenerating = false)
                if (resolved.isNullOrBlank()) {
                    _inviteUiState.value = _inviteUiState.value.copy(
                        errorNote = "Call code $shortCallCode was not found or expired."
                    )
                    _snackbarMessages.tryEmit("Call code $shortCallCode not found")
                } else {
                    applyDecodedInviteCode(resolved)
                }
            }
            return
        }
        // 5. Direct offline Serverless WebRTC Invite Offer / Reply Code (PC1:...)
        applyDecodedInviteCode(trimmed)
    }

    private fun applyDecodedInviteCode(rawSignedCode: String) {
        val decoded = InviteCodeCodec.decodeAndVerifyInvite(rawSignedCode)
        if (decoded == null) {
            _inviteUiState.value = _inviteUiState.value.copy(
                errorNote = "Invalid or expired OurCall code."
            )
            _snackbarMessages.tryEmit("Invalid OurCall code")
            return
        }

        when (decoded.kind) {
            InviteKind.OFFER -> {
                _inviteUiState.value = _inviteUiState.value.copy(
                    pendingScannedOffer = decoded,
                    errorNote = null,
                    statusNote = "Verified ${decoded.callType.name.lowercase()} invite from ${decoded.username}."
                )
            }
            InviteKind.ANSWER -> {
                viewModelScope.launch {
                    val ok = callCoordinator.applyServerlessReplyAnswer(decoded)
                    if (ok) {
                        _inviteUiState.value.shortOfferCode?.let { localSignaling.clearShortCallCode(it) }
                        _inviteUiState.value = InviteSessionUiState(
                            statusNote = "Verified ${decoded.username}'s reply! Opening direct E2EE tunnel…"
                        )
                    } else {
                        _inviteUiState.value = _inviteUiState.value.copy(
                            errorNote = "Reply code does not match your active offer session or failed DTLS check."
                        )
                    }
                }
            }
        }
    }

    fun acceptPendingInviteOffer() {
        val offer = _inviteUiState.value.pendingScannedOffer ?: return
        viewModelScope.launch {
            _inviteUiState.value = _inviteUiState.value.copy(
                isGenerating = true,
                errorNote = null,
                statusNote = "Creating Reply Code…"
            )
            val replyCode = callCoordinator.acceptServerlessInviteOffer(offer)
            if (replyCode != null) {
                val shortReply = withContext(Dispatchers.IO) {
                    localSignaling.publishShortCallCode(replyCode)
                }
                _inviteUiState.value = InviteSessionUiState(
                    isGenerating = false,
                    generatedAnswerCode = replyCode,
                    shortAnswerCode = shortReply,
                    statusNote = if (!shortReply.isNullOrBlank()) {
                        "Send reply code $shortReply (or QR) to ${offer.username} to start the call!"
                    } else {
                        "Have ${offer.username} scan this Reply QR to start the encrypted call!"
                    }
                )
            } else {
                _inviteUiState.value = _inviteUiState.value.copy(
                    isGenerating = false,
                    errorNote = "Unable to generate reply code. Please try again."
                )
            }
        }
    }

    fun dismissPendingInviteOffer() {
        _inviteUiState.value = _inviteUiState.value.copy(pendingScannedOffer = null)
    }

    fun resetInviteSession() {
        _inviteUiState.value.shortOfferCode?.let { localSignaling.clearShortCallCode(it) }
        _inviteUiState.value.shortAnswerCode?.let { localSignaling.clearShortCallCode(it) }
        if (callCoordinator.callState.value.isServerlessQrSession &&
            callCoordinator.callState.value.phase != com.example.call.CallPhase.CONNECTED
        ) {
            callCoordinator.endActiveCall()
        }
        _inviteUiState.value = InviteSessionUiState()
    }

    // --- Settings ---

    fun setPublicDiscoverable(enabled: Boolean) {
        viewModelScope.launch {
            repository.setPublicDiscoverable(enabled)
            localSignaling.refreshAdvertising()
        }
    }

    fun setSecureScreenEnabled(enabled: Boolean) {
        if (!isAdmin.value) return
        viewModelScope.launch { repository.setSecureScreenEnabled(enabled) }
    }

    fun setSaveChatMediaToGallery(enabled: Boolean) {
        viewModelScope.launch { repository.setSaveChatMediaToGallery(enabled) }
    }

    fun setNoiseSuppressionEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setNoiseSuppressionEnabled(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setThemePreset(preset: AppThemePreset) {
        viewModelScope.launch { repository.setThemePreset(preset) }
    }

    fun setBackgroundStyle(style: AppBackgroundStyle) {
        viewModelScope.launch { repository.setBackgroundStyle(style) }
    }

    fun setSurfaceTransparency(alpha: Float) {
        viewModelScope.launch { repository.setSurfaceTransparency(alpha) }
    }

    fun setVideoQualityPreset(preset: VideoQualityPreset) {
        viewModelScope.launch { repository.setVideoQualityPreset(preset) }
    }

    fun setCameraResolution(option: ResolutionOption) {
        viewModelScope.launch { repository.setCameraResolution(option) }
    }

    fun setCameraFps(option: FpsOption) {
        viewModelScope.launch { repository.setCameraFps(option) }
    }

    fun setScreenShareResolution(option: ResolutionOption) {
        viewModelScope.launch { repository.setScreenShareResolution(option) }
    }

    fun setScreenShareFps(option: FpsOption) {
        viewModelScope.launch { repository.setScreenShareFps(option) }
    }

    fun setAdaptiveBitrateEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAdaptiveBitrateEnabled(enabled) }
    }

    // --- GitHub Release Auto-Update Detection ---

    fun setGithubRepoSlug(rawSlug: String) {
        val clean = GitHubUpdateManager.normalizeRepoSlug(rawSlug)
        viewModelScope.launch {
            repository.setGithubRepoSlug(clean)
            if (clean.isNotBlank()) {
                _snackbarMessages.tryEmit("Linked GitHub repo: $clean")
                updateManager.checkNow { msg -> _snackbarMessages.tryEmit(msg) }
            } else {
                _snackbarMessages.tryEmit("Unlinked GitHub repository")
            }
        }
    }

    fun setGlobalUpdateSource(rawUrlOrSlug: String) {
        if (!isAdmin.value) {
            _snackbarMessages.tryEmit("Only admins can change the global update source")
            return
        }
        viewModelScope.launch {
            val result = localSignaling.updateGlobalUpdateSource(rawUrlOrSlug)
            result.onSuccess { saved ->
                repository.setGithubRepoSlug(saved.repoSlug)
                _snackbarMessages.tryEmit("Global update source saved: ${saved.url}")
                updateManager.checkNow { msg -> _snackbarMessages.tryEmit(msg) }
            }.onFailure { err ->
                _snackbarMessages.tryEmit(err.message ?: "Failed to update global update source")
            }
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoCheckUpdates(enabled) }
    }

    fun checkForUpdatesNow() {
        updateManager.checkNow { msg -> _snackbarMessages.tryEmit(msg) }
    }

    fun openUpdateScreen() {
        updateManager.openUpdateScreen()
    }

    fun dismissUpdatePrompt() {
        updateManager.dismissPromptForNow()
    }

    fun skipAvailableUpdate() {
        updateManager.skipCurrentUpdate()
    }

    fun startInAppUpdateDownload(release: GitHubReleaseInfo) {
        updateManager.startInAppDownload(release)
    }

    fun cancelInAppUpdateDownload() {
        updateManager.cancelInAppDownload()
    }

    fun installDownloadedUpdate(context: Context) {
        when (updateManager.installDownloadedUpdate(context)) {
            ApkInstallResult.LAUNCHED_INSTALLER -> Unit
            ApkInstallResult.NEEDS_UNKNOWN_SOURCES_PERMISSION -> {
                _snackbarMessages.tryEmit("Enable 'Allow from this source' for OurCall, then tap Install again.")
            }
            ApkInstallResult.OPENED_DOWNLOADS_FALLBACK -> {
                _snackbarMessages.tryEmit("Opened Downloads folder — tap the OurCall APK to install.")
            }
            ApkInstallResult.FAILED -> {
                _snackbarMessages.tryEmit("Could not open installer. Saved in Downloads/OurCall.")
            }
        }
    }

    fun openDownloadedUpdatesFolder(context: Context) {
        val opened = updateManager.openDownloadsFolder(context)
        if (!opened) {
            _snackbarMessages.tryEmit("Saved in Downloads/OurCall")
        }
    }

    fun launchExternalGitHubUpdate(context: Context, release: GitHubReleaseInfo) {
        val opened = updateManager.openExternalReleaseUrl(context, release)
        if (!opened) {
            _snackbarMessages.tryEmit("Unable to open GitHub release link in browser")
        }
    }

    fun dismissPeerVersionPrompt() {
        val notice = peerNewerVersionPrompt.value ?: return
        dismissedPeerVersions.update { it + "${notice.peerDeviceId}_${notice.peerVersionCode}" }
    }

    fun acceptPeerVersionUpdate() {
        val notice = peerNewerVersionPrompt.value ?: return
        dismissedPeerVersions.update { it + "${notice.peerDeviceId}_${notice.peerVersionCode}" }
        updateManager.startPeerSuggestedInAppUpdate(
            peerRepoSlug = notice.peerGithubRepo,
            fallbackLocalRepoSlug = settings.value.githubRepoSlug,
            onError = { msg -> _snackbarMessages.tryEmit(msg) }
        )
    }

    // --- Encrypted ZIP Backup & Restore ---

    suspend fun inspectBackupZip(uri: Uri): Result<InspectedBackupHeader> {
        return withContext(Dispatchers.IO) {
            backupManager.inspectBackupZip(uri)
        }
    }

    fun startEncryptedBackup(password: String, lockToThisDevice: Boolean) {
        backupManager.startEncryptedBackup(
            password = password,
            lockToThisDevice = lockToThisDevice
        ) { _, msg ->
            _snackbarMessages.tryEmit(msg)
        }
    }

    fun startEncryptedRestore(uri: Uri, password: String) {
        backupManager.startEncryptedRestore(
            zipUri = uri,
            password = password
        ) { ok, msg ->
            _snackbarMessages.tryEmit(msg)
            if (ok) {
                localSignaling.refreshAdvertising()
            }
        }
    }

    fun startPeerChatBackup(peer: FriendEntity, password: String, lockToThisDevice: Boolean) {
        backupManager.startPeerChatBackup(
            peer = peer,
            password = password,
            lockToThisDevice = lockToThisDevice
        ) { _, msg ->
            _snackbarMessages.tryEmit(msg)
        }
    }

    fun startPeerChatRestore(peer: FriendEntity, uri: Uri, password: String) {
        backupManager.startPeerChatRestore(
            targetPeer = peer,
            zipUri = uri,
            password = password
        ) { _, msg ->
            _snackbarMessages.tryEmit(msg)
        }
    }

    fun cancelBackupOperation() {
        backupManager.cancelActiveOperation()
    }

    fun resetBackupState() {
        backupManager.resetState()
    }

    fun openBackupFolder(context: Context) {
        if (!backupManager.openBackupFolder(context)) {
            _snackbarMessages.tryEmit("Saved in Downloads/OurCall Backup")
        }
    }

    fun shareBackupZip(context: Context, uri: Uri, fileName: String) {
        if (!backupManager.shareBackupZip(context, uri, fileName)) {
            _snackbarMessages.tryEmit("Saved in Downloads/OurCall Backup/$fileName")
        }
    }

    fun deleteAllMessages(context: Context) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.deleteAllMessages()
            }
            com.example.call.CallNotificationManager.cancelAllChatNotifications(context)
            _snackbarMessages.tryEmit("All messages deleted")
        }
    }

    fun logout(context: Context, onComplete: () -> Unit) {
        viewModelScope.launch {
            val currentProfile = withContext(Dispatchers.IO) { repository.getProfileOnce() }
            runCatching { callCoordinator.endActiveCall() }
            withContext(Dispatchers.IO) {
                if (currentProfile != null) {
                    localSignaling.markOfflineAndStop(currentProfile.username, currentProfile.deviceId)
                } else {
                    localSignaling.stop()
                }
                repository.deleteProfileOnly()
            }
            com.example.call.CallNotificationManager.cancelAllChatNotifications(context)
            com.example.call.CallNotificationManager.cancelAllCallNotifications(context)
            _snackbarMessages.tryEmit("Logged out")
            onComplete()
        }
    }

    fun deleteAccount(context: Context, onComplete: () -> Unit) {
        viewModelScope.launch {
            val currentProfile = withContext(Dispatchers.IO) { repository.getProfileOnce() }
            runCatching { callCoordinator.endActiveCall() }
            withContext(Dispatchers.IO) {
                if (currentProfile != null) {
                    localSignaling.deleteAccountAndStop(currentProfile.username, currentProfile.deviceId)
                } else {
                    localSignaling.stop()
                }
                repository.wipeAllAccountData()
            }
            com.example.call.CallNotificationManager.cancelAllChatNotifications(context)
            com.example.call.CallNotificationManager.cancelAllCallNotifications(context)
            _snackbarMessages.tryEmit("Account and all data deleted")
            onComplete()
        }
    }

    companion object {
        fun factory(app: PulseCallApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PulseCallViewModel(
                    repository = app.repository,
                    localSignaling = app.localSignaling,
                    connectivityMonitor = app.connectivityMonitor,
                    callCoordinator = app.callCoordinator,
                    liveLocationManager = app.liveLocationManager,
                    updateManager = app.updateManager,
                    backupManager = app.backupManager
                ) as T
            }
        }
    }
}
