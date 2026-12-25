package com.mana.brain

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManaCollaborationRelayTest {
    private val sha = "0123456789abcdef0123456789abcdef01234567"

    private class FakeProvider(
        override val id: String,
        private val answer: String = "ok",
        private val available: Boolean = true,
        private val failure: Exception? = null,
        private val waitMs: Long = 0
    ) : InferenceProvider {
        var receivedPrompt: String? = null
        override fun isAvailable() = available
        override suspend fun generate(prompt: String): String {
            receivedPrompt = prompt
            if (waitMs > 0) delay(waitMs)
            failure?.let { throw it }
            return answer
        }
    }

    @Test
    fun onlyExplicitlyAllowedProvidersReceiveTaskAndRolesAreSeparated() = runBlocking {
        val openAi = FakeProvider("openai", "implementation")
        val claude = FakeProvider("anthropic", "review")
        val result = ManaCollaborationRelay(listOf(openAi, claude)).execute(
            CollaborationRelayTask("task-1", sha, "Review the engine owner", allowOpenAi = true)
        )

        assertEquals(RelayProviderStatus.READY, result.outcomes.first { it.provider == "openai" }.status)
        assertEquals(RelayProviderStatus.NOT_REQUESTED, result.outcomes.first { it.provider == "anthropic" }.status)
        assertTrue(openAi.receivedPrompt.orEmpty().contains("lead implementation engineer"))
        assertNull(claude.receivedPrompt)
        assertEquals(sha, result.baseCommit)
    }

    @Test
    fun sensitiveTasksNeverReachEitherCloudProvider() = runBlocking {
        val openAi = FakeProvider("openai")
        val claude = FakeProvider("anthropic")
        val result = ManaCollaborationRelay(listOf(openAi, claude)).execute(
            CollaborationRelayTask("task-2", sha, "private data", true, true, sensitive = true)
        )

        assertTrue(result.outcomes.all { it.status == RelayProviderStatus.BLOCKED_SENSITIVE })
        assertNull(openAi.receivedPrompt)
        assertNull(claude.receivedPrompt)
        assertFalse(result.hasUsableResponse)
    }

    @Test
    fun providersRunIndependentlyAndRateLimitIsExplicit() = runBlocking {
        val openAi = FakeProvider(
            "openai",
            failure = CloudProviderHttpException(429)
        )
        val claude = FakeProvider("anthropic", "review complete")
        val result = ManaCollaborationRelay(listOf(openAi, claude)).execute(
            CollaborationRelayTask("task-3", sha, "inspect", true, true)
        )

        assertEquals(RelayProviderStatus.RATE_LIMITED, result.outcomes.first { it.provider == "openai" }.status)
        assertEquals(429, result.outcomes.first { it.provider == "openai" }.httpStatus)
        assertEquals(RelayProviderStatus.READY, result.outcomes.first { it.provider == "anthropic" }.status)
        assertTrue(result.hasUsableResponse)
    }

    @Test
    fun timeoutAndUnavailableAreReportedWithoutLeakingExceptions() = runBlocking {
        val slow = FakeProvider("openai", waitMs = 100)
        val missing = FakeProvider("anthropic", available = false)
        val result = ManaCollaborationRelay(listOf(slow, missing), providerTimeoutMs = 10).execute(
            CollaborationRelayTask("task-4", sha, "inspect", true, true)
        )

        assertEquals(RelayProviderStatus.TIMEOUT, result.outcomes.first { it.provider == "openai" }.status)
        assertEquals(RelayProviderStatus.UNAVAILABLE, result.outcomes.first { it.provider == "anthropic" }.status)
        assertNull(result.outcomes.first { it.provider == "openai" }.response)
    }

    @Test
    fun taskRequiresFullCommitShaAndDuplicateProvidersAreRejected() {
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            CollaborationRelayTask("task", "abc", "prompt")
        }
        val one = FakeProvider("openai")
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            ManaCollaborationRelay(listOf(one, FakeProvider("cloud-openai")))
        }
    }
}
