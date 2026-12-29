package com.example.p2p

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.example.call.CallNotificationManager

/**
 * Legacy background service stub retained solely so older OS alarms or pending intents
 * gracefully clear any lingering background status notification and defer to the silent
 * JobService + Firebase Messaging wake-up pipeline (never posts a persistent notification).
 */
class OurCallSyncService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CallNotificationManager.cancelBackgroundSyncNotification(applicationContext)
        OurCallInboxJobService.scheduleAll(applicationContext)
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        OurCallInboxJobService.scheduleAll(applicationContext)
        super.onTaskRemoved(rootIntent)
    }

    companion object {
        @Volatile
        var isServiceRunning: Boolean = false
            private set

        @Suppress("UNUSED_PARAMETER")
        fun startIfPossible(context: Context): Boolean {
            val appCtx = context.applicationContext
            stop(appCtx)
            OurCallInboxJobService.scheduleAll(appCtx)
            return false
        }

        fun stop(context: Context) {
            isServiceRunning = false
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, OurCallSyncService::class.java))
            }
            CallNotificationManager.cancelBackgroundSyncNotification(appCtx)
        }
    }
}
