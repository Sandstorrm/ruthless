package me.sandstorm.ruthless.guard

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log

private const val TAG = "GuardWatchdog"
private const val JOB_ID = 1

/**
 * Skeleton watchdog: a persisted periodic job that restarts [GuardService] if it has died.
 * The later modules (logger, rule engine) will be checked here too.
 */
class WatchdogJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (DeviceOwner(this).isOwner && !isServiceRunning(this)) {
            Log.w(TAG, "GuardService was not running, restarting")
            GuardService.start(this, "watchdog")
        }
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, WatchdogJobService::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        }

        @Suppress("DEPRECATION")
        private fun isServiceRunning(context: Context): Boolean =
            context.getSystemService(ActivityManager::class.java)
                .getRunningServices(Int.MAX_VALUE)
                .any { it.service.className == GuardService::class.java.name }
    }
}
