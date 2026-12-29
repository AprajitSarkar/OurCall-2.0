package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.example.chat.AvatarStore
import com.example.chat.ChatMediaStorage
import com.example.crypto.CryptoManager
import com.example.crypto.LocalVaultCrypto
import com.example.data.local.ActiveCallRecoverySnapshot
import com.example.data.local.AppBackgroundStyle
import com.example.data.local.AppThemePreset
import com.example.data.local.CallDirection
import com.example.data.local.CallRecordEntity
import com.example.data.local.CallStatus
import com.example.data.local.CallType
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.data.local.FpsOption
import com.example.data.local.FriendEntity
import com.example.data.local.LocalProfileEntity
import com.example.data.local.PeerUnreadCount
import com.example.data.local.PulseCallDao
import com.example.data.local.ResolutionOption
import com.example.data.local.SettingsDataStore
import com.example.data.local.ThemeMode
import com.example.data.local.UserSettings
import com.example.data.local.VideoQualityPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class RestoredBundleResult(
    val friendDeviceId: String,
    val friendUsername: String,
    val newCallCount: Int,
    val newMsgCount: Int,
    val myAvatarBytes: ByteArray? = null,
    val myAvatarHash: String = ""
)

/**
 * Single source of truth for strictly on-device user identity, pinned-key friends,
 * call logs, P2P chat messages, settings, and encrypted peer-to-peer recovery payloads.
 */
class PulseCallRepository(
    private val context: Context,
    private val dao: PulseCallDao,
    private val settingsStore: SettingsDataStore
) {
    val profileFlow: Flow<LocalProfileEntity?> = dao.observeProfile()
    val friendsFlow: Flow<List<FriendEntity>> = dao.observeFriends()
    val callHistoryFlow: Flow<List<CallRecordEntity>> = dao.observeCallHistory()
    val settingsFlow: Flow<UserSettings> = settingsStore.settingsFlow
    val activeCallRecoveryFlow: Flow<ActiveCallRecoverySnapshot?> = settingsStore.activeCallRecoveryFlow

    val latestChatByPeerFlow: Flow<Map<String, ChatMessageEntity>> =
        dao.observeLatestMessagesByPeer().map { list ->
            list.map { decryptMessageFromDisk(it) }.associateBy { it.peerDeviceId }
        }.flowOn(Dispatchers.Default)

    val unreadCountsFlow: Flow<Map<String, Int>> =
        dao.observeUnreadCounts().map { list -> list.associate { it.peerDeviceId to it.unreadCount } }

    fun observeChatMessages(peerDeviceId: String): Flow<List<ChatMessageEntity>> =
        dao.observeChatMessages(peerDeviceId)
            .map { list -> list.map { decryptMessageFromDisk(it) } }
            .flowOn(Dispatchers.Default)

    fun observeSharedMedia(peerDeviceId: String): Flow<List<ChatMessageEntity>> =
        dao.observeSharedMedia(peerDeviceId)
            .map { list -> list.map { decryptMessageFromDisk(it) } }
            .flowOn(Dispatchers.Default)

    private fun encryptMessageForDisk(message: ChatMessageEntity): ChatMessageEntity {
        return message.copy(
            textContent = LocalVaultCrypto.encryptText(context, message.textContent),
            fileName = LocalVaultCrypto.encryptNullableText(context, message.fileName)
        )
    }

    private fun decryptMessageFromDisk(message: ChatMessageEntity): ChatMessageEntity {
        return message.copy(
            textContent = LocalVaultCrypto.decryptText(context, message.textContent),
            fileName = LocalVaultCrypto.decryptNullableText(context, message.fileName)
        )
    }

    @SuppressLint("HardwareIds")
    fun getPersistentDeviceId(): String {
        val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        return if (!raw.isNullOrBlank()) {
            raw
        } else {
            "device-${UUID.nameUUIDFromBytes(context.packageName.toByteArray())}"
        }
    }

    suspend fun getProfileOnce(): LocalProfileEntity? = dao.getProfileOnce()

    suspend fun createOrUpdateProfile(
        username: String,
        preGeneratedKeys: CryptoManager.EncodedKeyPair? = null
    ): LocalProfileEntity {
        val trimmed = username.trim()
        val existing = dao.getProfileOnce()
        val deviceId = existing?.deviceId ?: getPersistentDeviceId()
        val keys = when {
            existing != null && existing.publicKeyBase64.isNotBlank() ->
                CryptoManager.EncodedKeyPair(existing.publicKeyBase64, existing.privateKeyBase64)
            preGeneratedKeys != null && preGeneratedKeys.publicKeyBase64.isNotBlank() ->
                preGeneratedKeys
            else ->
                CryptoManager.generateIdentityKeyPair()
        }
        val entity = LocalProfileEntity(
            id = 1,
            deviceId = deviceId,
            username = trimmed,
            publicKeyBase64 = keys.publicKeyBase64,
            privateKeyBase64 = keys.privateKeyBase64,
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        dao.saveProfile(entity)
        return entity
    }

    suspend fun upsertFriend(
        friendDeviceId: String,
        username: String,
        peerPublicKeyBase64: String,
        hostAddress: String? = null,
        port: Int = 0,
        pairingSource: String = ""
    ): FriendEntity {
        val myProfile = dao.getProfileOnce()
        val existing = dao.getFriendByDeviceId(friendDeviceId)
        val safetyCode = if (myProfile != null && peerPublicKeyBase64.isNotBlank()) {
            CryptoManager.computeSafetyCode(myProfile.publicKeyBase64, peerPublicKeyBase64)
        } else {
            existing?.safetyCode ?: ""
        }
        val friend = FriendEntity(
            friendDeviceId = friendDeviceId,
            username = username,
            publicKeyBase64 = peerPublicKeyBase64.ifBlank { existing?.publicKeyBase64.orEmpty() },
            safetyCode = safetyCode,
            lastHostAddress = hostAddress ?: existing?.lastHostAddress,
            lastPort = if (port > 0) port else (existing?.lastPort ?: 0),
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            lastSeenAt = System.currentTimeMillis(),
            isFavorite = existing?.isFavorite ?: false,
            pairingSource = pairingSource.ifBlank { existing?.pairingSource.orEmpty() }
        )
        dao.upsertFriend(friend)
        return friend
    }

    suspend fun getFriendByDeviceId(deviceId: String): FriendEntity? = dao.getFriendByDeviceId(deviceId)

    suspend fun getFriendByUsername(username: String): FriendEntity? {
        if (username.isBlank()) return null
        return dao.getFriendByUsername(username.trim())
    }

    suspend fun migrateFriendDeviceId(
        oldFriend: FriendEntity,
        newDeviceId: String,
        newUsername: String,
        newPublicKeyBase64: String,
        pairingSource: String = "Pending recovery"
    ): FriendEntity {
        if (oldFriend.friendDeviceId == newDeviceId) {
            if (newPublicKeyBase64.isNotBlank() && newPublicKeyBase64 != oldFriend.publicKeyBase64) {
                updateFriendPublicKey(newDeviceId, newPublicKeyBase64)
            }
            return dao.getFriendByDeviceId(newDeviceId) ?: oldFriend
        }
        val myProfile = dao.getProfileOnce()
        val effectivePubKey = newPublicKeyBase64.ifBlank { oldFriend.publicKeyBase64 }
        val safetyCode = if (myProfile != null && effectivePubKey.isNotBlank()) {
            CryptoManager.computeSafetyCode(myProfile.publicKeyBase64, effectivePubKey)
        } else {
            oldFriend.safetyCode
        }
        val migrated = oldFriend.copy(
            friendDeviceId = newDeviceId,
            username = newUsername.ifBlank { oldFriend.username },
            publicKeyBase64 = effectivePubKey,
            safetyCode = safetyCode,
            lastSeenAt = System.currentTimeMillis(),
            pairingSource = pairingSource.ifBlank { oldFriend.pairingSource }
        )
        dao.upsertFriend(migrated)
        dao.rebindCallRecordsFriend(oldFriend.friendDeviceId, newDeviceId, migrated.username)
        dao.rebindChatMessagesPeer(oldFriend.friendDeviceId, newDeviceId)
        dao.rebindChatMessagesSender(oldFriend.friendDeviceId, newDeviceId)
        dao.deleteFriend(oldFriend.friendDeviceId)
        AvatarStore.copyPeerAvatar(context, oldFriend.friendDeviceId, newDeviceId)
        AvatarStore.registerPeerUsername(newDeviceId, migrated.username)
        return migrated
    }

    suspend fun getFriendsOnce(): List<FriendEntity> = dao.getFriendsOnce()

    suspend fun updateFriendEndpoint(deviceId: String, host: String, port: Int) {
        dao.updateFriendEndpoint(deviceId, host, port, System.currentTimeMillis())
    }

    suspend fun updateFriendLastSeen(deviceId: String, seenAt: Long) {
        if (seenAt > 0L) {
            dao.updateFriendLastSeen(deviceId, seenAt)
        }
    }

    suspend fun updateFriendPublicKey(deviceId: String, newPublicKeyBase64: String) {
        if (newPublicKeyBase64.isBlank()) return
        val myProfile = dao.getProfileOnce() ?: return
        val updatedSafety = CryptoManager.computeSafetyCode(myProfile.publicKeyBase64, newPublicKeyBase64)
        dao.updateFriendKey(
            deviceId = deviceId,
            publicKey = newPublicKeyBase64,
            safetyCode = updatedSafety,
            seenAt = System.currentTimeMillis()
        )
    }

    suspend fun updateFriendPairingSource(deviceId: String, pairingSource: String) {
        dao.updateFriendPairingSource(deviceId, pairingSource)
    }

    suspend fun setFriendFavorite(deviceId: String, favorite: Boolean) {
        dao.setFriendFavorite(deviceId, favorite)
    }

    suspend fun removeFriend(deviceId: String) {
        dao.deleteFriend(deviceId)
        dao.deleteCallsForFriend(deviceId)
        dao.deleteChatMessagesForPeer(deviceId)
    }

    suspend fun saveCallRecord(record: CallRecordEntity) {
        dao.upsertCallRecord(record)
    }

    suspend fun recordCall(
        callId: String,
        friendDeviceId: String,
        friendUsername: String,
        callType: CallType,
        direction: CallDirection,
        status: CallStatus,
        startedAt: Long,
        durationSeconds: Long,
        pendingPeerSync: Boolean = false,
        isUnreadLog: Boolean = false
    ): CallRecordEntity {
        val entity = CallRecordEntity(
            callId = callId,
            friendDeviceId = friendDeviceId,
            friendUsername = friendUsername,
            callType = callType.name,
            direction = direction.name,
            status = status.name,
            startedAt = startedAt,
            durationSeconds = durationSeconds
        )
        dao.upsertCallRecord(entity)

        // Also log inline CALL_LOG card directly inside the peer's chat thread
        val myDeviceId = dao.getProfileOnce()?.deviceId.orEmpty()
        val endAt = startedAt + (durationSeconds * 1000L)
        val label = when (status) {
            CallStatus.COMPLETED -> if (callType == CallType.VIDEO) "Video call" else "Voice call"
            CallStatus.MISSED -> if (direction == CallDirection.INCOMING) "Missed call" else "No answer"
            CallStatus.DECLINED -> "Declined call"
        }
        dao.upsertChatMessage(
            encryptMessageForDisk(
                ChatMessageEntity(
                    messageId = "call_log_$callId",
                    peerDeviceId = friendDeviceId,
                    senderDeviceId = if (direction == CallDirection.OUTGOING) myDeviceId else friendDeviceId,
                    isOutgoing = direction == CallDirection.OUTGOING,
                    messageType = ChatMessageType.CALL_LOG.name,
                    textContent = label,
                    durationSeconds = durationSeconds,
                    deliveryStatus = if (pendingPeerSync) ChatDeliveryStatus.WAITING_FOR_ONLINE.name else ChatDeliveryStatus.DELIVERED.name,
                    isUnread = isUnreadLog,
                    createdAt = startedAt,
                    callType = callType.name,
                    callEndAt = endAt
                )
            )
        )
        return entity
    }

    // --- Chat Persistence (Encrypted at rest in SQLite via LocalVaultCrypto) ---
    suspend fun saveChatMessage(message: ChatMessageEntity) {
        dao.upsertChatMessage(encryptMessageForDisk(message))
    }

    suspend fun getChatMessageById(messageId: String): ChatMessageEntity? =
        dao.getChatMessageById(messageId)?.let { decryptMessageFromDisk(it) }

    suspend fun getPendingOutgoingMessagesForPeer(peerDeviceId: String): List<ChatMessageEntity> =
        dao.getPendingOutgoingMessagesForPeer(peerDeviceId).map { decryptMessageFromDisk(it) }

    suspend fun getPeersWithPendingOutgoingMessages(): List<String> =
        dao.getPeersWithPendingOutgoingMessages()

    suspend fun getAllCallRecordsOnce(): List<CallRecordEntity> =
        dao.getAllCallRecordsOnce()

    suspend fun getAllChatMessagesOnce(): List<ChatMessageEntity> =
        dao.getAllChatMessagesOnce().map { decryptMessageFromDisk(it) }

    suspend fun restoreBackupData(
        friends: List<FriendEntity>,
        callRecords: List<CallRecordEntity>,
        chatMessages: List<ChatMessageEntity>
    ) {
        if (friends.isNotEmpty()) {
            dao.upsertFriends(friends)
        }
        if (callRecords.isNotEmpty()) {
            dao.upsertCallRecords(callRecords)
        }
        if (chatMessages.isNotEmpty()) {
            dao.upsertChatMessages(chatMessages.map { encryptMessageForDisk(it) })
        }
    }

    /**
     * Migrates any legacy unencrypted chat rows, media files, or avatars in app private storage
     * into hardware-backed AES-256-GCM encrypted vault format so nothing on disk is readable.
     */
    suspend fun migrateLegacyPlaintextStorageToEncryptedVault() {
        val rawMessages = dao.getAllChatMessagesOnce()
        val needsEncrypt = rawMessages.filter { msg ->
            (msg.textContent.isNotEmpty() && !LocalVaultCrypto.isEncryptedText(msg.textContent)) ||
                (!msg.fileName.isNullOrEmpty() && !LocalVaultCrypto.isEncryptedText(msg.fileName))
        }
        if (needsEncrypt.isNotEmpty()) {
            dao.upsertChatMessages(needsEncrypt.map { encryptMessageForDisk(it) })
        }
        ChatMediaStorage.encryptAllExistingPrivateMedia(context)
        AvatarStore.encryptAllExistingAvatars(context)
    }

    suspend fun updateChatDeliveryStatus(messageId: String, status: ChatDeliveryStatus) {
        dao.updateChatDeliveryStatus(messageId, status.name)
    }

    suspend fun markChatDeliveredIfNotRead(messageId: String) {
        dao.markChatDeliveredIfNotRead(messageId)
    }

    suspend fun markOutgoingMessagesReadUpTo(peerDeviceId: String, upToCreatedAt: Long): Int =
        dao.markOutgoingMessagesReadUpTo(peerDeviceId, upToCreatedAt)

    suspend fun markPeerMessagesRead(peerDeviceId: String): Int =
        dao.markPeerMessagesRead(peerDeviceId)

    /**
     * Toggles the current user's emoji reaction on a message and returns the new emoji
     * (empty string when removed) so signaling can sync the exact change to the peer.
     */
    suspend fun toggleMessageReaction(messageId: String, reactorId: String, emoji: String): String {
        val msg = dao.getChatMessageById(messageId) ?: return ""
        val map = try {
            val raw = msg.reactionsJson
            if (!raw.isNullOrBlank()) JSONObject(raw) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        val cleanEmoji = emoji.trim()
        val previous = map.optString(reactorId, "")
        val nextEmoji = if (cleanEmoji.isEmpty() || previous == cleanEmoji) "" else cleanEmoji
        if (nextEmoji.isEmpty()) {
            map.remove(reactorId)
        } else {
            map.put(reactorId, nextEmoji)
        }
        val updated = if (map.length() == 0) null else map.toString()
        dao.updateChatReactions(messageId, updated)
        return nextEmoji
    }

    suspend fun applyPeerReaction(messageId: String, reactorId: String, emoji: String) {
        val msg = dao.getChatMessageById(messageId) ?: return
        val map = try {
            val raw = msg.reactionsJson
            if (!raw.isNullOrBlank()) JSONObject(raw) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        val cleanEmoji = emoji.trim()
        if (cleanEmoji.isEmpty()) {
            map.remove(reactorId)
        } else {
            map.put(reactorId, cleanEmoji)
        }
        val updated = if (map.length() == 0) null else map.toString()
        dao.updateChatReactions(messageId, updated)
    }

    suspend fun consumeViewOnceMessage(messageId: String) {
        val msg = dao.getChatMessageById(messageId) ?: return
        ChatMediaStorage.secureDelete(msg.mediaPath)
        dao.markViewOnceConsumed(messageId)
    }

    /**
     * Immediately marks a One-Click View-Once file as expired in Room (so UI flips to
     * "This file is expired" right away and blocks re-opening), then deletes the private file
     * after [delayDeleteMillis] so the external viewer/installer finishes reading via FileProvider.
     */
    suspend fun consumeViewOnceMessageDelayedDelete(
        messageId: String,
        delayDeleteMillis: Long = 10_000L
    ) {
        val msg = dao.getChatMessageById(messageId) ?: return
        val pathToWipe = msg.mediaPath
        dao.markViewOnceConsumed(messageId)
        if (!pathToWipe.isNullOrBlank()) {
            delay(delayDeleteMillis.coerceIn(500L, 300_000L))
            ChatMediaStorage.secureDelete(pathToWipe)
        }
    }

    suspend fun deleteCallRecordsByIds(callIds: List<String>) {
        if (callIds.isNotEmpty()) dao.deleteCallRecordsByIds(callIds)
    }

    suspend fun deleteChatMessage(messageId: String) {
        val msg = dao.getChatMessageById(messageId)
        ChatMediaStorage.secureDelete(msg?.mediaPath)
        dao.deleteChatMessage(messageId)
    }

    suspend fun deleteChatMessagesByIds(messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        messageIds.forEach { id ->
            val msg = dao.getChatMessageById(id)
            ChatMediaStorage.secureDelete(msg?.mediaPath)
        }
        dao.deleteChatMessagesByIds(messageIds)
    }

    /**
     * Checks if a reconnecting/reinstalled peer matches an existing local friend by deviceId
     * OR by username (case-insensitive) when they deleted and recreated their account with a new deviceId.
     */
    suspend fun buildRecoveryBundleIfMatched(
        probeDeviceId: String,
        probeUsername: String,
        probeNewPublicKey: String
    ): String? {
        val myProfile = dao.getProfileOnce() ?: return null
        val matchedById = dao.getFriendByDeviceId(probeDeviceId)
        val matchedFriend = when {
            matchedById != null && matchedById.username.equals(probeUsername, ignoreCase = true) -> matchedById
            matchedById == null -> dao.getFriendByUsername(probeUsername)
            else -> null
        } ?: return null

        val friend = if (matchedFriend.friendDeviceId != probeDeviceId) {
            migrateFriendDeviceId(
                oldFriend = matchedFriend,
                newDeviceId = probeDeviceId,
                newUsername = probeUsername,
                newPublicKeyBase64 = probeNewPublicKey,
                pairingSource = "Recovered automatically"
            )
        } else {
            if (probeNewPublicKey.isNotBlank() && probeNewPublicKey != matchedFriend.publicKeyBase64) {
                val updatedSafety = CryptoManager.computeSafetyCode(
                    myProfile.publicKeyBase64,
                    probeNewPublicKey
                )
                dao.updateFriendKey(
                    deviceId = matchedFriend.friendDeviceId,
                    publicKey = probeNewPublicKey,
                    safetyCode = updatedSafety,
                    seenAt = System.currentTimeMillis()
                )
            }
            dao.getFriendByDeviceId(probeDeviceId) ?: matchedFriend
        }

        val calls = dao.getCallHistoryForFriend(friend.friendDeviceId).take(120)
        val callsArray = JSONArray()
        calls.forEach { call ->
            val peerDirection = if (call.direction == CallDirection.OUTGOING.name) {
                CallDirection.INCOMING.name
            } else {
                CallDirection.OUTGOING.name
            }
            callsArray.put(
                JSONObject().apply {
                    put("callId", call.callId)
                    put("callType", call.callType)
                    put("direction", peerDirection)
                    put("status", call.status)
                    put("startedAt", call.startedAt)
                    put("durationSeconds", call.durationSeconds)
                }
            )
        }

        // Bundle recent text & call-log messages so the reinstalled peer automatically restores
        // their conversation history directly phone-to-phone (capped safely under RTDB / DC limit).
        val allMessages = dao.getChatMessagesForPeerOnce(friend.friendDeviceId)
            .map { decryptMessageFromDisk(it) }
            .filter {
                it.messageType == ChatMessageType.TEXT.name ||
                    it.messageType == ChatMessageType.CALL_LOG.name
            }
        val selectedMessages = mutableListOf<ChatMessageEntity>()
        var approxChars = 0
        for (msg in allMessages.asReversed()) {
            val est = msg.textContent.length.coerceAtMost(1500) + 140
            if (selectedMessages.size >= 200 || approxChars + est > 38_000) break
            selectedMessages.add(msg)
            approxChars += est
        }
        selectedMessages.reverse()

        val messagesArray = JSONArray()
        selectedMessages.forEach { msg ->
            val peerIsOutgoing = !msg.isOutgoing
            messagesArray.put(
                JSONObject().apply {
                    put("messageId", msg.messageId)
                    put("senderDeviceId", if (peerIsOutgoing) probeDeviceId else myProfile.deviceId)
                    put("isOutgoing", peerIsOutgoing)
                    put("messageType", msg.messageType)
                    put("textContent", msg.textContent.take(1500))
                    put("durationSeconds", msg.durationSeconds)
                    put("createdAt", msg.createdAt)
                    if (!msg.callType.isNullOrBlank()) put("callType", msg.callType)
                    put("callEndAt", msg.callEndAt)
                }
            )
        }

        val peerCachedAvatar = AvatarStore.getPeerAvatarBytes(context, friend.friendDeviceId)
            ?.takeIf { it.isNotEmpty() && it.size <= 55 * 1024 }
        val peerCachedAvatarHash = if (peerCachedAvatar != null) {
            AvatarStore.getPeerAvatarHash(context, friend.friendDeviceId)
        } else {
            ""
        }

        return JSONObject().apply {
            put("senderDeviceId", myProfile.deviceId)
            put("senderUsername", myProfile.username)
            put("senderPublicKey", myProfile.publicKeyBase64)
            put("addedAt", friend.addedAt)
            put("calls", callsArray)
            put("messages", messagesArray)
            if (peerCachedAvatar != null) {
                put("yourAvatarBase64", Base64.encodeToString(peerCachedAvatar, Base64.NO_WRAP))
                put("yourAvatarHash", peerCachedAvatarHash)
            }
        }.toString()
    }

    suspend fun ingestRecoveryBundle(
        bundleJson: String,
        hostAddress: String? = null,
        port: Int = 0
    ): Triple<String, Int, Int>? {
        val detailed = ingestRecoveryBundleDetailed(bundleJson, hostAddress, port) ?: return null
        return Triple(detailed.friendUsername, detailed.newCallCount, detailed.newMsgCount)
    }

    suspend fun ingestRecoveryBundleDetailed(
        bundleJson: String,
        hostAddress: String? = null,
        port: Int = 0
    ): RestoredBundleResult? {
        return try {
            val obj = JSONObject(bundleJson)
            val senderDeviceId = obj.getString("senderDeviceId")
            val senderUsername = obj.getString("senderUsername")
            val senderPublicKey = obj.optString("senderPublicKey", "")
            val existingByUsername = dao.getFriendByUsername(senderUsername)
            if (existingByUsername != null && existingByUsername.friendDeviceId != senderDeviceId) {
                migrateFriendDeviceId(
                    oldFriend = existingByUsername,
                    newDeviceId = senderDeviceId,
                    newUsername = senderUsername,
                    newPublicKeyBase64 = senderPublicKey,
                    pairingSource = "Recovered automatically"
                )
            }
            upsertFriend(
                friendDeviceId = senderDeviceId,
                username = senderUsername,
                peerPublicKeyBase64 = senderPublicKey,
                hostAddress = hostAddress,
                port = port,
                pairingSource = "Recovered automatically"
            )
            val callsArray = obj.optJSONArray("calls") ?: JSONArray()
            val records = mutableListOf<CallRecordEntity>()
            for (i in 0 until callsArray.length()) {
                val c = callsArray.getJSONObject(i)
                records.add(
                    CallRecordEntity(
                        callId = c.getString("callId"),
                        friendDeviceId = senderDeviceId,
                        friendUsername = senderUsername,
                        callType = c.optString("callType", CallType.VIDEO.name),
                        direction = c.optString("direction", CallDirection.INCOMING.name),
                        status = c.optString("status", CallStatus.COMPLETED.name),
                        startedAt = c.optLong("startedAt", System.currentTimeMillis()),
                        durationSeconds = c.optLong("durationSeconds", 0L)
                    )
                )
            }
            val newCallCount = if (records.isNotEmpty()) {
                dao.insertCallRecords(records).count { it != -1L }
            } else {
                0
            }

            val messagesArray = obj.optJSONArray("messages") ?: JSONArray()
            val restoredMessages = mutableListOf<ChatMessageEntity>()
            for (i in 0 until messagesArray.length()) {
                val m = messagesArray.getJSONObject(i)
                val msgId = m.optString("messageId", "")
                if (msgId.isBlank()) continue
                val entity = ChatMessageEntity(
                    messageId = msgId,
                    peerDeviceId = senderDeviceId,
                    senderDeviceId = m.optString("senderDeviceId", senderDeviceId),
                    isOutgoing = m.optBoolean("isOutgoing", false),
                    messageType = m.optString("messageType", ChatMessageType.TEXT.name),
                    textContent = m.optString("textContent", ""),
                    durationSeconds = m.optLong("durationSeconds", 0L),
                    deliveryStatus = ChatDeliveryStatus.DELIVERED.name,
                    isUnread = false,
                    createdAt = m.optLong("createdAt", System.currentTimeMillis()),
                    callType = m.optString("callType", "").takeIf { it.isNotBlank() },
                    callEndAt = m.optLong("callEndAt", 0L)
                )
                restoredMessages.add(encryptMessageForDisk(entity))
            }
            val newMsgCount = if (restoredMessages.isNotEmpty()) {
                dao.insertChatMessagesIfAbsent(restoredMessages).count { it != -1L }
            } else {
                0
            }
            val myAvatarB64 = obj.optString("yourAvatarBase64", "")
            val myAvatarHash = obj.optString("yourAvatarHash", "")
            val myAvatarBytes = if (myAvatarB64.isNotBlank()) {
                runCatching { Base64.decode(myAvatarB64, Base64.NO_WRAP) }.getOrNull()
            } else {
                null
            }
            if (myAvatarBytes != null && myAvatarBytes.isNotEmpty() &&
                AvatarStore.getMyAvatarBytes(context) == null
            ) {
                AvatarStore.restoreMyAvatarBytes(context, myAvatarBytes, myAvatarHash)
            }
            RestoredBundleResult(
                friendDeviceId = senderDeviceId,
                friendUsername = senderUsername,
                newCallCount = newCallCount,
                newMsgCount = newMsgCount,
                myAvatarBytes = myAvatarBytes,
                myAvatarHash = myAvatarHash
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun deleteAllMessages() {
        ChatMediaStorage.deleteAllMedia(context)
        dao.deleteAllChatMessages()
    }

    suspend fun deleteProfileOnly() {
        dao.deleteProfile()
        settingsStore.clearActiveCallRecovery()
    }

    suspend fun wipeAllAccountData() {
        ChatMediaStorage.deleteAllMedia(context)
        AvatarStore.clearMyAvatar(context)
        AvatarStore.clearAllPeerAvatars(context)
        dao.deleteAllChatMessages()
        dao.deleteAllCallRecords()
        dao.deleteAllFriends()
        dao.deleteProfile()
        settingsStore.clearActiveCallRecovery()
    }

    // --- Settings delegates ---
    suspend fun setPublicDiscoverable(enabled: Boolean) = settingsStore.setPublicDiscoverable(enabled)
    suspend fun setSecureScreenEnabled(enabled: Boolean) = settingsStore.setSecureScreenEnabled(enabled)
    suspend fun setNoiseSuppressionEnabled(enabled: Boolean) = settingsStore.setNoiseSuppressionEnabled(enabled)
    suspend fun setThemeMode(mode: ThemeMode) = settingsStore.setThemeMode(mode)
    suspend fun setVideoQualityPreset(preset: VideoQualityPreset) = settingsStore.setVideoQualityPreset(preset)
    suspend fun setCameraResolution(option: ResolutionOption) = settingsStore.setCameraResolution(option)
    suspend fun setCameraFps(option: FpsOption) = settingsStore.setCameraFps(option)
    suspend fun setScreenShareResolution(option: ResolutionOption) = settingsStore.setScreenShareResolution(option)
    suspend fun setScreenShareFps(option: FpsOption) = settingsStore.setScreenShareFps(option)
    suspend fun setAdaptiveBitrateEnabled(enabled: Boolean) = settingsStore.setAdaptiveBitrateEnabled(enabled)
    suspend fun setSaveChatMediaToGallery(enabled: Boolean) = settingsStore.setSaveChatMediaToGallery(enabled)
    suspend fun setThemePreset(preset: AppThemePreset) = settingsStore.setThemePreset(preset)
    suspend fun setBackgroundStyle(style: AppBackgroundStyle) = settingsStore.setBackgroundStyle(style)
    suspend fun setSurfaceTransparency(alpha: Float) = settingsStore.setSurfaceTransparency(alpha)
    suspend fun saveActiveCallRecovery(snapshot: ActiveCallRecoverySnapshot) = settingsStore.saveActiveCallRecovery(snapshot)
    suspend fun clearActiveCallRecovery() = settingsStore.clearActiveCallRecovery()
    suspend fun setGithubRepoSlug(slug: String) = settingsStore.setGithubRepoSlug(slug)
    suspend fun syncBuildGitHubRepoIfChanged() = settingsStore.syncBuildGitHubRepoIfChanged()
    suspend fun setAutoCheckUpdates(enabled: Boolean) = settingsStore.setAutoCheckUpdates(enabled)
    suspend fun setSkippedUpdateId(updateId: String) = settingsStore.setSkippedUpdateId(updateId)
    suspend fun setScreenshotCaptureMode(mode: com.example.data.local.ScreenshotCaptureMode) =
        settingsStore.setScreenshotCaptureMode(mode)
    suspend fun setScreenshotFlashEnabled(enabled: Boolean) =
        settingsStore.setScreenshotFlashEnabled(enabled)
    suspend fun setPreferredAudioOutputType(typeName: String) =
        settingsStore.setPreferredAudioOutputType(typeName)
}
