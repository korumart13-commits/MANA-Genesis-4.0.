package com.mana.launcher

import com.mana.os.core.DataSensitivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaBrainShogunDecomposerTest {
    @Test fun parsesOnlyCatalogToolsAndKeepsDependencies() = runBlocking {
        val adapter = ManaBrainShogunDecomposer(
            ShogunPlanInference {
                """{"planId":"brain-plan","steps":[
                    {"id":"a","toolId":"readonly.lookup","input":"first","dependsOn":[]},
                    {"id":"b","toolId":"readonly.lookup","input":"second","dependsOn":["a"]}
                ]}"""
            },
            listOf(ShogunToolDescriptor("readonly.lookup", "Read-only local lookup", DataSensitivity.PUBLIC))
        )
        val plan = adapter.decompose("Gather two facts")
        assertEquals("brain-plan", plan.id)
        assertEquals("Gather two facts", plan.objective)
        assertEquals(listOf("a", "b"), plan.steps.map { it.id })
        assertEquals(listOf("a"), plan.steps[1].dependsOn)
        assertEquals("owner", plan.steps[0].call.principal)
        assertEquals(DataSensitivity.PUBLIC, plan.steps[0].call.sensitivity)
    }

    @Test fun rejectsToolOutsideAllowList() = runBlocking {
        val adapter = ManaBrainShogunDecomposer(
            ShogunPlanInference {
                """{"steps":[{"id":"x","toolId":"system.shell","input":"whoami","dependsOn":[]}]}"""
            },
            listOf(ShogunToolDescriptor("readonly.lookup", "Read-only lookup"))
        )
        assertThrows(IllegalArgumentException::class.java) { runBlocking { adapter.decompose("Do work") } }
        Unit
    }

    @Test fun rejectsCyclicPlanBeforeExecution() = runBlocking {
        val adapter = ManaBrainShogunDecomposer(
            ShogunPlanInference {
                """{"steps":[
                    {"id":"a","toolId":"readonly.lookup","input":"one","dependsOn":["b"]},
                    {"id":"b","toolId":"readonly.lookup","input":"two","dependsOn":["a"]}
                ]}"""
            },
            listOf(ShogunToolDescriptor("readonly.lookup", "Read-only lookup"))
        )
        assertThrows(IllegalArgumentException::class.java) { runBlocking { adapter.decompose("Do work") } }
        Unit
    }
}
