package com.example.p2p

import android.content.Context
import android.util.Log
import com.example.PulseCallApp
import com.example.call.CallNotificationManager
import com.example.call.CallPhase
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * Handles high-priority Firebase Cloud Messaging (FCM) wake-up pushes so incoming calls and
 * encrypted messages arrive immediately even when OurCall is swiped away, in Doze, or rebooted.
 *
 * NOTE: Manual Console campaigns display directly via FCM; automatic 1-to-1 friend calls/messages
 * require a tiny server trigger (Cloud Function or external HTTP v1 worker) that sends a
 * high-priority data push to the recipient's saved `/usernames/<username>/fcmToken`.
 */
class OurCallFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (token.isBlank()) return
        saveCachedToken(applicationContext, token)
        val app = applicationContext as? PulseCallApp ?: return
        runCatching { app.localSignaling.onFcmTokenUpdated(token) }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val app = applicationContext as? PulseCallApp ?: return
        CallNotificationManager.ensureChannels(applicationContext)
        CallNotificationManager.acquireWakeLockBriefly(applicationContext, 15_000L)

        // Schedule silent inbox catch-up without showing any persistent background notification
        OurCallSyncService.stop(applicationContext)
        OurCallInboxJobService.scheduleAll(applicationContext)

        val data = remoteMessage.data
        val isIncomingCallHint = data["type"].equals("INCOMING_CALL", ignoreCase = true)

        runBlocking {
            try {
                app.localSignaling.startIfReady()
                val delivered = app.localSignaling.pollBackgroundInboxOnce()
                Log.d(TAG, "FCM wake-up processed (type=${data["type"]}, delivered=$delivered)")

                if (delivered == 0) {
                    // Fallback if a manual Firebase Console notification/data test message arrives
                    val title = remoteMessage.notification?.title ?: data["title"].orEmpty()
                    val body = remoteMessage.notification?.body ?: data["body"].orEmpty()
                    if (title.isNotBlank() || body.isNotBlank()) {
                        CallNotificationManager.showChatMessageNotification(
                            context = applicationContext,
                            peerDeviceId = data["peerDeviceId"].orEmpty().ifBlank { "fcm_system" },
                            peerUsername = title.ifBlank { "OurCall" },
                            previewText = body.ifBlank { "New alert" }
                        )
                    }
                }

                // Keep the wake handler briefly alive if a call started ringing from this wake-up
                if (isIncomingCallHint || app.callCoordinator.callState.value.phase == CallPhase.INCOMING_RINGING) {
                    var waitedMs = 0L
                    while (app.callCoordinator.callState.value.phase == CallPhase.INCOMING_RINGING && waitedMs < 15_000L) {
                        delay(500L)
                        waitedMs += 500L
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Error handling FCM message: ${t.message}")
            }
        }
    }

    companion object {
        private const val TAG = "OurCallFCM"
        private const val PREFS_NAME = "ourcall_fcm_prefs"
        private const val KEY_FCM_TOKEN = "fcm_token"

        fun getCachedToken(context: Context): String {
            return runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_FCM_TOKEN, "")
                    .orEmpty()
            }.getOrDefault("")
        }

        private fun saveCachedToken(context: Context, token: String) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_FCM_TOKEN, token)
                    .apply()
            }
        }

        fun refreshTokenAsync(context: Context) {
            val appCtx = context.applicationContext
            val cached = getCachedToken(appCtx)
            if (cached.isNotBlank()) {
                (appCtx as? PulseCallApp)?.localSignaling?.onFcmTokenUpdated(cached)
            }
            runCatching {
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    if (!task.isSuccessful) {
                        Log.w(TAG, "Failed fetching FCM registration token: ${task.exception?.message}")
                        return@addOnCompleteListener
                    }
                    val token = task.result?.trim().orEmpty()
                    if (token.isNotBlank()) {
                        saveCachedToken(appCtx, token)
                        (appCtx as? PulseCallApp)?.localSignaling?.onFcmTokenUpdated(token)
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "FirebaseMessaging token fetch skipped: ${err.message}")
            }
        }
    }
}
