package com.example.p2p

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager

/**
 * Automatically restarts OurCall's remoteMessaging background listener service and schedules the
 * persisted inbox job right after phone boot (once credential-encrypted storage is unlocked)
 * or after an app update — no manual app reopen required.
 */
class OurCallBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val isSupported = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == ACTION_QUICKBOOT_POWERON
        if (!isSupported) return

        // Avoid touching Room/DataStore/Firebase before the user unlocks after reboot.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val um = context.getSystemService(Context.USER_SERVICE) as? UserManager
            if (um != null && !um.isUserUnlocked) return
        }

        val appCtx = context.applicationContext
        OurCallInboxJobService.scheduleAll(appCtx)
        OurCallSyncService.startIfPossible(appCtx)
    }

    companion object {
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}
