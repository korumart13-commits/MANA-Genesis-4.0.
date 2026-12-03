package com.mana.launcher

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import java.time.Duration

/**
 * Android-owned call-screening integration.
 *
 * It never answers, records, rejects, silences or delays a call. It responds allow/pass-through
 * immediately (within the platform's deadline), then performs a local contact lookup and may
 * show a privacy-minimal notification for an unknown caller. No number/name/transcript is logged
 * or sent to network services.
 */
class ManaCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val safeResponse = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

        // Always respond before doing optional contact lookup or notification work.
        try {
            respondToCall(callDetails, safeResponse)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to deliver the pass-through call-screening response", error)
            return
        }

        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val handle = callDetails.handle
        Thread({
            val number = handle?.takeIf { it.scheme.equals("tel", ignoreCase = true) }
                ?.schemeSpecificPart
                .orEmpty()
            val contactMatch = if (
                number.isNotBlank() &&
                checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            ) {
                runCatching { ManaContactIntelligence(applicationContext).findByPhone(number) }.getOrNull()
            } else null

            val settings = ManaReceptionistSettings(
                personality = preferences.getString("personality", "playful") ?: "playful",
                autoAnswerDelay = Duration.ofSeconds(
                    preferences.getInt("auto_answer_delay_seconds", 10).coerceIn(0, 60).toLong()
                ),
                summarizeCalls = preferences.getBoolean("summarize_calls", true),
                handleUnknownNumbers = preferences.getBoolean("handle_unknown_numbers", true)
            )
            val decision = ManaSmartReceptionistPolicy(settings).onIncomingCall(
                numberKnown = contactMatch != null
            )
            if (decision.unknownCaller) {
                postUnknownCallerNotification()
            }
        }, "MANA-CallScreening-LocalLookup").apply {
            isDaemon = true
            start()
        }
    }

    private fun postUnknownCallerNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "MANA Smart Receptionist",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Privacy-minimal notifications for unknown incoming callers"
                    setShowBadge(false)
                }
            )
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_RECEPTIONIST
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            this,
            NOTIFICATION_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("MANA • неизвестный номер")
            .setContentText("Вызов пропущен штатной фильтрацией. Автоответ и запись не выполнялись.")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        runCatching { manager.notify(UNKNOWN_CALL_NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "Unable to show unknown caller notification", it) }
    }

    companion object {
        const val ACTION_OPEN_RECEPTIONIST = "com.mana.action.OPEN_SMART_RECEPTIONIST"
        private const val TAG = "MANA-CallScreening"
        private const val PREFERENCES = "mana.smart_receptionist"
        private const val CHANNEL_ID = "mana.receptionist.unknown-call"
        private const val UNKNOWN_CALL_NOTIFICATION_ID = 7001
        private const val NOTIFICATION_REQUEST_CODE = 7001
    }
}
