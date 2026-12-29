package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PulseCallDao {

    // --- Local Profile ---
    @Query("SELECT * FROM local_profile WHERE id = 1 LIMIT 1")
    fun observeProfile(): Flow<LocalProfileEntity?>

    @Query("SELECT * FROM local_profile WHERE id = 1 LIMIT 1")
    suspend fun getProfileOnce(): LocalProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: LocalProfileEntity)

    // --- Friends ---
    @Query("SELECT * FROM friends ORDER BY isFavorite DESC, lastSeenAt DESC, username ASC")
    fun observeFriends(): Flow<List<FriendEntity>>

    @Query("SELECT * FROM friends")
    suspend fun getFriendsOnce(): List<FriendEntity>

    @Query("SELECT * FROM friends WHERE friendDeviceId = :deviceId LIMIT 1")
    suspend fun getFriendByDeviceId(deviceId: String): FriendEntity?

    @Query("SELECT * FROM friends WHERE LOWER(username) = LOWER(:username) LIMIT 1")
    suspend fun getFriendByUsername(username: String): FriendEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFriend(friend: FriendEntity)

    @Query("UPDATE friends SET lastHostAddress = :host, lastPort = :port, lastSeenAt = :seenAt WHERE friendDeviceId = :deviceId")
    suspend fun updateFriendEndpoint(deviceId: String, host: String, port: Int, seenAt: Long)

    @Query("UPDATE friends SET lastSeenAt = :seenAt WHERE friendDeviceId = :deviceId")
    suspend fun updateFriendLastSeen(deviceId: String, seenAt: Long)

    @Query("UPDATE friends SET publicKeyBase64 = :publicKey, safetyCode = :safetyCode, lastSeenAt = :seenAt WHERE friendDeviceId = :deviceId")
    suspend fun updateFriendKey(deviceId: String, publicKey: String, safetyCode: String, seenAt: Long)

    @Query("UPDATE friends SET pairingSource = :pairingSource WHERE friendDeviceId = :deviceId")
    suspend fun updateFriendPairingSource(deviceId: String, pairingSource: String)

    @Query("UPDATE friends SET isFavorite = :favorite WHERE friendDeviceId = :deviceId")
    suspend fun setFriendFavorite(deviceId: String, favorite: Boolean)

    @Query("DELETE FROM friends WHERE friendDeviceId = :deviceId")
    suspend fun deleteFriend(deviceId: String)

    // --- Call History ---
    @Query("SELECT * FROM call_records ORDER BY startedAt DESC")
    fun observeCallHistory(): Flow<List<CallRecordEntity>>

    @Query("SELECT * FROM call_records WHERE friendDeviceId = :friendDeviceId ORDER BY startedAt DESC")
    suspend fun getCallHistoryForFriend(friendDeviceId: String): List<CallRecordEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCallRecordIfAbsent(record: CallRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCallRecord(record: CallRecordEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCallRecords(records: List<CallRecordEntity>): List<Long>

    @Query("DELETE FROM call_records WHERE friendDeviceId = :friendDeviceId")
    suspend fun deleteCallsForFriend(friendDeviceId: String)

    @Query("DELETE FROM call_records WHERE callId IN (:callIds)")
    suspend fun deleteCallRecordsByIds(callIds: List<String>)

    // --- P2P Chat Messages ---
    @Query("SELECT * FROM chat_messages WHERE peerDeviceId = :peerDeviceId ORDER BY createdAt ASC")
    fun observeChatMessages(peerDeviceId: String): Flow<List<ChatMessageEntity>>

    @Query(
        """
        SELECT c.* FROM chat_messages c
        INNER JOIN (
            SELECT peerDeviceId, MAX(createdAt) AS maxCreated
            FROM chat_messages
            GROUP BY peerDeviceId
        ) latest
        ON c.peerDeviceId = latest.peerDeviceId AND c.createdAt = latest.maxCreated
        """
    )
    fun observeLatestMessagesByPeer(): Flow<List<ChatMessageEntity>>

    @Query("SELECT peerDeviceId, COUNT(*) AS unreadCount FROM chat_messages WHERE isUnread = 1 GROUP BY peerDeviceId")
    fun observeUnreadCounts(): Flow<List<PeerUnreadCount>>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE peerDeviceId = :peerDeviceId
          AND messageType IN ('IMAGE', 'VIDEO', 'AUDIO', 'VOICE_NOTE', 'FILE')
          AND isViewOnce = 0
          AND mediaPath IS NOT NULL
        ORDER BY createdAt DESC
        """
    )
    fun observeSharedMedia(peerDeviceId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getChatMessageById(messageId: String): ChatMessageEntity?

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE peerDeviceId = :peerDeviceId
          AND isOutgoing = 1
          AND deliveryStatus IN ('WAITING_FOR_ONLINE', 'FAILED', 'SENDING')
        ORDER BY createdAt ASC
        """
    )
    suspend fun getPendingOutgoingMessagesForPeer(peerDeviceId: String): List<ChatMessageEntity>

    @Query(
        """
        SELECT DISTINCT peerDeviceId FROM chat_messages
        WHERE isOutgoing = 1
          AND deliveryStatus IN ('WAITING_FOR_ONLINE', 'FAILED')
        """
    )
    suspend fun getPeersWithPendingOutgoingMessages(): List<String>

    @Query("SELECT * FROM chat_messages WHERE peerDeviceId = :peerDeviceId ORDER BY createdAt ASC")
    suspend fun getChatMessagesForPeerOnce(peerDeviceId: String): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChatMessage(message: ChatMessageEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChatMessagesIfAbsent(messages: List<ChatMessageEntity>): List<Long>

    @Query("UPDATE chat_messages SET deliveryStatus = :status WHERE messageId = :messageId")
    suspend fun updateChatDeliveryStatus(messageId: String, status: String)

    @Query("UPDATE chat_messages SET deliveryStatus = 'DELIVERED' WHERE messageId = :messageId AND deliveryStatus != 'READ'")
    suspend fun markChatDeliveredIfNotRead(messageId: String)

    @Query(
        """
        UPDATE chat_messages
        SET deliveryStatus = 'READ'
        WHERE peerDeviceId = :peerDeviceId
          AND isOutgoing = 1
          AND createdAt <= :upToCreatedAt
          AND deliveryStatus IN ('SENT', 'DELIVERED')
        """
    )
    suspend fun markOutgoingMessagesReadUpTo(peerDeviceId: String, upToCreatedAt: Long): Int

    @Query("UPDATE chat_messages SET isUnread = 0 WHERE peerDeviceId = :peerDeviceId AND isUnread = 1")
    suspend fun markPeerMessagesRead(peerDeviceId: String): Int

    @Query("UPDATE chat_messages SET isViewed = 1, mediaPath = NULL WHERE messageId = :messageId")
    suspend fun markViewOnceConsumed(messageId: String)

    @Query("UPDATE chat_messages SET reactionsJson = :reactionsJson WHERE messageId = :messageId")
    suspend fun updateChatReactions(messageId: String, reactionsJson: String?)

    @Query("DELETE FROM chat_messages WHERE messageId = :messageId")
    suspend fun deleteChatMessage(messageId: String)

    @Query("DELETE FROM chat_messages WHERE messageId IN (:messageIds)")
    suspend fun deleteChatMessagesByIds(messageIds: List<String>)

    @Query("SELECT * FROM call_records ORDER BY startedAt DESC")
    suspend fun getAllCallRecordsOnce(): List<CallRecordEntity>

    @Query("SELECT * FROM chat_messages ORDER BY createdAt ASC")
    suspend fun getAllChatMessagesOnce(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFriends(friends: List<FriendEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCallRecords(records: List<CallRecordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChatMessages(messages: List<ChatMessageEntity>)

    @Query("DELETE FROM chat_messages WHERE peerDeviceId = :peerDeviceId")
    suspend fun deleteChatMessagesForPeer(peerDeviceId: String)

    @Query("UPDATE call_records SET friendDeviceId = :newId, friendUsername = :username WHERE friendDeviceId = :oldId")
    suspend fun rebindCallRecordsFriend(oldId: String, newId: String, username: String): Int

    @Query("UPDATE chat_messages SET peerDeviceId = :newId WHERE peerDeviceId = :oldId")
    suspend fun rebindChatMessagesPeer(oldId: String, newId: String): Int

    @Query("UPDATE chat_messages SET senderDeviceId = :newId WHERE senderDeviceId = :oldId")
    suspend fun rebindChatMessagesSender(oldId: String, newId: String): Int

    @Query("DELETE FROM local_profile")
    suspend fun deleteProfile()

    @Query("DELETE FROM chat_messages")
    suspend fun deleteAllChatMessages()

    @Query("DELETE FROM call_records")
    suspend fun deleteAllCallRecords()

    @Query("DELETE FROM friends")
    suspend fun deleteAllFriends()
}
