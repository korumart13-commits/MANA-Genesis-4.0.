package com.mana.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import com.mana.immunity.bridge.IImmunityBridge

/**
 * Optional, signature-gated client for the standalone MANA Immunity app.
 *
 * The client is deliberately read-only except for reporting MANA events and acknowledging
 * mailbox items. It never silently applies device changes. Signature permission enforcement
 * requires both APKs to be signed by the same trusted certificate.
 */
class ManaImmunityBridgeClient(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val lock = Any()

    @Volatile
    private var remote: IImmunityBridge? = null

    @Volatile
    private var connection: ServiceConnection? = null

    fun bind(onConnectionChanged: ((Boolean, String?) -> Unit)? = null): Boolean {
        synchronized(lock) {
            if (connection != null) return true

            val newConnection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val api = service?.let(IImmunityBridge.Stub::asInterface)
                    synchronized(lock) { remote = api }
                    if (api == null) {
                        onConnectionChanged?.invoke(false, "Immunity returned an empty Binder")
                        return
                    }
                    runCatching {
                        api.reportManaEvent(
                            COMPONENT,
                            "MANA_CONNECTED",
                            "MANA Engine connected to the signature-protected Immunity bridge"
                        )
                    }
                    onConnectionChanged?.invoke(true, null)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    synchronized(lock) { remote = null }
                    onConnectionChanged?.invoke(false, "Immunity service disconnected")
                }

                override fun onBindingDied(name: ComponentName?) {
                    synchronized(lock) { remote = null; connection = null }
                    runCatching { appContext.unbindService(this) }
                    onConnectionChanged?.invoke(false, "Immunity binding died")
                }

                override fun onNullBinding(name: ComponentName?) {
                    synchronized(lock) { remote = null; connection = null }
                    runCatching { appContext.unbindService(this) }
                    onConnectionChanged?.invoke(false, "Immunity returned a null binding")
                }
            }

            val intent = Intent().setClassName(IMMUNITY_PACKAGE, IMMUNITY_SERVICE)
            return try {
                val bound = appContext.bindService(intent, newConnection, Context.BIND_AUTO_CREATE)
                if (bound) connection = newConnection
                else onConnectionChanged?.invoke(false, "Immunity app is not installed or service is unavailable")
                bound
            } catch (error: SecurityException) {
                onConnectionChanged?.invoke(false, "Signature permission rejected this build")
                false
            } catch (error: RuntimeException) {
                onConnectionChanged?.invoke(false, error.message ?: "Unable to bind to Immunity")
                false
            }
        }
    }

    fun getSecurityStatusJson(): String? =
        runCatching { remote?.getSecurityStatusJson() }.getOrNull()

    fun reportManaEvent(component: String, eventType: String, details: String): Boolean =
        runCatching {
            val api = remote ?: return false
            api.reportManaEvent(component, eventType, details)
            true
        }.getOrDefault(false)

    fun requestSecurityReview(reason: String): String? =
        runCatching { remote?.requestBrainReview(reason) }.getOrNull()

    fun getPendingActionsJson(): String? =
        runCatching { remote?.getPendingBrainActions() }.getOrNull()

    fun acknowledgeAction(actionId: String, result: String): Boolean =
        runCatching {
            val api = remote ?: return false
            api.acknowledgeBrainAction(actionId, result)
            true
        }.getOrDefault(false)

    fun isConnected(): Boolean = remote != null

    override fun close() {
        val old = synchronized(lock) {
            remote = null
            connection.also { connection = null }
        }
        if (old != null) runCatching { appContext.unbindService(old) }
    }

    companion object {
        const val IMMUNITY_PACKAGE = "com.mana.immunity"
        const val IMMUNITY_SERVICE = "com.mana.immunity.bridge.ImmunityBridgeService"
        const val BRAIN_ACCESS_PERMISSION = "com.mana.immunity.permission.BRAIN_ACCESS"
        private const val COMPONENT = "mana-engine"
    }
}
