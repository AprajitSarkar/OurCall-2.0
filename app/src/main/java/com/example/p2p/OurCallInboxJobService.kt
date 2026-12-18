package com.example.p2p

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.example.PulseCallApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Play-Policy-compliant persisted JobService that keeps OurCall's encrypted Firebase inbox
 * synced in the background and after device restarts without requiring the user to reopen the app.
 */
class OurCallInboxJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeWork: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = application as? PulseCallApp ?: return false
        activeWork?.cancel()
        activeWork = jobScope.launch {
            try {
                val delivered = app.localSignaling.pollBackgroundInboxOnce()
                Log.d(TAG, "Background inbox sync finished (delivered=$delivered)")
                // Allow brief window for any incoming envelope handlers & notifications to settle;
                // if an incoming call starts ringing, keep the job alive up to 40s so the OS won't
                // kill the process mid-ring before the user answers!
                var waitedMs = 0L
                val settleMs = 4_000L
                while (waitedMs < settleMs) {
                    delay(500L)
                    waitedMs += 500L
                }
                var callWaitMs = 0L
                while (app.callCoordinator.callState.value.phase == com.example.call.CallPhase.INCOMING_RINGING &&
                    callWaitMs < 40_000L
                ) {
                    delay(500L)
                    callWaitMs += 500L
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Background inbox sync warning: ${t.message}")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeWork?.cancel()
        return true
    }

    override fun onDestroy() {
        jobScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OurCallInboxJob"
        private const val PERIODIC_JOB_ID = 4101
        private const val IMMEDIATE_JOB_ID = 4102
        private const val PERIODIC_INTERVAL_MS = 15L * 60L * 1000L // Minimum Android periodic interval (15 min)

        fun schedulePeriodic(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            try {
                if (scheduler.getPendingJob(PERIODIC_JOB_ID) != null) return
                val component = ComponentName(context.applicationContext, OurCallInboxJobService::class.java)
                val info = JobInfo.Builder(PERIODIC_JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setPeriodic(PERIODIC_INTERVAL_MS)
                    .build()
                scheduler.schedule(info)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to schedule periodic inbox job: ${t.message}")
            }
        }

        fun scheduleImmediateWakeup(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            try {
                val component = ComponentName(context.applicationContext, OurCallInboxJobService::class.java)
                val info = JobInfo.Builder(IMMEDIATE_JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setOverrideDeadline(15_000L)
                    .build()
                scheduler.schedule(info)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to schedule immediate inbox wakeup: ${t.message}")
            }
        }

        fun scheduleAll(context: Context) {
            schedulePeriodic(context)
            scheduleImmediateWakeup(context)
        }
    }
}
