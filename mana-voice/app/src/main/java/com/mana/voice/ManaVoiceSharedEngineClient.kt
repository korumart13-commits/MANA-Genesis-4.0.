package com.mana.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import com.mana.brain.IManaEngineBackend
import com.mana.brain.IManaEngineBackendCallback
import com.mana.brain.ManaBrainRequest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Optional signature-protected connection used by the standalone Voice APK.
 * When Voice is embedded in MANA XZ, ManaVoiceEngineHost remains the in-process path.
 */
class ManaVoiceSharedEngineClient(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false

    fun requestTextAssist(prompt: String, callback: (Result<String>) -> Unit) {
        if (prompt.isBlank() || prompt.length > MAX_PROMPT_CHARS) {
            callback(Result.failure(IllegalArgumentException("Текст пустой или слишком длинный")))
            return
        }
        if (closed) {
            callback(Result.failure(IllegalStateException("MANA Voice уже закрыта")))
            return
        }
        worker.execute {
            val result = runCatching { requestBlocking(prompt) }
                .mapCatching { answer ->
                    answer?.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Общий MANA Engine недоступен или не вернул локальный ответ")
                }
            main.post {
                if (!closed) callback(result)
            }
        }
    }

    private fun requestBlocking(prompt: String): String? {
        val connected = CountDownLatch(1)
        val remote = AtomicReference<IManaEngineBackend?>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                remote.set(IManaEngineBackend.Stub.asInterface(service))
                connected.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                remote.set(null)
                connected.countDown()
            }
            override fun onBindingDied(name: ComponentName?) {
                remote.set(null)
                connected.countDown()
            }
            override fun onNullBinding(name: ComponentName?) {
                remote.set(null)
                connected.countDown()
            }
        }
        val intent = Intent(ACTION_BIND).setComponent(ComponentName(LAUNCHER_PACKAGE, BRIDGE_CLASS))
        val bound = try {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        if (!bound) return null

        return try {
            if (!connected.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) return null
            val backend = remote.get() ?: return null
            if (backend.getProtocolVersion() != PROTOCOL_VERSION ||
                backend.getEngineState() != READY_STATE
            ) return null

            val request = ManaBrainRequest().apply {
                text = prompt
                memoryQuery = ""
                allowCloud = false
                sensitive = true
                preferredCloudProvider = null
                includePersonalMemory = false
                allowPersonalMemoryToCloud = false
            }
            val answer = AtomicReference<String?>()
            val finished = CountDownLatch(1)
            backend.think(request, object : IManaEngineBackendCallback.Stub() {
                override fun onResult(
                    text: String?,
                    provider: String?,
                    local: Boolean,
                    memoryItemsUsed: Int
                ) {
                    if (local) answer.set(text)
                    finished.countDown()
                }
                override fun onError(code: String?, message: String?) {
                    finished.countDown()
                }
            })
            if (!finished.await(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) null else answer.get()
        } catch (_: SecurityException) {
            null
        } catch (_: RemoteException) {
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: RuntimeException) {
            null
        } finally {
            runCatching { appContext.unbindService(connection) }
        }
    }

    override fun close() {
        closed = true
        worker.shutdownNow()
    }

    companion object {
        private const val LAUNCHER_PACKAGE = "com.mana.launcher"
        private const val BRIDGE_CLASS = "com.mana.launcher.ManaEngineBridgeService"
        private const val ACTION_BIND = "com.mana.action.BIND_ENGINE_BACKEND"
        private const val PROTOCOL_VERSION = 1
        private const val READY_STATE = "READY"
        private const val MAX_PROMPT_CHARS = 32_768
        private const val BIND_TIMEOUT_SECONDS = 2L
        private const val REQUEST_TIMEOUT_SECONDS = 120L
    }
}
