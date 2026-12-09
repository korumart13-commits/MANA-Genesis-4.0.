package com.mana.launcher

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Durable, bounded recovery for failures while creating the MANA foreground service.
 *
 * WorkManager persists the retry request across process death and reboot. Android remains
 * authoritative: background-start restrictions and force-stop can defer or block a restart.
 */
internal object ManaEngineRecoveryScheduler {
    private const val PREFS = "mana.engine.recovery"
    private const val WORK = "mana.engine.recovery.restart"
    private const val ATTEMPTS = "attempts"
    private const val LAST_FAILURE = "last_failure_ms"
    private const val STABLE_WINDOW_MS = 60_000L

    fun scheduleRetry(context: Context, cause: Throwable) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val policy = ManaServiceResiliencePolicy()
        val savedAttempts = prefs.getInt(ATTEMPTS, 0).coerceIn(0, 5)
        val savedFailureAt = prefs.getLong(LAST_FAILURE, -1L).takeIf { it >= 0L }
        policy.restore(savedAttempts, savedFailureAt)
        val decision = policy.recordFailure(System.currentTimeMillis())
        prefs.edit()
            .putInt(ATTEMPTS, decision.attempt)
            .putLong(LAST_FAILURE, System.currentTimeMillis())
            .apply()

        if (decision.exhausted) {
            WorkManager.getInstance(app).cancelUniqueWork(WORK)
            Log.e("MANA-Recovery", "Engine retry budget exhausted; staying in safe degraded mode.", cause)
            return
        }

        val request = OneTimeWorkRequestBuilder<ManaEngineRecoveryWorker>()
            .setInitialDelay(decision.delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
        Log.w(
            "MANA-Recovery",
            "Scheduled bounded Engine recovery attempt ${decision.attempt} after ${decision.delayMs}ms.",
            cause
        )
    }

    fun resetAfterStableHealth(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(ATTEMPTS, 0)
            .remove(LAST_FAILURE)
            .apply()
    }

    fun savedAttempts(context: Context): Int =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(ATTEMPTS, 0)
}

/** Starts the same app-owned foreground service; it never creates a parallel Engine instance. */
internal class ManaEngineRecoveryWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        if (ManaEngineRecoveryScheduler.savedAttempts(applicationContext) > 5) {
            return Result.failure()
        }
        return try {
            val intent = Intent(applicationContext, ManaEngineService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                applicationContext.startForegroundService(intent)
            } else {
                applicationContext.startService(intent)
            }
            Result.success()
        } catch (error: Exception) {
            Log.e("MANA-Recovery", "Android refused the scheduled Engine restart.", error)
            // Do not spin indefinitely if Android's foreground-service policy blocks the start.
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}
