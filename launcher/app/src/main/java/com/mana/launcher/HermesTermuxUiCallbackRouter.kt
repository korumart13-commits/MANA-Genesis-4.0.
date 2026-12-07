package com.mana.launcher

import org.json.JSONObject

/**
 * Process-owned callback indirection for the optional Hermes companion.
 *
 * The connector can outlive an Activity. Keeping UI callbacks behind this router lets
 * an Activity detach on destruction without terminating a healthy Hermes process or
 * retaining a stale Activity through ACP notification/permission lambdas.
 */
internal class HermesTermuxUiCallbackRouter {
    @Volatile private var permissionHandler: HermesAcpPermissionHandler? = null
    @Volatile private var sessionUpdateHandler: suspend (HermesAcpSessionUpdate) -> Unit = {}
    @Volatile private var transportFailureHandler: suspend (Exception) -> Unit = {}

    fun bind(
        permissionHandler: HermesAcpPermissionHandler?,
        onSessionUpdate: suspend (HermesAcpSessionUpdate) -> Unit,
        onTransportFailure: suspend (Exception) -> Unit
    ) {
        this.permissionHandler = permissionHandler
        sessionUpdateHandler = onSessionUpdate
        transportFailureHandler = onTransportFailure
    }

    /** Detaches Activity-owned handlers while leaving the process-owned agent connected. */
    fun clear() {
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
