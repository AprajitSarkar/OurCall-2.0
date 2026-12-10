package com.example.call

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.data.local.CallType

/**
 * Play-policy compliant Foreground Service keeping active WebRTC audio/video
 * calls and notification controls alive while the user switches apps or locks the phone.
 */
class CallForegroundService : Service() {

    companion object {
        private const val EXTRA_PEER_NAME = "extra_peer_name"
        private const val EXTRA_CALL_TYPE = "extra_call_type"
        private const val EXTRA_STATUS = "extra_status"
        private const val EXTRA_MUTED = "extra_muted"
        private const val EXTRA_SPEAKER = "extra_speaker"
        private const val EXTRA_CONNECTED_AT = "extra_connected_at"
        private const val EXTRA_MEDIA_PROJECTION = "extra_media_projection"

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
            } catch (_: Exception) {
                // Fallback to regular ongoing notification if FGS start restricted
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

        fun stop(context: Context) {
            context.stopService(Intent(context, CallForegroundService::class.java))
            CallNotificationManager.cancelOngoingNotification(context)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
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

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                var serviceTypes = 0
                val hasMic = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val hasCam = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                if (hasCam && callType == CallType.VIDEO) {
                    serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                }
                if (includeProjection) {
                    serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                }
                if (serviceTypes != 0) {
                    startForeground(CallNotificationManager.NOTIFICATION_ID_ONGOING, notification, serviceTypes)
                } else {
                    CallNotificationManager.updateOngoingNotification(
                        context = this,
                        peerUsername = peerName,
                        callType = callType,
                        statusLabel = statusLabel,
                        isMuted = isMuted,
                        isSpeakerOn = isSpeakerOn,
                        connectedAtMillis = connectedAt
                    )
                    stopSelf()
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && includeProjection) {
                startForeground(
                    CallNotificationManager.NOTIFICATION_ID_ONGOING,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(CallNotificationManager.NOTIFICATION_ID_ONGOING, notification)
            }
        } catch (_: Exception) {
            stopSelf()
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
