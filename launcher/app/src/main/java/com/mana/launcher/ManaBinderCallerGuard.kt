package com.mana.launcher

/**
 * Rejects Binder calls made outside the app's own Linux UID.
 *
 * ManaEngineService is non-exported; this guard is defense in depth for the
 * privileged-in-app Shogun prepare/execute entry points.
 */
internal object ManaBinderCallerGuard {
    fun enforceSameApp(callingUid: Int, processUid: Int) {
        if (callingUid != processUid) {
            throw SecurityException("MANA Engine Binder is restricted to the owning application UID.")
        }
    }
}
