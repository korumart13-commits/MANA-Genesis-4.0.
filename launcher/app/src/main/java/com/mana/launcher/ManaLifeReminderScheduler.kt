package com.mana.launcher

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mana.os.core.ManaLifeTask
import com.mana.os.core.EncryptedFileManaDiaryStore
import com.mana.os.core.EncryptedFileManaLifeTaskStore
import com.mana.os.core.ManaLifeManagerService
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Schedules local, best-effort deadline notifications. WorkManager persists work across process
 * death and reboot. A pending task repeats using the owner's selected 1, 6 or 24-hour interval
 * after its deadline until completed, rescheduled or cleared. One-hour snooze changes only the
 * next reminder delay and never changes the task's real dueAt value.
 */
internal class ManaLifeReminderScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)

    init {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "MANA — напоминания о задачах", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Локальные уведомления о сроках и повторные напоминания по незавершённым задачам"
                }
            )
        }
    }

    fun snoozeOneHour(taskId: String): Boolean {
        if (taskId.isBlank() || taskId.length > 128) return false
        val task = runCatching {
            val file = File(appContext.filesDir, "mana/life-tasks.bin")
            val store = EncryptedFileManaLifeTaskStore(
                EncryptedFileManaDiaryStore(file, ManaAndroidKeyProvider(), "mana.life.v1")
            )
            ManaLifeManagerService(store).list(includeCompleted = true).firstOrNull { it.id == taskId }
        }.getOrNull() ?: return false
        val dueAt = task.dueAt ?: return false
        if (task.completed) return false
        val dueAtMillis = runCatching { dueAt.toEpochMilli() }.getOrNull() ?: return false
        val repeatHours = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getLong(PREFERENCE_REPEAT_HOURS, DEFAULT_REPEAT_HOURS)
            .coerceIn(MIN_REPEAT_HOURS, MAX_REPEAT_HOURS)
        val request = PeriodicWorkRequestBuilder<ManaLifeReminderWorker>(repeatHours, TimeUnit.HOURS)
            .setInitialDelay(TimeUnit.HOURS.toMillis(1), TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    ManaLifeReminderWorker.KEY_TASK_ID to task.id,
                    ManaLifeReminderWorker.KEY_DUE_AT to dueAtMillis
                )
            )
            .build()
        return runCatching {
            workManager.enqueueUniquePeriodicWork(
                uniqueWorkName(task.id),
                ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                request
            )
            true
        }.getOrDefault(false)
    }

    fun sync(tasks: List<ManaLifeTask>) {
        tasks.forEach { task ->
            val uniqueName = uniqueWorkName(task.id)
            if (task.completed || task.dueAt == null) {
                workManager.cancelUniqueWork(uniqueName)
            } else {
                val dueAt = task.dueAt
                val dueAtMillis = runCatching { dueAt.toEpochMilli() }.getOrNull()
                if (dueAtMillis == null) {
                    workManager.cancelUniqueWork(uniqueName)
                    return@forEach
                }
                val now = System.currentTimeMillis()
                val delay = if (dueAtMillis <= now) 0L else
                    (dueAtMillis - now).coerceAtMost(TimeUnit.DAYS.toMillis(3650))
                val repeatHours = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                    .getLong(PREFERENCE_REPEAT_HOURS, DEFAULT_REPEAT_HOURS)
                    .coerceIn(MIN_REPEAT_HOURS, MAX_REPEAT_HOURS)
                val request = PeriodicWorkRequestBuilder<ManaLifeReminderWorker>(repeatHours, TimeUnit.HOURS)
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setInputData(
                        workDataOf(
                            ManaLifeReminderWorker.KEY_TASK_ID to task.id,
                            ManaLifeReminderWorker.KEY_DUE_AT to dueAtMillis
                        )
                    )
                    .build()
                workManager.enqueueUniquePeriodicWork(uniqueName, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "mana_life_task_reminders_v1"
        const val PREFERENCES_NAME = "mana_life_reminders"
        const val PREFERENCE_REPEAT_HOURS = "repeat_interval_hours"
        const val DEFAULT_REPEAT_HOURS = 24L
        const val MIN_REPEAT_HOURS = 1L
        const val MAX_REPEAT_HOURS = 24L
        internal fun uniqueWorkName(taskId: String) = "mana-life-reminder-$taskId"
    }
}

internal class ManaLifeReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val dueAt = inputData.getLong(KEY_DUE_AT, -1L)
        if (dueAt < 0L) return Result.failure()
        if (System.currentTimeMillis() < dueAt) return Result.success()

        // WorkManager stores its input data in its own database, so only opaque task ID and
        // deadline are persisted there. Read the actual task title from the encrypted store.
        val currentTask = runCatching {
            val file = File(applicationContext.filesDir, "mana/life-tasks.bin")
            val store = EncryptedFileManaLifeTaskStore(
                EncryptedFileManaDiaryStore(file, ManaAndroidKeyProvider(), "mana.life.v1")
            )
            ManaLifeManagerService(store).list(includeCompleted = true).firstOrNull { it.id == taskId }
        }.getOrElse { return Result.retry() } ?: return Result.success()
        if (currentTask.completed || currentTask.dueAt?.toEpochMilli() != dueAt) return Result.success()
        val title = currentTask.title.takeIf { it.isNotBlank() } ?: return Result.success()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return Result.success()

        val openIntent = Intent(applicationContext, MainActivity::class.java)
            .setAction(ManaLifeReminderActions.ACTION_OPEN)
            .putExtra(ManaLifeReminderActions.EXTRA_TASK_ID, taskId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPendingIntent = PendingIntent.getActivity(
            applicationContext,
            taskId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val completeIntent = Intent(applicationContext, MainActivity::class.java)
            .setAction(ManaLifeReminderActions.ACTION_CONFIRM_COMPLETE)
            .putExtra(ManaLifeReminderActions.EXTRA_TASK_ID, taskId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val completePendingIntent = PendingIntent.getActivity(
            applicationContext,
            taskId.hashCode() xor 0x434F4D50,
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozeIntent = Intent(applicationContext, ManaLifeReminderActionReceiver::class.java)
            .setAction(ManaLifeReminderActions.ACTION_SNOOZE_ONE_HOUR)
            .putExtra(ManaLifeReminderActions.EXTRA_TASK_ID, taskId)
        val snoozePendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            taskId.hashCode() xor 0x534E4F4F,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, ManaLifeReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Напоминание MANA")
            .setContentText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText("Срок задачи наступил: $title"))
            .setContentIntent(openPendingIntent)
            .addAction(android.R.drawable.ic_menu_view, "Открыть", openPendingIntent)
            .addAction(android.R.drawable.ic_media_pause, "На час", snoozePendingIntent)
            .addAction(android.R.drawable.checkbox_on_background, "Выполнено", completePendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return try {
            manager.notify(taskId.hashCode(), notification)
            Result.success()
        } catch (_: SecurityException) {
            // Permission may have been revoked after the explicit check above.
            Result.success()
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_DUE_AT = "due_at_epoch_ms"
    }
}
