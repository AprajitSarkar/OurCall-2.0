package com.example.p2p

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.PulseCallApp
import com.example.call.CallNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lightweight background foreground service (`remoteMessaging` on Android 14+) that keeps
 * OurCall's encrypted Firebase Realtime Database inbox listener active even when the app is
 * closed, swiped away, or after the phone restarts — without requiring a push server.
 */
class OurCallSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startupJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CallNotificationManager.ensureChannels(this)
        val notification = CallNotificationManager.buildBackgroundSyncNotification(this)

        val promoted = startForegroundResilient(notification)
        if (!promoted) {
            isServiceRunning = false
            OurCallInboxJobService.scheduleAll(applicationContext)
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as? PulseCallApp
        if (app == null) {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        startupJob?.cancel()
        startupJob = serviceScope.launch {
            try {
                val profile = app.repository.getProfileOnce()
                if (profile == null) {
                    Log.d(TAG, "No local profile yet; stopping background sync service.")
                    stopSelfSafely()
                    return@launch
                }
                OurCallInboxJobService.schedulePeriodic(applicationContext)
                app.localSignaling.startIfReady()
                app.localSignaling.pollBackgroundInboxOnce()
            } catch (t: Throwable) {
                Log.w(TAG, "Background sync startup warning: ${t.message}")
            }
        }

        return START_STICKY
    }

    private fun startForegroundResilient(notification: android.app.Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    CallNotificationManager.NOTIFICATION_ID_BACKGROUND_SYNC,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                )
            } else {
                startForeground(
                    CallNotificationManager.NOTIFICATION_ID_BACKGROUND_SYNC,
                    notification
                )
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed for OurCallSyncService: ${e.message}")
            false
        }
    }

    private fun stopSelfSafely() {
        isServiceRunning = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // When user swipes OurCall away from Recents, ensure background listener stays scheduled/alive.
        OurCallInboxJobService.scheduleAll(applicationContext)
        startIfPossible(applicationContext)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isServiceRunning = false
        startupJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OurCallSyncService"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        fun startIfPossible(context: Context): Boolean {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, OurCallSyncService::class.java)
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(appCtx, intent)
                } else {
                    appCtx.startService(intent)
                }
                true
            } catch (e: Exception) {
                val isFgsBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                if (isFgsBlocked) {
                    Log.w(TAG, "Background FGS start blocked by Android OS; scheduling JobService fallback.")
                } else {
                    Log.w(TAG, "Unable to start OurCallSyncService: ${e.message}")
                }
                OurCallInboxJobService.scheduleAll(appCtx)
                false
            }
        }

        fun stop(context: Context) {
            isServiceRunning = false
            val appCtx = context.applicationContext
            try {
                appCtx.stopService(Intent(appCtx, OurCallSyncService::class.java))
            } catch (_: Exception) {
            }
            CallNotificationManager.cancelBackgroundSyncNotification(appCtx)
        }
    }
}
