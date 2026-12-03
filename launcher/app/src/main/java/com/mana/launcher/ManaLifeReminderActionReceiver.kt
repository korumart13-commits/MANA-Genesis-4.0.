package com.mana.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.NotificationManager

internal object ManaLifeReminderActions {
    const val ACTION_OPEN = "com.mana.launcher.action.LIFE_TASK_OPEN"
    const val ACTION_CONFIRM_COMPLETE = "com.mana.launcher.action.LIFE_TASK_CONFIRM_COMPLETE"
    const val ACTION_SNOOZE_ONE_HOUR = "com.mana.launcher.action.LIFE_TASK_SNOOZE_ONE_HOUR"
    const val EXTRA_TASK_ID = "com.mana.launcher.extra.LIFE_TASK_ID"
}

/**
 * Handles only the explicit one-hour snooze tap. Completion is routed to MainActivity
 * and requires a separate confirmation dialog before the encrypted task is changed.
 */
internal class ManaLifeReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ManaLifeReminderActions.ACTION_SNOOZE_ONE_HOUR) return
        val taskId = intent.getStringExtra(ManaLifeReminderActions.EXTRA_TASK_ID)
            ?.takeIf { it.isNotBlank() && it.length <= 128 } ?: return
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread({
            try {
                runCatching {
                    if (ManaLifeReminderScheduler(appContext).snoozeOneHour(taskId)) {
                        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        manager.cancel(taskId.hashCode())
                    }
                }.onFailure { error ->
                    android.util.Log.w("MANA", "Unable to snooze Life Manager reminder", error)
                }
            } finally {
                pending.finish()
            }
        }, "mana-life-reminder-snooze").start()
    }
}
