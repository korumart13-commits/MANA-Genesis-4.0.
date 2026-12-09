package com.mana.launcher

import android.content.Context
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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

    fun scheduleRetry(context: Context, cause: Throwable) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val policy = ManaServiceResiliencePolicy()
        val savedAttempts = prefs.getInt(ATTEMPTS, 0).coerceIn(0, 5)
        val savedFailureAt = prefs.getLong(LAST_FAILURE, -1L).takeIf { it >= 0L }
        policy.restore(savedAttempts, savedFailureAt)
        val now = System.currentTimeMillis()
        val decision = policy.recordFailure(now)
        val persisted = prefs.edit()
            .putInt(ATTEMPTS, decision.attempt)
            .putLong(LAST_FAILURE, now)
            .commit()
        if (!persisted) {
            Log.e("MANA-Recovery", "Retry state could not be persisted; refusing to schedule an untracked retry.", cause)
            return
        }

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

/**
 * Android 12+ restricts starting a foreground service from arbitrary background workers.
 * Recovery therefore raises a user-actionable notification; tapping it opens the app, whose
 * visible Activity starts/binds the Engine through the normal foreground-service entry point.
 */
internal class ManaEngineRecoveryWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        if (ManaEngineRecoveryScheduler.savedAttempts(applicationContext) > 5) {
            return Result.failure()
        }
        return try {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!manager.areNotificationsEnabled()) {
                Log.e("MANA-Recovery", "Notifications are disabled; unattended recovery cannot request the owner to reopen MANA.")
                return Result.failure()
            }
            val channelId = "mana_engine_recovery"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        channelId,
                        "Восстановление MANA",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Уведомление о необходимости открыть MANA для восстановления ядра"
                    }
                )
            }
            val openApp = Intent(applicationContext, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra("com.mana.launcher.EXTRA_ENGINE_RECOVERY", true)
            }
            val pending = PendingIntent.getActivity(
                applicationContext,
                4121,
                openApp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(applicationContext, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(applicationContext)
            })
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("MANA Engine требует восстановления")
                .setContentText("Нажми, чтобы открыть MANA и повторно запустить локальное ядро.")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_DEFAULT)
                .build()
            manager.notify(4121, notification)
            Result.success()
        } catch (error: Exception) {
            Log.e("MANA-Recovery", "Unable to post the Engine recovery notification.", error)
            Result.failure()
        }
    }
}
