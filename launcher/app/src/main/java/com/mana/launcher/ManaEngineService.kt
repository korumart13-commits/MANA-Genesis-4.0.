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
 * Heavy runtime construction is deliberately kept off the Android main thread.
 */
class ManaEngineService : Service() {
    private val initializationExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MANA-Engine-Initialization")
    }
    private val ownerAcquired = AtomicBoolean(false)
    private val destroyed = AtomicBoolean(false)
    private val pendingModelLoadLock = Any()
    private val pendingModelLoadCallbacks = mutableListOf<(Result<String>) -> Unit>()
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
        fun localModelRuntime(): LocalModelRuntime? = ManaEngineProcessOwner.localModelRuntime()
        fun ensureSavedModelLoaded(callback: (Result<String>) -> Unit) {
            val queued = synchronized(pendingModelLoadLock) {
                if (!initializationComplete) {
                    pendingModelLoadCallbacks.add(callback)
                    true
                } else {
                    false
                }
            }
            if (!queued) dispatchSavedModelLoad(callback)
        }
        fun memoryService(): com.mana.os.core.ManaMemoryService? = ManaEngineProcessOwner.memoryService()
        fun capabilityPolicySnapshot(): com.mana.os.core.ManaSecurityState =
            checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }
                .capabilityPolicySnapshot()
        fun registeredCapabilities(): List<com.mana.os.core.SecurityCapability> =
            checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }
                .registeredCapabilities()
        fun setCapabilityPermission(
            resource: String,
            action: com.mana.os.core.SecurityAction,
            allowed: Boolean
        ) {
            checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }
                .setCapabilityPermission(resource, action, allowed)
        }
        fun availableSkills(query: String, limit: Int = 5) =
            checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }.availableSkills(query, limit)
        fun executeSkill(skillId: String, principal: String, variables: Map<String, String> = emptyMap()) =
            checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }.executeSkill(skillId, principal, variables)
        fun cloudGateway(): ManaCloudGateway = checkNotNull(ManaEngineProcessOwner.cloudGateway())
        fun yandexProvider(): ManaYandexAiStudioProvider = checkNotNull(ManaEngineProcessOwner.yandexProvider())
        suspend fun think(
            text: String,
            allowCloud: Boolean = false,
            sensitive: Boolean = false,
            preferredCloudProvider: String? = null,
            includePersonalMemory: Boolean = true,
            memoryQuery: String = text,
            executeActions: Boolean = true,
            principal: String = "owner",
            onChunk: (String) -> Unit = {}
        ) = checkNotNull(ManaEngineProcessOwner.engineRuntime()) { "MANA Engine is not initialized" }.think(
            text, allowCloud, sensitive, preferredCloudProvider, includePersonalMemory, memoryQuery,
            executeActions = executeActions, principal = principal, onChunk = onChunk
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
            Intent(this, ManaAIChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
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

        // Service.onCreate() runs on the app main thread. Model/runtime composition can do
        // disk and keystore work, so it must not block first-frame rendering.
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
            } finally {
                initializationComplete = true
                flushPendingModelLoadCallbacks()
            }
        }
    }

    private fun hasPublishedLocalModel(): Boolean {
        val directory = java.io.File(filesDir, "mana-models")
        val activeName = java.io.File(directory, "selected-model.active")
            .takeIf { it.isFile && it.canRead() }
            ?.readText()
            ?.trim()
            ?.takeIf { it == "selected-model.gguf" || it == "selected-model.litertlm" }
            ?: return false
        return java.io.File(directory, activeName).isFile &&
            java.io.File(directory, "selected-model.sha256").isFile
    }

    private fun dispatchSavedModelLoad(callback: (Result<String>) -> Unit) {
        val failure = initializationFailure
        if (failure != null) {
            runCatching {
                callback(Result.failure(IllegalStateException("MANA Engine initialization failed: $failure")))
            }
            return
        }

        val retried = AtomicBoolean(false)
        fun requestRestore() {
            runCatching {
                ManaEngineProcessOwner.ensureSavedModelLoaded(this) { result ->
                    if (
                        result.isFailure &&
                        retried.compareAndSet(false, true) &&
                        hasPublishedLocalModel()
                    ) {
                        // A first-boot "no saved model yet" scan may overlap the final
                        // atomic publish. Retry once after the model marker is visible.
                        requestRestore()
                    } else {
                        callback(result)
                    }
                }
            }.onFailure { error ->
                runCatching { callback(Result.failure(error)) }
            }
        }
        requestRestore()
    }

    private fun flushPendingModelLoadCallbacks() {
        val callbacks = synchronized(pendingModelLoadLock) {
            pendingModelLoadCallbacks.toList().also { pendingModelLoadCallbacks.clear() }
        }
        callbacks.forEach(::dispatchSavedModelLoad)
    }

    private fun releaseOwnerIfAcquired() {
        if (ownerAcquired.compareAndSet(true, false)) {
            ManaEngineProcessOwner.release()
        }
    }

    /**
     * Connects the already-implemented first-boot inventory and discovery workers
     * to the real Engine startup path. Checkpoint failure must not prevent scheduling.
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
            android.util.Log.w("MANA-Genesis", "Periodic inventory scheduling could not be scheduled", error)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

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
