package com.mana.rebuild

import org.junit.Assert.assertTrue
import org.junit.Test

class StartupContractTest {
    @Test
    fun cleanRebuildHasExplicitInitialVersion() {
        assertTrue(BuildContract.initialVersion.startsWith("0.1"))
    }
}

internal object BuildContract {
    const val initialVersion = "0.1.0-clean"
}
