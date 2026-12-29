package com.example.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.chat.AvatarStore
import com.example.data.local.CallType
import com.example.ui.theme.PeerAvatarPalettes
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Builds Android 12–16 CallStyle, MessagingStyle & Live Update notifications that surface natively as:
 * - Heads-up top pop-up banners for incoming calls and chat messages
 * - Lock screen full-screen incoming call wakeups with instant Answer / Decline
 * - Pixel / AOSP Status Bar Call Chip & Android 16 Live Updates (Promoted Ongoing)
 * - Samsung Now Bar, OnePlus/Oppo Live Alerts, Xiaomi HyperIsland, Honor Magic Capsule
 */
object CallNotificationManager {

    private const val LEGACY_CHANNEL_INCOMING = "ourcall_incoming_channel"
    private const val LEGACY_CHANNEL_CHAT = "ourcall_chat_channel"

    // Fresh v2 IDs ensure upgraded phones get true IMPORTANCE_HIGH + sound + heads-up pop-up settings
    // because Android caches channel importance/sound permanently per channel ID.
    const val CHANNEL_INCOMING = "ourcall_incoming_heads_up_v2"
    const val CHANNEL_ONGOING = "ourcall_ongoing_live_channel"
    const val CHANNEL_CHAT = "ourcall_chat_heads_up_v2"
    const val CHANNEL_BACKGROUND_SYNC = "ourcall_background_sync_channel"

    const val NOTIFICATION_ID_INCOMING = 4101
    const val NOTIFICATION_ID_ONGOING = 4102
    const val NOTIFICATION_ID_BACKGROUND_SYNC = 4103

    const val ACTION_ACCEPT_CALL = "com.example.pulsecall.ACTION_ACCEPT_CALL"
    const val ACTION_DECLINE_CALL = "com.example.pulsecall.ACTION_DECLINE_CALL"
    const val ACTION_TOGGLE_MUTE = "com.example.pulsecall.ACTION_TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.example.pulsecall.ACTION_TOGGLE_SPEAKER"
    const val ACTION_END_CALL = "com.example.pulsecall.ACTION_END_CALL"
    const val ACTION_REPLY_CHAT = "com.example.pulsecall.ACTION_REPLY_CHAT"
    const val ACTION_MARK_READ_CHAT = "com.example.pulsecall.ACTION_MARK_READ_CHAT"
    const val EXTRA_OPEN_CALL = "extra_open_call"
    const val EXTRA_CHAT_PEER_ID = "extra_chat_peer_id"
    const val EXTRA_CHAT_PEER_USERNAME = "extra_chat_peer_username"
    const val EXTRA_REPLY_TEXT_KEY = "extra_chat_reply_text"

    private const val CALL_ACCENT_EMERALD = 0xFF00C896.toInt()
    private val CHAT_VIBRATION_PATTERN = longArrayOf(0, 180, 120, 180)
    private val CALL_VIBRATION_PATTERN = longArrayOf(0, 600, 400, 600)
    private const val MAX_NOTIFICATION_MESSAGES = 6

    private data class ChatNotifEntry(
        val text: String,
        val timestamp: Long,
        val isFromSelf: Boolean
    )

    private val chatNotifHistory = ConcurrentHashMap<String, MutableList<ChatNotifEntry>>()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Clean up legacy channels so Settings only shows the active heads-up v2 channels
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING) }
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_CHAT) }
        // Permanently delete the old background status channel and clear any lingering notification
        runCatching { manager.deleteNotificationChannel(CHANNEL_BACKGROUND_SYNC) }
        runCatching { manager.cancel(NOTIFICATION_ID_BACKGROUND_SYNC) }

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val ringtoneAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val messageSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val messageAttrs = AudioAttributes.Builder()
            .setUsage(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioAttributes.USAGE_NOTIFICATION_EVENT
                } else {
                    AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT
                }
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val incomingChannel = NotificationChannel(
            CHANNEL_INCOMING,
            context.getString(R.string.incoming_call_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen and pop-up alerts for incoming encrypted calls"
            enableVibration(true)
            vibrationPattern = CALL_VIBRATION_PATTERN
            enableLights(true)
            lightColor = CALL_ACCENT_EMERALD
            setShowBadge(true)
            setSound(ringtoneUri, ringtoneAttrs)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        // Silent IMPORTANCE_DEFAULT unlocks Android 12–16 status-bar call chips,
        // Android 16 Live Updates, and OEM Dynamic Islands without ringing or buzzing.
        val ongoingChannel = NotificationChannel(
            CHANNEL_ONGOING,
            context.getString(R.string.ongoing_call_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Active encrypted OurCall live timer and quick controls"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val chatChannel = NotificationChannel(
            CHANNEL_CHAT,
            "OurCall Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Pop-up heads-up notifications for incoming messages"
            enableVibration(true)
            vibrationPattern = CHAT_VIBRATION_PATTERN
            enableLights(true)
            lightColor = CALL_ACCENT_EMERALD
            setShowBadge(true)
            setSound(messageSoundUri, messageAttrs)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(incomingChannel)
        manager.createNotificationChannel(ongoingChannel)
        manager.createNotificationChannel(chatChannel)
    }

    fun cancelBackgroundSyncNotification(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID_BACKGROUND_SYNC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { manager.deleteNotificationChannel(CHANNEL_BACKGROUND_SYNC) }
        }
    }

    @Suppress("DEPRECATION")
    fun acquireWakeLockBriefly(context: Context, timeoutMs: Long = 10_000L, wakeScreen: Boolean = false) {
        val clamped = timeoutMs.coerceIn(1_000L, 30_000L)
        try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeScreen && !pm.isInteractive) {
                val screenWl = runCatching {
                    pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                            PowerManager.ACQUIRE_CAUSES_WAKEUP or
                            PowerManager.ON_AFTER_RELEASE,
                        "ourcall:screen_wake"
                    )
                }.getOrNull()
                if (screenWl != null) {
                    screenWl.setReferenceCounted(false)
                    screenWl.acquire(clamped.coerceAtMost(8_000L))
                    return
                }
            }
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ourcall:incoming_alert")
            wl.setReferenceCounted(false)
            wl.acquire(clamped)
        } catch (_: Exception) {
        }
    }

    fun areNotificationsEnabledCompat(context: Context): Boolean {
        return try {
            NotificationManagerCompat.from(context.applicationContext).areNotificationsEnabled()
        } catch (_: Exception) {
            true
        }
    }

    fun isIncomingCallNotificationAudible(context: Context): Boolean {
        if (!areNotificationsEnabledCompat(context)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return try {
            ensureChannels(context)
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = nm.getNotificationChannel(CHANNEL_INCOMING) ?: return false
            ch.importance >= NotificationManager.IMPORTANCE_HIGH && ch.sound != null
        } catch (_: Exception) {
            false
        }
    }

    fun isChatHeadsUpEnabled(context: Context): Boolean {
        if (!areNotificationsEnabledCompat(context)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return try {
            ensureChannels(context)
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = nm.getNotificationChannel(CHANNEL_CHAT) ?: return false
            ch.importance >= NotificationManager.IMPORTANCE_HIGH
        } catch (_: Exception) {
            false
        }
    }

    fun canUseFullScreenIntentCompat(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.canUseFullScreenIntent()
            } catch (_: Exception) {
                true
            }
        } else {
            true
        }
    }

    fun buildIncomingCallNotification(
        context: Context,
        peerUsername: String,
        callType: CallType,
        peerDeviceId: String = ""
    ): Notification {
        ensureChannels(context)
        val fullScreenIntent = openCallPendingIntent(context, 100)
        val acceptIntent = broadcastPendingIntent(context, ACTION_ACCEPT_CALL, 101)
        val declineIntent = broadcastPendingIntent(context, ACTION_DECLINE_CALL, 102)
        val avatarBitmap = loadSenderAvatarBitmap(context, peerDeviceId, peerUsername)

        val callerBuilder = Person.Builder()
            .setName(peerUsername)
            .setImportant(true)
        if (peerDeviceId.isNotBlank()) callerBuilder.setKey(peerDeviceId)
        if (avatarBitmap != null) callerBuilder.setIcon(IconCompat.createWithBitmap(avatarBitmap))
        val caller = callerBuilder.build()

        val subtitle = if (callType == CallType.VIDEO) {
            context.getString(R.string.incoming_video_call)
        } else {
            context.getString(R.string.incoming_audio_call)
        }

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_ourcall)
            .setContentTitle(peerUsername)
            .setContentText(subtitle)
            .setTicker("$peerUsername — $subtitle")
            .setColor(CALL_ACCENT_EMERALD)
            .setColorized(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
            .setSound(ringtoneUri)
            .setVibrate(CALL_VIBRATION_PATTERN)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenIntent, true)
            .setContentIntent(fullScreenIntent)
            .addPerson(caller)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(caller, declineIntent, acceptIntent)
                    .setIsVideo(callType == CallType.VIDEO)
            )
        if (avatarBitmap != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            builder.setLargeIcon(avatarBitmap)
        }
        val notification = builder.build()

        // Continuously loop ringtone & vibration until answered, declined, or cancelled (WhatsApp-style)
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        return notification
    }

    fun buildOngoingCallNotification(
        context: Context,
        peerUsername: String,
        callType: CallType,
        statusLabel: String,
        isMuted: Boolean,
        isSpeakerOn: Boolean,
        connectedAtMillis: Long?
    ): Notification {
        ensureChannels(context)
        val openIntent = openCallPendingIntent(context, 200)
        val hangUpIntent = broadcastPendingIntent(context, ACTION_END_CALL, 201)
        val muteIntent = broadcastPendingIntent(context, ACTION_TOGGLE_MUTE, 202)
        val speakerIntent = broadcastPendingIntent(context, ACTION_TOGGLE_SPEAKER, 203)

        val peer = Person.Builder()
            .setName(peerUsername)
            .setImportant(true)
            .build()

        val muteLabel = if (isMuted) "Unmute" else "Mute"
        val speakerLabel = if (isSpeakerOn) "Speaker On" else "Speaker"

        val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_ourcall)
            .setContentTitle(peerUsername)
            .setContentText(statusLabel)
            .setColor(CALL_ACCENT_EMERALD)
            .setColorized(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .addPerson(peer)
            .setRequestPromotedOngoing(true)
            .setStyle(
                NotificationCompat.CallStyle.forOngoingCall(peer, hangUpIntent)
                    .setIsVideo(callType == CallType.VIDEO)
            )
            .addAction(
                if (isMuted) android.R.drawable.ic_lock_silent_mode_off else android.R.drawable.ic_lock_silent_mode,
                muteLabel,
                muteIntent
            )
            .addAction(
                android.R.drawable.ic_lock_silent_mode_off,
                speakerLabel,
                speakerIntent
            )

        if (connectedAtMillis != null) {
            builder
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setWhen(connectedAtMillis)
        } else {
            builder
                .setShowWhen(false)
                .setShortCriticalText("Call")
        }
        return builder.build()
    }

    fun showIncomingNotification(
        context: Context,
        peerUsername: String,
        callType: CallType,
        peerDeviceId: String = ""
    ) {
        acquireWakeLockBriefly(context, timeoutMs = 15_000L, wakeScreen = true)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(
                NOTIFICATION_ID_INCOMING,
                buildIncomingCallNotification(context, peerUsername, callType, peerDeviceId)
            )
        } catch (_: SecurityException) {
        }
    }

    fun cancelIncomingNotification(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID_INCOMING)
    }

    fun updateOngoingNotification(
        context: Context,
        peerUsername: String,
        callType: CallType,
        statusLabel: String,
        isMuted: Boolean,
        isSpeakerOn: Boolean,
        connectedAtMillis: Long?
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(
                NOTIFICATION_ID_ONGOING,
                buildOngoingCallNotification(
                    context = context,
                    peerUsername = peerUsername,
                    callType = callType,
                    statusLabel = statusLabel,
                    isMuted = isMuted,
                    isSpeakerOn = isSpeakerOn,
                    connectedAtMillis = connectedAtMillis
                )
            )
        } catch (_: SecurityException) {
        }
    }

    fun cancelOngoingNotification(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID_ONGOING)
    }

    fun cancelAllCallNotifications(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID_ONGOING)
        manager.cancel(NOTIFICATION_ID_INCOMING)
    }

    fun showChatMessageNotification(
        context: Context,
        peerDeviceId: String,
        peerUsername: String,
        previewText: String,
        isSilentUpdate: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        val historyKey = peerDeviceId.ifBlank { peerUsername }
        val entries = chatNotifHistory.getOrPut(historyKey) { mutableListOf() }
        synchronized(entries) {
            entries.add(ChatNotifEntry(text = previewText, timestamp = now, isFromSelf = false))
            while (entries.size > MAX_NOTIFICATION_MESSAGES) {
                entries.removeAt(0)
            }
        }
        postChatConversationNotification(
            context = context,
            peerDeviceId = peerDeviceId,
            peerUsername = peerUsername,
            latestText = previewText,
            timestamp = now,
            silent = isSilentUpdate
        )
    }

    /**
     * Appends the user's inline notification reply silently into the existing conversation
     * notification so the sending spinner clears immediately (WhatsApp-style).
     */
    fun appendSentReplyToNotification(
        context: Context,
        peerDeviceId: String,
        peerUsername: String,
        replyText: String
    ) {
        val now = System.currentTimeMillis()
        val historyKey = peerDeviceId.ifBlank { peerUsername }
        val entries = chatNotifHistory.getOrPut(historyKey) { mutableListOf() }
        synchronized(entries) {
            entries.add(ChatNotifEntry(text = replyText, timestamp = now, isFromSelf = true))
            while (entries.size > MAX_NOTIFICATION_MESSAGES) {
                entries.removeAt(0)
            }
        }
        postChatConversationNotification(
            context = context,
            peerDeviceId = peerDeviceId,
            peerUsername = peerUsername,
            latestText = "You: $replyText",
            timestamp = now,
            silent = true
        )
    }

    private fun postChatConversationNotification(
        context: Context,
        peerDeviceId: String,
        peerUsername: String,
        latestText: String,
        timestamp: Long,
        silent: Boolean
    ) {
        ensureChannels(context)
        if (!silent) {
            acquireWakeLockBriefly(context, timeoutMs = 5_000L, wakeScreen = true)
        }
        val notifId = 5000 + (peerDeviceId.hashCode() and 0x0FFF)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CHAT_PEER_ID, peerDeviceId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val avatarBitmap = loadSenderAvatarBitmap(context, peerDeviceId, peerUsername)
        val senderIcon = avatarBitmap?.let { IconCompat.createWithBitmap(it) }
        val selfUser = Person.Builder().setName("You").build()
        val senderBuilder = Person.Builder()
            .setName(peerUsername)
            .setKey(peerDeviceId.ifBlank { peerUsername })
            .setImportant(true)
        if (senderIcon != null) {
            senderBuilder.setIcon(senderIcon)
        }
        val sender = senderBuilder.build()

        val shortcutId = "chat_${peerDeviceId.ifBlank { peerUsername }.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)}"
        val shortcutIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(EXTRA_CHAT_PEER_ID, peerDeviceId)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching {
            val shortcutBuilder = ShortcutInfoCompat.Builder(context, shortcutId)
                .setShortLabel(peerUsername.ifBlank { "Friend" })
                .setLongLived(true)
                .setPerson(sender)
                .setIntent(shortcutIntent)
            if (senderIcon != null) {
                shortcutBuilder.setIcon(senderIcon)
            }
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcutBuilder.build())
        }

        val messagingStyle = NotificationCompat.MessagingStyle(selfUser)
            .setGroupConversation(false)
        val historyKey = peerDeviceId.ifBlank { peerUsername }
        val snapshot = chatNotifHistory[historyKey]?.let { list ->
            synchronized(list) { list.toList() }
        }.orEmpty()
        if (snapshot.isEmpty()) {
            messagingStyle.addMessage(latestText, timestamp, sender)
        } else {
            snapshot.forEach { entry ->
                messagingStyle.addMessage(
                    entry.text,
                    entry.timestamp,
                    if (entry.isFromSelf) null else sender
                )
            }
        }

        val defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val builder = NotificationCompat.Builder(context, CHANNEL_CHAT)
            .setSmallIcon(R.drawable.ic_stat_ourcall)
            .setContentTitle(peerUsername)
            .setContentText(latestText)
            .setStyle(messagingStyle)
            .setShortcutId(shortcutId)
            .addPerson(sender)
            .setColor(CALL_ACCENT_EMERALD)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(timestamp)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (silent) {
            builder
                .setSilent(true)
                .setOnlyAlertOnce(true)
        } else {
            builder
                .setTicker("$peerUsername: $latestText")
                .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
                .setSound(defaultSound)
                .setVibrate(CHAT_VIBRATION_PATTERN)
                .setOnlyAlertOnce(false)
        }

        val isRealPeer = peerDeviceId.isNotBlank() &&
            peerDeviceId != "ourcall_test_popup" &&
            peerDeviceId != "fcm_system"
        if (isRealPeer) {
            val remoteInput = RemoteInput.Builder(EXTRA_REPLY_TEXT_KEY)
                .setLabel("Reply")
                .build()
            val replyIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
                action = ACTION_REPLY_CHAT
                putExtra(EXTRA_CHAT_PEER_ID, peerDeviceId)
                putExtra(EXTRA_CHAT_PEER_USERNAME, peerUsername)
            }
            val replyFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val replyPendingIntent = PendingIntent.getBroadcast(
                context,
                notifId * 10 + 1,
                replyIntent,
                replyFlags
            )
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Reply",
                replyPendingIntent
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(true)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .build()
            builder.addAction(replyAction)

            val markReadIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
                action = ACTION_MARK_READ_CHAT
                putExtra(EXTRA_CHAT_PEER_ID, peerDeviceId)
            }
            val markReadPendingIntent = PendingIntent.getBroadcast(
                context,
                notifId * 10 + 2,
                markReadIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val markReadAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_view,
                "Mark as read",
                markReadPendingIntent
            )
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build()
            builder.addAction(markReadAction)
        }

        // On Android 11+ (R+), Conversation MessagingStyle + ShortcutInfo already renders the single
        // clean circular sender avatar on the left (WhatsApp-style). Setting setLargeIcon too causes
        // duplicate or oversized images on several OEM notification shades.
        if (avatarBitmap != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            builder.setLargeIcon(avatarBitmap)
        }
        val notification = builder.build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelChatNotification(context: Context, peerDeviceId: String) {
        chatNotifHistory.remove(peerDeviceId)
        val notifId = 5000 + (peerDeviceId.hashCode() and 0x0FFF)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(notifId)
    }

    fun cancelAllChatNotifications(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        chatNotifHistory.keys.toList().forEach { peerId ->
            val notifId = 5000 + (peerId.hashCode() and 0x0FFF)
            manager.cancel(notifId)
        }
        chatNotifHistory.clear()
    }

    private fun loadSenderAvatarBitmap(
        context: Context,
        peerDeviceId: String,
        peerUsername: String,
        sizePx: Int = 192
    ): Bitmap? {
        return runCatching {
            AvatarStore.init(context)
            val resolvedId = peerDeviceId.takeIf { it.isNotBlank() && it != "ourcall_test_popup" && it != "fcm_system" }
                ?: AvatarStore.resolveDeviceIdForUsername(peerUsername)
            val peerBitmap = if (!resolvedId.isNullOrBlank()) {
                val file = AvatarStore.getPeerAvatarFile(context, resolvedId)
                AvatarStore.loadCachedBitmap(file, 0L)
            } else {
                null
            }
            if (peerBitmap != null) {
                cropToCircleBitmap(peerBitmap, sizePx)
            } else {
                buildMonogramCircleBitmap(peerUsername, sizePx)
            }
        }.getOrNull()
    }

    private fun cropToCircleBitmap(source: Bitmap, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = sizePx / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val minSide = minOf(source.width, source.height).coerceAtLeast(1)
        val left = ((source.width - minSide) / 2).coerceAtLeast(0)
        val top = ((source.height - minSide) / 2).coerceAtLeast(0)
        val srcRect = Rect(left, top, left + minSide, top + minSide)
        val dstRect = Rect(0, 0, sizePx, sizePx)
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return output
    }

    private fun buildMonogramCircleBitmap(username: String, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val palette = PeerAvatarPalettes[abs(username.lowercase().hashCode()) % PeerAvatarPalettes.size]
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                palette.first.toArgb(), palette.second.toArgb(),
                Shader.TileMode.CLAMP
            )
        }
        val radius = sizePx / 2f
        canvas.drawCircle(radius, radius, radius, bgPaint)

        val cleaned = username.trim()
        val initials = if (cleaned.isEmpty()) "O"
        else cleaned.split('_', ' ', '-').filter { it.isNotEmpty() }.let { parts ->
            if (parts.size >= 2) "${parts[0].first()}${parts[1].first()}".uppercase()
            else cleaned.take(2).uppercase()
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = sizePx * 0.40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val baseline = radius - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initials, radius, baseline, textPaint)
        return output
    }

    private fun openCallPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CALL, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, CallNotificationActionReceiver::class.java).apply {
            flags = Intent.FLAG_RECEIVER_FOREGROUND
        }
        intent.action = action
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
