package com.example.call

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.CallType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Play-policy compliant Foreground Service keeping active WebRTC audio/video
 * calls, Android 14+ MediaProjection screen sharing, and live call timer notifications alive
 * while guaranteeing zero lingering notifications once a call ends.
 */
class CallForegroundService : Service() {

    companion object {
        private const val TAG = "CallForegroundService"
        private const val EXTRA_PEER_NAME = "extra_peer_name"
        private const val EXTRA_CALL_TYPE = "extra_call_type"
        private const val EXTRA_STATUS = "extra_status"
        private const val EXTRA_MUTED = "extra_muted"
        private const val EXTRA_SPEAKER = "extra_speaker"
        private const val EXTRA_CONNECTED_AT = "extra_connected_at"
        private const val EXTRA_MEDIA_PROJECTION = "extra_media_projection"

        private val isCallServiceActive = AtomicBoolean(false)
        private val mainHandler = Handler(Looper.getMainLooper())

        private val _isMediaProjectionReady = MutableStateFlow(false)
        val isMediaProjectionReady: StateFlow<Boolean> = _isMediaProjectionReady.asStateFlow()

        fun resetMediaProjectionReady() {
            _isMediaProjectionReady.value = false
        }

        suspend fun awaitMediaProjectionReady(timeoutMs: Long = 2_500L): Boolean {
            if (_isMediaProjectionReady.value) return true
            return withTimeoutOrNull(timeoutMs) {
                _isMediaProjectionReady.first { it }
            } ?: false
        }

        fun startOrUpdate(
            context: Context,
            peerUsername: String,
            callType: CallType,
            statusLabel: String,
            isMuted: Boolean,
            isSpeakerOn: Boolean,
            connectedAtMillis: Long?,
            includeMediaProjection: Boolean = false
        ) {
            isCallServiceActive.set(true)
            if (!includeMediaProjection) {
                _isMediaProjectionReady.value = false
            }
            val intent = Intent(context, CallForegroundService::class.java).apply {
                putExtra(EXTRA_PEER_NAME, peerUsername)
                putExtra(EXTRA_CALL_TYPE, callType.name)
                putExtra(EXTRA_STATUS, statusLabel)
                putExtra(EXTRA_MUTED, isMuted)
                putExtra(EXTRA_SPEAKER, isSpeakerOn)
                putExtra(EXTRA_CONNECTED_AT, connectedAtMillis ?: -1L)
                putExtra(EXTRA_MEDIA_PROJECTION, includeMediaProjection)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "startForegroundService failed: ${e.message}")
                if (isCallServiceActive.get()) {
                    CallNotificationManager.updateOngoingNotification(
                        context = context,
                        peerUsername = peerUsername,
                        callType = callType,
                        statusLabel = statusLabel,
                        isMuted = isMuted,
                        isSpeakerOn = isSpeakerOn,
                        connectedAtMillis = connectedAtMillis
                    )
                }
            }
        }

        fun stop(context: Context) {
            isCallServiceActive.set(false)
            _isMediaProjectionReady.value = false
            val appCtx = context.applicationContext
            try {
                appCtx.stopService(Intent(appCtx, CallForegroundService::class.java))
            } catch (_: Exception) {}
            CallNotificationManager.cancelAllCallNotifications(appCtx)
            // Safety delayed sweep in case an in-flight startForegroundService intent arrived mid-teardown
            mainHandler.postDelayed({
                if (!isCallServiceActive.get()) {
                    try {
                        appCtx.stopService(Intent(appCtx, CallForegroundService::class.java))
                    } catch (_: Exception) {}
                    CallNotificationManager.cancelAllCallNotifications(appCtx)
                }
            }, 350L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Guard against any late-delivered startForegroundService intent after the call already ended!
        if (!isCallServiceActive.get()) {
            _isMediaProjectionReady.value = false
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {}
            CallNotificationManager.cancelAllCallNotifications(this)
            stopSelf()
            return START_NOT_STICKY
        }

        val peerName = intent?.getStringExtra(EXTRA_PEER_NAME) ?: "OurCall"
        val callType = CallType.entries.firstOrNull {
            it.name == intent?.getStringExtra(EXTRA_CALL_TYPE)
        } ?: CallType.AUDIO
        val statusLabel = intent?.getStringExtra(EXTRA_STATUS) ?: "Ongoing encrypted call"
        val isMuted = intent?.getBooleanExtra(EXTRA_MUTED, false) ?: false
        val isSpeakerOn = intent?.getBooleanExtra(EXTRA_SPEAKER, false) ?: false
        val connectedAt = intent?.getLongExtra(EXTRA_CONNECTED_AT, -1L)?.takeIf { it > 0L }
        val includeProjection = intent?.getBooleanExtra(EXTRA_MEDIA_PROJECTION, false) ?: false

        val notification = CallNotificationManager.buildOngoingCallNotification(
            context = this,
            peerUsername = peerName,
            callType = callType,
            statusLabel = statusLabel,
            isMuted = isMuted,
            isSpeakerOn = isSpeakerOn,
            connectedAtMillis = connectedAt
        )

        val promoted = startForegroundResilient(notification, callType, includeProjection)
        if (!promoted) {
            if (isCallServiceActive.get()) {
                CallNotificationManager.updateOngoingNotification(
                    context = this,
                    peerUsername = peerName,
                    callType = callType,
                    statusLabel = statusLabel,
                    isMuted = isMuted,
                    isSpeakerOn = isSpeakerOn,
                    connectedAtMillis = connectedAt
                )
            }
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun startForegroundResilient(
        notification: android.app.Notification,
        callType: CallType,
        includeProjection: Boolean
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val hasCam = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED

            val candidates = mutableListOf<Int>()
            var fullTypes = 0
            if (hasMic) fullTypes = fullTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (hasCam && callType == CallType.VIDEO) {
                fullTypes = fullTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (includeProjection) {
                fullTypes = fullTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            if (includeProjection) {
                // Prioritize MEDIA_PROJECTION-inclusive masks; try full combination first,
                // then MICROPHONE+MEDIA_PROJECTION, then pure MEDIA_PROJECTION in case CAMERA/MIC
                // is transiently blocked while returning from the system consent dialog.
                if (fullTypes != 0) candidates.add(fullTypes)
                if (hasMic) {
                    candidates.add(
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                }
                candidates.add(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                if (fullTypes != 0) candidates.add(fullTypes)
                if (hasMic) candidates.add(ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            }

            for (typeMask in candidates.distinct()) {
                try {
                    startForeground(CallNotificationManager.NOTIFICATION_ID_ONGOING, notification, typeMask)
                    val hasProj = (typeMask and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) != 0
                    _isMediaProjectionReady.value = includeProjection && hasProj
                    return true
                } catch (e: Exception) {
                    Log.w(TAG, "startForeground(typeMask=$typeMask) failed: ${e.message}")
                }
            }
            _isMediaProjectionReady.value = false
            return false
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                if (includeProjection) {
                    startForeground(
                        CallNotificationManager.NOTIFICATION_ID_ONGOING,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                    _isMediaProjectionReady.value = true
                } else {
                    startForeground(CallNotificationManager.NOTIFICATION_ID_ONGOING, notification)
                    _isMediaProjectionReady.value = false
                }
                true
            } catch (e: Exception) {
                Log.w(TAG, "startForeground(API 29-33) failed: ${e.message}")
                _isMediaProjectionReady.value = false
                false
            }
        } else {
            return try {
                startForeground(CallNotificationManager.NOTIFICATION_ID_ONGOING, notification)
                _isMediaProjectionReady.value = includeProjection
                true
            } catch (e: Exception) {
                Log.w(TAG, "startForeground(pre-Q) failed: ${e.message}")
                _isMediaProjectionReady.value = false
                false
            }
        }
    }

    override fun onDestroy() {
        _isMediaProjectionReady.value = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {}
        if (!isCallServiceActive.get()) {
            CallNotificationManager.cancelAllCallNotifications(this)
        }
        super.onDestroy()
    }
}
