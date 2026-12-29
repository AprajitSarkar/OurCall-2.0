package com.example.p2p

import com.example.data.local.CallType

enum class PeerPresenceState {
    ONLINE,
    AWAY,
    OFFLINE
}

data class DiscoveredPeer(
    val deviceId: String,
    val username: String,
    val publicKeyBase64: String,
    val hostAddress: String,
    val port: Int,
    val publicDiscoverable: Boolean,
    val pairCode: String = "",
    val lastSeenAt: Long = System.currentTimeMillis(),
    val appVersion: String = "",
    val appVersionCode: Int = 0,
    val githubRepoSlug: String = "",
    val presenceState: PeerPresenceState = PeerPresenceState.ONLINE
)

data class IncomingFriendRequest(
    val fromDeviceId: String,
    val fromUsername: String,
    val fromPublicKeyBase64: String,
    val hostAddress: String,
    val port: Int,
    val receivedAt: Long = System.currentTimeMillis()
)

data class IncomingChatBanner(
    val id: Long = System.nanoTime(),
    val peerDeviceId: String,
    val peerUsername: String,
    val previewText: String
)

data class RoomParticipant(
    val deviceId: String,
    val username: String,
    val publicKeyBase64: String,
    val hostAddress: String,
    val port: Int,
    val joinedAt: Long = System.currentTimeMillis()
)

data class ActiveRoomLobby(
    val roomCode: String,
    val hostDeviceId: String,
    val hostUsername: String,
    val participants: List<RoomParticipant> = emptyList(),
    val roomQrUri: String = ""
)

enum class SignalType {
    ENCRYPTED_ENVELOPE,
    HELLO,
    HELLO_ACK,
    FRIEND_REQUEST,
    FRIEND_ACCEPT,
    FRIEND_REJECT,
    PAIR_HANDSHAKE,
    PAIR_HANDSHAKE_ACK,
    P2P_OFFER,
    P2P_ANSWER,
    P2P_ICE,
    RECOVERY_PROBE,
    RECOVERY_BUNDLE,
    CALL_OFFER,
    CALL_ANSWER,
    CALL_ICE,
    CALL_REJECT,
    CALL_END,
    ROOM_JOIN,
    ROOM_ROSTER,
    ROOM_LEAVE,
    TYPING_STATUS,
    CHAT_TEXT,
    CHAT_DELIVERED,
    CHAT_READ,
    CHAT_REACTION,
    CHAT_MEDIA_START,
    CHAT_MEDIA_CHUNK,
    CHAT_MEDIA_END,
    CHAT_MEDIA_CANCEL,
    CHAT_LOCATION,
    LIVE_LOCATION_UPDATE,
    MISSED_CALL_SYNC,
    AVATAR_REQUEST,
    AVATAR_SYNC_START,
    AVATAR_SYNC_CHUNK,
    AVATAR_SYNC_END
}

enum class InviteKind {
    OFFER,
    ANSWER
}

data class ServerlessInvitePayload(
    val kind: InviteKind,
    val callId: String,
    val callType: CallType,
    val deviceId: String,
    val username: String,
    val publicKeyBase64: String,
    val sdp: String,
    val dtlsFingerprint: String,
    val signature: String
)

data class IncomingLanCallOffer(
    val callId: String,
    val callType: CallType,
    val callerDeviceId: String,
    val callerUsername: String,
    val callerPublicKeyBase64: String,
    val callerHost: String,
    val callerPort: Int,
    val offerSdp: String,
    val dtlsFingerprint: String,
    val isRejoin: Boolean = false
)
