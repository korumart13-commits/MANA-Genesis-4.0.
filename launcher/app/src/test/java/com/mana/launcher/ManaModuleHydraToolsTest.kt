package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaModuleHydraToolsTest {
    @Test
    fun catalogueListsOnlyExplicitMANAEntryPointsAndLimitations() {
        val output = ManaModuleCatalogHydraTool().execute("")
        assertTrue(output.contains("avatar | 3D avatar studio"))
        assertTrue(output.contains("vehicle | Vehicle Diagnostics"))
        assertTrue(output.contains("shield | MANA Shield"))
        assertTrue(output.contains("live Brain-to-world bridge is not implemented"))
        assertTrue(output.contains("not an antivirus"))
        assertThrows(IllegalArgumentException::class.java) {
            ManaModuleCatalogHydraTool().execute("open everything")
        }
    }

    @Test
    fun openToolDispatchesOnlyExactAllowlistedModuleIds() {
        val opened = mutableListOf<String>()
        val tool = ManaModuleOpenHydraTool { opened += it }

        val result = tool.execute("vehicle")

        assertEquals(listOf("vehicle"), opened)
        assertTrue(result.contains("Vehicle Diagnostics"))
        assertTrue(result.contains("Read-only"))
    }

    @Test
    fun openToolRejectsArbitraryComponentsCommandsAndWhitespace() {
        val opened = mutableListOf<String>()
        val tool = ManaModuleOpenHydraTool { opened += it }

        assertThrows(IllegalArgumentException::class.java) { tool.execute("com.android.settings") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("avatar\n") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("Runtime.getRuntime().exec") }
        assertFalse(opened.isNotEmpty())
    }

    @Test
    fun statusToolReturnsOnlyProviderObservedSnapshotAndRejectsArguments() {
        var current = "engine.state=READY\\nmodel.inference=NOT_VERIFIED"
        val tool = ManaModuleStatusHydraTool { current }
        assertEquals(current, tool.execute(""))
        current = "engine.state=DEGRADED"
        assertEquals(current, tool.execute(""))
        assertThrows(IllegalArgumentException::class.java) { tool.execute("enable all") }
    }

    @Test
    fun statusToolRejectsEmptyOrOversizedSnapshots() {
        assertThrows(IllegalArgumentException::class.java) {
            ManaModuleStatusHydraTool { "  " }.execute("")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManaModuleStatusHydraTool { "x".repeat(8_001) }.execute("")
        }
    }

    @Test
    fun routeIdsAreUniqueAndEveryRouteHasAnEntryPointAndLimitation() {
        val routes = ManaModuleRoutes.all
        assertEquals(routes.size, routes.map { it.id }.distinct().size)
        assertTrue(routes.all { it.id.isNotBlank() && it.entryPoint.isNotBlank() && it.limitation.isNotBlank() })
    }
}
