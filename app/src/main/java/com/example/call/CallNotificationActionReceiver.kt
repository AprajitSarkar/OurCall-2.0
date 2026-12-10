package com.example.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.MainActivity
import com.example.PulseCallApp

/**
 * Handles interactive Mute, Speaker, Accept, Decline, and Hang Up actions
 * directly from Android's CallStyle notifications.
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
        }
    }
}
