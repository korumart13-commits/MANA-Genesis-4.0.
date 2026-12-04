package com.mana.agent

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.Build

object AgentScheduler {
    private const val JOB_ID = 0x4D414E41

    fun enable(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        val builder = JobInfo.Builder(JOB_ID, ComponentName(context, AgentJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) builder.setRequiresBatteryNotLow(true)
        val result = scheduler.schedule(builder.setPeriodic(15 * 60 * 1000L).build())
        return result == JobScheduler.RESULT_SUCCESS
    }

    fun disable(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }
}
