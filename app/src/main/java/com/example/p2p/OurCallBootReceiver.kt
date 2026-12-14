package com.example.p2p

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.PulseCallApp

/**
 * Automatically restarts OurCall's encrypted Firebase inbox listener and schedules the persisted
 * background sync job right after phone boot or app update — no manual app reopen required.
 */
class OurCallBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            OurCallInboxJobService.scheduleAll(context)
            val app = context.applicationContext as? PulseCallApp
            runCatching { app?.localSignaling?.startIfReady() }
        }
    }
}
