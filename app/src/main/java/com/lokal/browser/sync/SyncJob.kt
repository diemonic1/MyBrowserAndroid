package com.lokal.browser.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.lokal.browser.BrowserApp

/**
 * The last pass when the app is closed: a job of the system, because it needs no notification, unlike a foreground service. While it runs,
 * the app swiped away from the list of recent apps isn't killed; and if it is, or there is no network, the system starts the job again later,
 * in a new process without any screen. [SyncHub] starts and stops it. Main thread only.
 */
class SyncJob : JobService() {
    private var params: JobParameters? = null

    override fun onStartJob(params: JobParameters): Boolean {
        this.params = params
        running = this
        // Asked for by this very process: it has a pass of its own and tells when that ends.
        if (wanted || SyncHub.sendLeft()) return true
        running = null
        return false
    }

    /** Out of time, or the network is gone. True — once more, later. */
    override fun onStopJob(params: JobParameters): Boolean {
        if (running === this) running = null
        wanted = false
        return true
    }

    companion object {
        private const val ID = 1
        private const val RETRY_MS = 30_000L
        private var running: SyncJob? = null
        private var wanted = false

        private val scheduler get() = BrowserApp.instance.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler

        fun start() {
            if (wanted) return
            val job = JobInfo.Builder(ID, ComponentName(BrowserApp.instance, SyncJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(RETRY_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            // At once; the system gives only some minutes of such a day, after that — an ordinary one.
            val urgent = Build.VERSION.SDK_INT >= 31 && scheduler.schedule(job.setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS
            if (!urgent) {
                if (Build.VERSION.SDK_INT >= 31) job.setExpedited(false)
                scheduler.schedule(job.build())
            }
            wanted = true
        }

        /** Nothing is left to send, or the app is on the screen again. */
        fun stop() {
            wanted = false
            running?.run { jobFinished(params, false) }
            running = null
            scheduler.cancel(ID)
        }

        /** It didn't work out: once more when the system finds it right. */
        fun later() {
            wanted = false
            // Not begun yet (no network) — it just stays in line.
            running?.run { jobFinished(params, true) }
            running = null
        }
    }
}
