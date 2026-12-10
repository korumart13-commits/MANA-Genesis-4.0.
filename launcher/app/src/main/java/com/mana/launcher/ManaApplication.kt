package com.mana.launcher

import android.app.Application
import android.util.Log
import java.io.File

/**
 * Runs before app activities and services so a queued MANA data rollback is
 * applied before the Brain/Engine opens encrypted persistence files.
 */
class ManaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val outcome = runCatching {
            ManaRecoverySnapshotStore(
                File(filesDir, "mana"),
                File(filesDir, "mana-recovery")
            ).applyPendingRestore()
        }.onFailure { error ->
            Log.e("MANA-Recovery", "Pending data rollback could not be applied.", error)
        }.getOrNull()
        if (outcome != null) Log.i("MANA-Recovery", outcome)
    }
}
