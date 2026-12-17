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
 * A single binding is held for the game Activity lifetime so the Engine service is not
 * repeatedly created and destroyed between turns. If the launcher is absent, differently
 * signed, or has no ready local model, the game falls back to its bundled llama.cpp runtime.
 * Game prompts are always local-only.
 */
class ManaSharedEngineClient(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val lock = Any()
    @Volatile private var backend: IManaEngineBackend? = null
    private var bound = false
    private var closed = false
    private var connected = CountDownLatch(1)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            synchronized(lock) {
                backend = IManaEngineBackend.Stub.asInterface(service)
                connected.countDown()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(lock) {
                backend = null
                connected = CountDownLatch(1)
            }
        }

        override fun onBindingDied(name: ComponentName?) {
            detachDeadBinding()
        }

        override fun onNullBinding(name: ComponentName?) {
            detachDeadBinding()
        }
    }

    fun isReady(): Boolean {
        val remote = connectBackend() ?: return false
        return try {
            remote.getProtocolVersion() == PROTOCOL_VERSION &&
                remote.getEngineState() == READY_STATE
        } catch (_: RemoteException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    fun think(prompt: String): String? {
        if (prompt.isBlank() || prompt.length > MAX_PROMPT_CHARS) return null
        val remote = connectBackend() ?: return null
        return try {
            if (remote.getProtocolVersion() != PROTOCOL_VERSION ||
                remote.getEngineState() != READY_STATE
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
            val result = AtomicReference<String?>(null)
            val finished = CountDownLatch(1)
            remote.think(request, object : IManaEngineBackendCallback.Stub() {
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
        } catch (_: SecurityException) {
            null
        } catch (_: RemoteException) {
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun connectBackend(): IManaEngineBackend? {
        val waitForConnection: CountDownLatch
        synchronized(lock) {
            if (closed) return null
            backend?.let { return it }
            if (!bound) {
                connected = CountDownLatch(1)
                val intent = Intent(ACTION_BIND).setComponent(
                    ComponentName(LAUNCHER_PACKAGE, BRIDGE_CLASS)
                )
                bound = try {
                    appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                } catch (_: SecurityException) {
                    false
                } catch (_: RuntimeException) {
                    false
                }
                if (!bound) return null
            }
            waitForConnection = connected
        }

        return try {
            if (waitForConnection.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) backend else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    private fun detachDeadBinding() {
        val shouldUnbind = synchronized(lock) {
            backend = null
            connected = CountDownLatch(1)
            if (bound) {
                bound = false
                true
            } else false
        }
        if (shouldUnbind) runCatching { appContext.unbindService(connection) }
    }

    override fun close() {
        val shouldUnbind = synchronized(lock) {
            if (closed) return
            closed = true
            backend = null
            connected.countDown()
            if (bound) {
                bound = false
                true
            } else false
        }
        if (shouldUnbind) runCatching { appContext.unbindService(connection) }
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
