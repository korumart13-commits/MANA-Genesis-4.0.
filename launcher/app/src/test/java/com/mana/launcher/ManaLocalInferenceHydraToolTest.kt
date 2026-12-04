package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaLocalInferenceHydraToolTest {
    private class ProbeState : ManaLocalInferenceProbeStatePort {
        private var value = "NOT_VERIFIED"
        override fun current() = value
        override fun markVerified() { value = "VERIFIED_IN_THIS_PROCESS" }
    }

    @Test
    fun executesRealLocalCallbackAndMarksOnlySuccessfulLocalProbe() {
        val state = ProbeState()
        val tool = ManaLocalInferenceHydraTool(
            infer = { prompt -> "Ответ на: $prompt" to true },
            verifiedState = state
        )
        assertEquals("model.infer", tool.id)
        assertEquals("model.infer", tool.capability.resource)
        assertEquals("EXECUTE", tool.capability.action.name)
        assertFalse(tool.parallelSafe)

        val result = tool.execute("Проверь локальный движок")
        assertTrue(result.startsWith("inference=VERIFIED\nprovider=local\n"))
        assertTrue(result.contains("Ответ на: Проверь локальный движок"))
        assertEquals("VERIFIED_IN_THIS_PROCESS", state.current())
    }

    @Test
    fun rejectsCloudFallbackAndDoesNotMarkProbeVerified() {
        val state = ProbeState()
        val tool = ManaLocalInferenceHydraTool({ "cloud response" to false }, state)
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("Не отправляй запрос в облако")
        }
        assertEquals("NOT_VERIFIED", state.current())
    }

    @Test
    fun rejectsBlankAndOversizedPromptsBeforeInference() {
        var called = false
        val tool = ManaLocalInferenceHydraTool({ called = true; "ok" to true }, ProbeState())
        assertThrows(IllegalArgumentException::class.java) { tool.execute("  ") }
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("x".repeat(ManaLocalInferenceHydraTool.MAX_PROMPT_CHARS + 1))
        }
        assertFalse(called)
    }

    @Test
    fun boundsAndSanitizesOutput() {
        val tool = ManaLocalInferenceHydraTool(
            { "a\u0000" + "b".repeat(7_000) to true },
            ProbeState()
        )
        val result = tool.execute("test")
        assertTrue(result.length <= 6_050)
        assertFalse(result.contains("\u0000"))
    }
}
