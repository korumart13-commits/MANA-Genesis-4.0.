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
import android.os.Process
import com.mana.brain.ManaCapabilityStatus
import com.mana.brain.ManaTaskPlan
import com.mana.brain.ManaPlannerRequest
import java.util.concurrent.Executors

/**
 * Owns MANA Engine initialization and exposes a narrow local Binder API to app clients.
 * This is an app-level foreground service, not a privileged Android system daemon.
 */
class ManaEngineService : Service() {
    inner class LocalBinder : Binder() {
        private fun enforceOwnerProcess() {
            ManaBinderCallerGuard.enforceSameApp(Binder.getCallingUid(), Process.myUid())
        }

        fun isInitialized(): Boolean = ManaEngineProcessOwner.isPrepared() && ManaEngineProcessOwner.isInstalled()
        fun isReady(): Boolean = ManaEngineProcessOwner.isRunning()
        fun engineStatus(): Pair<com.mana.os.core.ManaEngineState, String?>? =
            ManaEngineProcessOwner.engineRuntime()?.statusSnapshot()
        fun parallelismStatus(): com.mana.os.core.ManaParallelismDecision? =
            ManaEngineProcessOwner.engineRuntime()?.currentParallelismDecision()
        suspend fun prepareBrainPlannedTask(objective: String): com.mana.os.core.ShogunApprovalRequest {
            enforceOwnerProcess()
            return checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }
                .prepareBrainPlannedTask(objective)
        }

        /** The UI must call this only after the owner has reviewed and confirmed the displayed plan. */
        suspend fun approveAndExecuteBrainPlannedTask(
            approvalId: String,
            ownerConfirmed: Boolean
        ): com.mana.os.core.ShogunPlanReport {
            enforceOwnerProcess()
            return checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }
                .approveAndExecuteBrainPlannedTask(approvalId, ownerConfirmed)
        }
        fun capabilitySnapshot(): List<ManaCapabilityStatus> = capabilityRuntime.snapshot()
        suspend fun createTaskPlan(
            task: String,
            deadlineDays: Int? = null,
            allowCloud: Boolean = false,
            sensitive: Boolean = false,
            includePersonalMemory: Boolean = false
        ): ManaTaskPlan {
            val memoryContext = if (includePersonalMemory) {
                ManaPlannerMemoryContext.from(ManaEngineProcessOwner.memoryService()?.recall(task).orEmpty())
            } else null
            val hasPersonalContext = memoryContext != null
            return checkNotNull(ManaEngineProcessOwner.taskPlanner()) { "MANA Planner is not initialized" }
                .createPlan(
                    ManaPlannerRequest(
                        task = task,
                        deadlineDays = deadlineDays,
                        allowCloud = allowCloud && !hasPersonalContext,
                        sensitive = sensitive || hasPersonalContext,
                        memoryContext = memoryContext
                    )
                )
        }
        fun localModelRuntime(): LocalModelRuntime = checkNotNull(ManaEngineProcessOwner.localModelRuntime())
        fun memoryService(): com.mana.os.core.ManaMemoryService? = ManaEngineProcessOwner.memoryService()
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
    private lateinit var capabilityRuntime: ManaCapabilityRuntime
    private val startupExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MANA-Engine-Bootstrap").apply { isDaemon = true }
    }
    private val ownershipLock = Any()
    private var destroyed = false
    private var ownerAcquired = false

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
            .setContentText("Центральный движок работает в фоновой службе приложения")
            .setContentIntent(openPending)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        // Do not open encrypted stores, initialize adapters or touch WorkManager on the
        // Service main thread. The Binder is available immediately; UI polls readiness off-thread.
        startupExecutor.execute {
            try {
                capabilityRuntime = ManaCapabilityRuntime(applicationContext)
                ManaEngineProcessOwner.acquire(applicationContext, ManaAndroidKeyProvider())
                val keepOwner = synchronized(ownershipLock) {
                    if (destroyed) false else {
                        ownerAcquired = true
                        true
                    }
                }
                if (!keepOwner) {
                    ManaEngineProcessOwner.release()
                    return@execute
                }
                startGenesisBootstrapJobs()
                android.util.Log.i("MANA", "MANA Engine startup finished on background executor.")
            } catch (error: Exception) {
                android.util.Log.e("MANA", "Unable to initialize MANA Engine in service", error)
                if (!synchronized(ownershipLock) { destroyed }) stopSelf()
            }
        }
    }

    /**
     * Connects the already-implemented first-boot inventory and discovery workers
     * to the real Engine startup path. Checkpoint failure must not prevent scheduling.
     */
    private fun startGenesisBootstrapJobs() {
        // Qwen3 is deliberately activated on the first owner prompt, not at service startup.
        // This avoids duplicate heavyweight inference probes and startup memory pressure.
        android.util.Log.i(
            "MANA-Model",
            "Bundled Qwen3 activation deferred until the first owner prompt."
        )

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

    override fun onTrimMemory(level: Int) {
        ManaEngineProcessOwner.localModelRuntime()?.onTrimMemory(level)
        super.onTrimMemory(level)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder = localBinder

    override fun onDestroy() {
        val releaseOwner = synchronized(ownershipLock) {
            destroyed = true
            val acquired = ownerAcquired
            ownerAcquired = false
            acquired
        }
        startupExecutor.shutdownNow()
        if (releaseOwner) ManaEngineProcessOwner.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "mana_engine_runtime"
        private const val NOTIFICATION_ID = 4120
    }
}
