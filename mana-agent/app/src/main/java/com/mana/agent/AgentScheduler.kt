package com.mana.agent

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock

object AgentScheduler {
    private const val PERIODIC_JOB_ID = 4106
    private const val ON_INTERACTION_JOB_ID = 4108
    private const val MIN_PERIODIC_MS = 15 * 60 * 1000L
    @Volatile private var lastImmediateScheduleAt = 0L

    fun enable(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        val component = ComponentName(context, AgentJobService::class.java)
        val job = JobInfo.Builder(PERIODIC_JOB_ID, component)
            .setPersisted(true)
            .setPeriodic(MIN_PERIODIC_MS)
            .setRequiresBatteryNotLow(true)
            .build()
        return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
    }

    /**
     * Ask Android for a one-off run after a meaningful UI interaction.
     * The OS still decides when the job actually runs; this is not a real-time guarantee.
     */
    fun requestSoon(context: Context) {
        if (!AgentPrefs.autonomous(context) || !AgentPrefs.shareObservations(context)) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastImmediateScheduleAt < 20_000L) return
        lastImmediateScheduleAt = now
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val component = ComponentName(context, AgentJobService::class.java)
        val job = JobInfo.Builder(ON_INTERACTION_JOB_ID, component)
            .setMinimumLatency(5_000L)
            .setOverrideDeadline(30_000L)
            .build()
        scheduler.schedule(job)
    }

    fun disable(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        scheduler.cancel(PERIODIC_JOB_ID)
        scheduler.cancel(ON_INTERACTION_JOB_ID)
    }
}
