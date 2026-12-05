package com.mana.os.core

import kotlinx.coroutines.runBlocking
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ManaNeuralMeshTest {
    @Test
    fun createsIndependentBoundedCloneContextsAndCollectsResults() = runBlocking {
        val prompts = Collections.synchronizedList(mutableListOf<ManaReasoningRequest>())
        val mesh = ManaNeuralMesh(
            reasoning = ManaReasoningPort { request ->
                prompts += request
                ManaReasoningResult("finding-${prompts.size}", "local-test", true)
            },
            maxClones = 3,
            maxParallelClones = 2
        )

        val report = mesh.deliberate(
            task = "Сравни три архитектуры, исследуй риски и предложи лучший вариант.",
            context = "Только локальные данные.",
            allowCloud = true,
            sensitive = true
        )

        assertEquals(3, report.cloneResults.size)
        assertEquals(3, report.successfulClones)
        assertEquals(0, report.failedClones)
        assertEquals(3, prompts.size)
        assertEquals(3, prompts.map { it.prompt.substringAfter("Твоя роль: ").substringBefore('.') }.distinct().size)
        assertTrue(prompts.all { it.sensitive && !it.allowCloud })
        assertTrue(report.cloneResults.all { it.text != null && it.local == true })
    }

    @Test
    fun reportsIndividualCloneFailuresWithoutLosingOtherFindings() = runBlocking {
        var calls = 0
        val mesh = ManaNeuralMesh(
            reasoning = ManaReasoningPort {
                calls++
                if (calls == 1) error("synthetic clone failure")
                ManaReasoningResult("independent finding", "local-test", true)
            },
            maxClones = 3,
            maxParallelClones = 1
        )

        val report = mesh.deliberate(
            task = "Проанализируй архитектуру и предложи план реализации.",
            context = "Тестовый контекст",
            allowCloud = false,
            sensitive = false
        )

        assertEquals(2, report.successfulClones)
        assertEquals(1, report.failedClones)
        assertNotNull(report.cloneResults.firstOrNull { it.failure != null })
        assertFalse(report.cloneResults.filter { it.text != null }.isEmpty())
    }

    @Test
    fun rejectsUnboundedCloneConfiguration() {
        val invalid = runCatching {
            ManaNeuralMesh(ManaReasoningPort { ManaReasoningResult("x", "test", true) }, maxClones = 99)
        }
        assertTrue(invalid.isFailure)
    }
}
