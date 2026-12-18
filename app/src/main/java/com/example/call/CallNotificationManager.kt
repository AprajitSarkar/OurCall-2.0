package com.example.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import com.example.MainActivity
import com.example.R
import com.example.data.local.CallType

/**
 * Builds Android 12–16 CallStyle & Live Update call notifications that surface natively in:
 * - Pixel / AOSP Status Bar Call Chip & Android 16 Live Updates (Promoted Ongoing)
 * - Samsung Now Bar, OnePlus/Oppo Live Alerts, Xiaomi HyperIsland, Honor Magic Capsule
 * - Lock screen full-screen incoming call wakeups with instant Answer / Decline
 * - Ongoing Mute, Speaker, and Hang Up actions directly from the shade or system island
 */
object CallNotificationManager {

    const val CHANNEL_INCOMING = "ourcall_incoming_channel"
    const val CHANNEL_ONGOING = "ourcall_ongoing_live_channel"
    const val CHANNEL_CHAT = "ourcall_chat_channel"
    const val CHANNEL_BACKGROUND_SYNC = "ourcall_background_sync_channel"

    const val NOTIFICATION_ID_INCOMING = 4101
    const val NOTIFICATION_ID_ONGOING = 4102
    const val NOTIFICATION_ID_BACKGROUND_SYNC = 4103

    const val ACTION_ACCEPT_CALL = "com.example.pulsecall.ACTION_ACCEPT_CALL"
    const val ACTION_DECLINE_CALL = "com.example.pulsecall.ACTION_DECLINE_CALL"
    const val ACTION_TOGGLE_MUTE = "com.example.pulsecall.ACTION_TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.example.pulsecall.ACTION_TOGGLE_SPEAKER"
    const val ACTION_END_CALL = "com.example.pulsecall.ACTION_END_CALL"
    const val EXTRA_OPEN_CALL = "extra_open_call"
    const val EXTRA_CHAT_PEER_ID = "extra_chat_peer_id"

    private const val CALL_ACCENT_EMERALD = 0xFF00C896.toInt()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val incomingChannel = NotificationChannel(
            CHANNEL_INCOMING,
            context.getString(R.string.incoming_call_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Incoming encrypted peer-to-peer calls"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 400, 600)
            setSound(ringtoneUri, audioAttrs)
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
            description = "Encrypted peer-to-peer chat messages"
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val syncChannel = NotificationChannel(
            CHANNEL_BACKGROUND_SYNC,
            "OurCall Background Connection",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Keeps OurCall ready to receive incoming calls and messages while closed"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }

        manager.createNotificationChannel(incomingChannel)
        manager.createNotificationChannel(ongoingChannel)
        manager.createNotificationChannel(chatChannel)
        manager.createNotificationChannel(syncChannel)
    }

    fun buildBackgroundSyncNotification(context: Context): Notification {
        ensureChannels(context)
        val openIntent = openCallPendingIntent(context, 300).let {
            val appIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            PendingIntent.getActivity(
                context,
                300,
                appIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        return NotificationCompat.Builder(context, CHANNEL_BACKGROUND_SYNC)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("OurCall")
            .setContentText("Ready for incoming calls & messages")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(openIntent)
            .build()
    }

    fun cancelBackgroundSyncNotification(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID_BACKGROUND_SYNC)
    }

    fun acquireWakeLockBriefly(context: Context, timeoutMs: Long = 10_000L) {
        try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ourcall:incoming_alert")
            wl.setReferenceCounted(false)
            wl.acquire(timeoutMs.coerceIn(1_000L, 30_000L))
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
        callType: CallType
    ): Notification {
        ensureChannels(context)
        val fullScreenIntent = openCallPendingIntent(context, 100)
        val acceptIntent = broadcastPendingIntent(context, ACTION_ACCEPT_CALL, 101)
        val declineIntent = broadcastPendingIntent(context, ACTION_DECLINE_CALL, 102)

        val caller = Person.Builder()
            .setName(peerUsername)
            .setImportant(true)
            .build()

        val subtitle = if (callType == CallType.VIDEO) {
            context.getString(R.string.incoming_video_call)
        } else {
            context.getString(R.string.incoming_audio_call)
        }

        return NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(peerUsername)
            .setContentText(subtitle)
            .setColor(CALL_ACCENT_EMERALD)
            .setColorized(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenIntent, true)
            .setContentIntent(fullScreenIntent)
            .addPerson(caller)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(caller, declineIntent, acceptIntent)
                    .setIsVideo(callType == CallType.VIDEO)
            )
            .build()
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
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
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

    fun showIncomingNotification(context: Context, peerUsername: String, callType: CallType) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(NOTIFICATION_ID_INCOMING, buildIncomingCallNotification(context, peerUsername, callType))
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
        previewText: String
    ) {
        ensureChannels(context)
        acquireWakeLockBriefly(context, 4_000L)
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
        val notification = NotificationCompat.Builder(context, CHANNEL_CHAT)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(peerUsername)
            .setContentText(previewText)
            .setColor(CALL_ACCENT_EMERALD)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelChatNotification(context: Context, peerDeviceId: String) {
        val notifId = 5000 + (peerDeviceId.hashCode() and 0x0FFF)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(notifId)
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
