package com.mana.nativeworld

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import com.mana.brain.IManaEngineBackend
import com.mana.brain.IManaEngineBackendCallback
import com.mana.brain.ManaBrainRequest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Optional client for the signature-protected MANA XZ Engine.
 * If the launcher is absent, differently signed, or has no ready local model, the game
 * falls back to its bundled llama.cpp runtime. Game prompts are local-only.
 */
class ManaSharedEngineClient(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext

    fun isReady(): Boolean = withBackend { backend ->
        backend.getProtocolVersion() == PROTOCOL_VERSION &&
            backend.getEngineState() == READY_STATE
    } ?: false

    fun think(prompt: String): String? {
        if (prompt.isBlank() || prompt.length > MAX_PROMPT_CHARS) return null
        return withBackend { backend ->
            if (backend.getProtocolVersion() != PROTOCOL_VERSION ||
                backend.getEngineState() != READY_STATE
            ) return@withBackend null

            val request = ManaBrainRequest().apply {
                text = prompt
                memoryQuery = ""
                allowCloud = false
                sensitive = true
                preferredCloudProvider = null
                includePersonalMemory = false
                allowPersonalMemoryToCloud = false
            }
            val result = AtomicReference<String?>(null)
            val finished = CountDownLatch(1)
            backend.think(request, object : IManaEngineBackendCallback.Stub() {
                override fun onResult(
                    text: String?,
                    provider: String?,
                    local: Boolean,
                    memoryItemsUsed: Int
                ) {
                    if (local && !text.isNullOrBlank()) result.set(text)
                    finished.countDown()
                }

                override fun onError(code: String?, message: String?) {
                    finished.countDown()
                }
            })
            if (!finished.await(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) null else result.get()
        }
    }

    private fun <T> withBackend(block: (IManaEngineBackend) -> T): T? {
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
        val intent = Intent(ACTION_BIND).setComponent(
            ComponentName(LAUNCHER_PACKAGE, BRIDGE_CLASS)
        )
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
            block(backend)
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

    override fun close() = Unit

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
