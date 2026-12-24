package com.mana.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Binder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns MANA Engine initialization and exposes a narrow local Binder API to app clients.
 * This is an app-level foreground service, not a privileged Android system daemon.
 *
 * Keystore, encrypted-memory and runtime composition are deliberately initialized off
 * the Android main thread so the first MANA screen can render without waiting on I/O.
 */
class ManaEngineService : Service() {
    private val initializationExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MANA-Engine-Initialization")
    }
    private val ownerAcquired = AtomicBoolean(false)
    private val destroyed = AtomicBoolean(false)
    @Volatile private var initializationComplete = false
    @Volatile private var initializationFailure: String? = null

    inner class LocalBinder : Binder() {
        fun isInitializationComplete(): Boolean = initializationComplete
        fun initializationError(): String? = initializationFailure
        fun isInitialized(): Boolean =
            initializationComplete &&
                initializationFailure == null &&
                ManaEngineProcessOwner.isPrepared() &&
                ManaEngineProcessOwner.isInstalled()
        fun isReady(): Boolean = isInitialized() && ManaEngineProcessOwner.isRunning()
        fun localModelRuntime(): LocalModelRuntime = checkNotNull(ManaEngineProcessOwner.localModelRuntime())
        fun memoryService(): com.mana.os.core.ManaMemoryService? = ManaEngineProcessOwner.memoryService()
        fun diaryService(): com.mana.os.core.ManaDiaryService? = ManaEngineProcessOwner.diaryService()
        fun lifeManagerService(): com.mana.os.core.ManaLifeManagerService? = ManaEngineProcessOwner.lifeManagerService()
        fun adaptiveKnowledgeService(): com.mana.os.core.ManaAdaptiveKnowledgeService? = ManaEngineProcessOwner.adaptiveKnowledgeService()
        fun futureUpdateService(): com.mana.os.core.ManaFutureUpdateService? = ManaEngineProcessOwner.futureUpdateService()
        fun cloudGateway(): ManaCloudGateway = checkNotNull(ManaEngineProcessOwner.cloudGateway())
        fun yandexProvider(): ManaYandexAiStudioProvider = checkNotNull(ManaEngineProcessOwner.yandexProvider())
        suspend fun think(
            text: String,
            allowCloud: Boolean = false,
            sensitive: Boolean = false,
            preferredCloudProvider: String? = null,
            includePersonalMemory: Boolean = true,
            memoryQuery: String = text
        ) = checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }.think(
            text, allowCloud, sensitive, preferredCloudProvider, includePersonalMemory, memoryQuery
        )
    }

    private val localBinder = LocalBinder()

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "MANA Engine", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openPending = PendingIntent.getActivity(
            this,
            4120,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        })
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("MANA Engine активен")
            .setContentText("Центральный движок запускается в фоновой службе приложения")
            .setContentIntent(openPending)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        initializationExecutor.execute {
            try {
                ManaEngineProcessOwner.acquire(this, ManaAndroidKeyProvider())
                ownerAcquired.set(true)
                if (destroyed.get()) {
                    releaseOwnerIfAcquired()
                    return@execute
                }
                startGenesisBootstrapJobs()
            } catch (error: Exception) {
                initializationFailure = error.message ?: error.javaClass.simpleName
                android.util.Log.e("MANA", "Unable to initialize MANA Engine in service", error)
                stopSelf()
            } catch (error: OutOfMemoryError) {
                initializationFailure = "Недостаточно памяти для запуска MANA Engine"
                android.util.Log.e("MANA", "MANA Engine initialization ran out of memory", error)
                stopSelf()
            } finally {
                initializationComplete = true
            }
        }
    }

    private fun releaseOwnerIfAcquired() {
        if (ownerAcquired.compareAndSet(true, false)) {
            ManaEngineProcessOwner.release()
        }
    }

    /**
     * Connects the first-boot inventory and discovery workers to the real Engine startup path.
     * Checkpoint failure must not prevent scheduling or stop the interactive app.
     */
    private fun startGenesisBootstrapJobs() {
        ManaEngineProcessOwner.ensureSavedModelLoaded(this) { result ->
            result.onSuccess { modelName ->
                android.util.Log.i("MANA-Model", "Previously verified local model restored: $modelName")
            }.onFailure { error ->
                android.util.Log.w("MANA-Model", "Saved local model could not be restored", error)
            }
        }

        runCatching {
            val plan = ManaGenesisFirstBootService(this).refresh()
            android.util.Log.i(
                "MANA-Genesis",
                "First-boot checkpoint saved: ${plan.orderedWork.size} queued, ${plan.blockedWork.size} blocked."
            )
        }.onFailure { error ->
            android.util.Log.w("MANA-Genesis", "First-boot checkpoint could not be saved", error)
        }

        runCatching {
            ManaGenesisWorkScheduler.ensureScheduled(this)
        }.onFailure { error ->
            android.util.Log.w("MANA-Genesis", "Background inventory/source discovery could not be scheduled", error)
        }
    }

    // Keep Android's managed restart policy; startup still has to re-check consent and resources.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder = localBinder

    override fun onDestroy() {
        destroyed.set(true)
        initializationExecutor.shutdownNow()
        releaseOwnerIfAcquired()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "mana_engine_runtime"
        private const val NOTIFICATION_ID = 4120
    }
}
