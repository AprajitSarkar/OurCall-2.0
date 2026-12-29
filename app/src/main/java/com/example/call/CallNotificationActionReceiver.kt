package com.example.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.example.MainActivity
import com.example.PulseCallApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles interactive Mute, Speaker, Accept, Decline, Hang Up, inline chat Reply,
 * and Mark as Read actions directly from Android notifications.
 */
class CallNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? PulseCallApp ?: return
        val coordinator = app.callCoordinator

        when (intent.action) {
            CallNotificationManager.ACTION_TOGGLE_MUTE -> {
                coordinator.toggleMute()
            }
            CallNotificationManager.ACTION_TOGGLE_SPEAKER -> {
                coordinator.toggleSpeaker()
            }
            CallNotificationManager.ACTION_END_CALL -> {
                coordinator.endActiveCall()
            }
            CallNotificationManager.ACTION_DECLINE_CALL -> {
                coordinator.declineIncomingCall()
            }
            CallNotificationManager.ACTION_ACCEPT_CALL -> {
                coordinator.acceptIncomingLanCall()
                val launch = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(CallNotificationManager.EXTRA_OPEN_CALL, true)
                }
                context.startActivity(launch)
            }
            CallNotificationManager.ACTION_REPLY_CHAT -> {
                val peerDeviceId = intent.getStringExtra(CallNotificationManager.EXTRA_CHAT_PEER_ID).orEmpty()
                val peerUsername = intent.getStringExtra(CallNotificationManager.EXTRA_CHAT_PEER_USERNAME).orEmpty()
                val replyText = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(CallNotificationManager.EXTRA_REPLY_TEXT_KEY)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (peerDeviceId.isBlank() || replyText.isEmpty()) return

                // Immediately show the sent reply inside the notification thread so the spinner clears
                val resolvedName = peerUsername.ifBlank { "Friend" }
                CallNotificationManager.appendSentReplyToNotification(
                    context = app,
                    peerDeviceId = peerDeviceId,
                    peerUsername = resolvedName,
                    replyText = replyText
                )

                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val cleared = app.repository.markPeerMessagesRead(peerDeviceId)
                        if (cleared > 0) {
                            app.localSignaling.sendChatReadReceiptNow(peerDeviceId)
                        }
                        app.localSignaling.sendChatTextNow(peerDeviceId, replyText)
                    } catch (_: Exception) {
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            CallNotificationManager.ACTION_MARK_READ_CHAT -> {
                val peerDeviceId = intent.getStringExtra(CallNotificationManager.EXTRA_CHAT_PEER_ID).orEmpty()
                if (peerDeviceId.isBlank()) return
                CallNotificationManager.cancelChatNotification(app, peerDeviceId)

                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val cleared = app.repository.markPeerMessagesRead(peerDeviceId)
                        if (cleared > 0) {
                            app.localSignaling.sendChatReadReceiptNow(peerDeviceId)
                        }
                    } catch (_: Exception) {
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
