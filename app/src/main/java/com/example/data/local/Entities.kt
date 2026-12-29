package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class CallType {
    AUDIO,
    VIDEO
}

enum class CallDirection {
    INCOMING,
    OUTGOING
}

enum class CallStatus {
    COMPLETED,
    MISSED,
    DECLINED
}

enum class ChatMessageType {
    TEXT,
    IMAGE,
    VIDEO,
    AUDIO,
    VOICE_NOTE,
    FILE,
    CALL_LOG,
    LOCATION,
    LIVE_LOCATION
}

enum class ChatDeliveryStatus {
    WAITING_FOR_ONLINE,
    SENDING,
    SENT,
    DELIVERED,
    READ,
    FAILED
}

/**
 * Single-row table holding this phone's local identity & E2EE cryptographic keypair.
 * Stored 100% on-device; never uploaded to any server.
 */
@Entity(tableName = "local_profile")
data class LocalProfileEntity(
    @PrimaryKey val id: Int = 1,
    val deviceId: String,
    val username: String,
    val publicKeyBase64: String,
    val privateKeyBase64: String,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Accepted friends stored strictly on each device with pinned cryptographic identity keys.
 */
@Entity(tableName = "friends")
data class FriendEntity(
    @PrimaryKey val friendDeviceId: String,
    val username: String,
    val publicKeyBase64: String,
    val safetyCode: String,
    val lastHostAddress: String? = null,
    val lastPort: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val lastSeenAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val pairingSource: String = ""
)

/**
 * Call history records shared identically between the two participating devices via P2P sync.
 */
@Entity(tableName = "call_records")
data class CallRecordEntity(
    @PrimaryKey val callId: String,
    val friendDeviceId: String,
    val friendUsername: String,
    val callType: String, // CallType.name
    val direction: String, // CallDirection.name
    val status: String, // CallStatus.name
    val startedAt: Long,
    val durationSeconds: Long = 0L
)

/**
 * Peer-to-peer chat messages, voice notes, media transfers, View-Once items, and inline call logs
 * stored strictly on-device in private storage.
 */
@Entity(
    tableName = "chat_messages",
    indices = [Index(value = ["peerDeviceId", "createdAt"])]
)
data class ChatMessageEntity(
    @PrimaryKey val messageId: String,
    val peerDeviceId: String,
    val senderDeviceId: String,
    val isOutgoing: Boolean,
    val messageType: String, // ChatMessageType.name
    val textContent: String = "",
    val mediaPath: String? = null,
    val mediaMime: String? = null,
    val fileName: String? = null,
    val fileSizeBytes: Long = 0L,
    val durationSeconds: Long = 0L,
    val isViewOnce: Boolean = false,
    val isViewed: Boolean = false,
    val deliveryStatus: String = ChatDeliveryStatus.SENT.name,
    val isUnread: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val callType: String? = null,
    val callEndAt: Long = 0L,
    val isVoiceNote: Boolean = false,
    val viewOnceDurationSeconds: Long = 0L,
    val replyToMessageId: String? = null,
    val replyToSender: String? = null,
    val replyToPreview: String? = null,
    val reactionsJson: String? = null
)

data class PeerUnreadCount(
    val peerDeviceId: String,
    val unreadCount: Int
)
