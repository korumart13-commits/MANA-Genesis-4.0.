package com.mana.launcher

import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-owned callback indirection for the optional Hermes companion.
 *
 * The connector can outlive an Activity. Keeping UI callbacks behind this router lets
 * an Activity detach on destruction without terminating a healthy Hermes process or
 * retaining a stale Activity through ACP notification/permission lambdas. A binding
 * token prevents an older Activity from clearing a newer Activity's handlers.
 */
internal class HermesTermuxUiCallbackRouter {
    internal data class BindingToken internal constructor(val value: Long)

    private val nextToken = AtomicLong()
    @Volatile private var currentToken: BindingToken? = null
    @Volatile private var permissionHandler: HermesAcpPermissionHandler? = null
    @Volatile private var sessionUpdateHandler: suspend (HermesAcpSessionUpdate) -> Unit = {}
    @Volatile private var transportFailureHandler: suspend (Exception) -> Unit = {}

    @Synchronized
    fun bind(
        permissionHandler: HermesAcpPermissionHandler?,
        onSessionUpdate: suspend (HermesAcpSessionUpdate) -> Unit,
        onTransportFailure: suspend (Exception) -> Unit
    ): BindingToken {
        val token = BindingToken(nextToken.incrementAndGet())
        this.permissionHandler = permissionHandler
        sessionUpdateHandler = onSessionUpdate
        transportFailureHandler = onTransportFailure
        currentToken = token
        return token
    }

    @Synchronized
    fun currentToken(): BindingToken? = currentToken

    /** Detaches only the Activity that owns [token], or all callbacks when token is null. */
    @Synchronized
    fun clear(token: BindingToken? = null) {
        if (token != null && token != currentToken) return
        currentToken = null
        permissionHandler = null
        sessionUpdateHandler = {}
        transportFailureHandler = {}
    }

    suspend fun handlePermissionRequest(method: String, params: JSONObject): JSONObject =
        permissionHandler?.handle(method, params) ?: cancelledOutcome()

    suspend fun onSessionUpdate(update: HermesAcpSessionUpdate) {
        sessionUpdateHandler(update)
    }

    suspend fun onTransportFailure(error: Exception) {
        transportFailureHandler(error)
    }

    private fun cancelledOutcome(): JSONObject =
        JSONObject().put("outcome", JSONObject().put("outcome", "cancelled"))
}
