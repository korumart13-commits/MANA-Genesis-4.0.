package com.mana.os.core

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManaLocalModelTaskPlannerTest {
    private class FakeReasoner(
        private val response: ManaReasoningResult
    ) : ManaReasoningPort {
        var lastRequest: ManaReasoningRequest? = null
        var calls: Int = 0

        override suspend fun respond(request: ManaReasoningRequest): ManaReasoningResult {
            calls++
            lastRequest = request
            return response
        }
    }

    private fun task(
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL
    ) = ManaTaskPlanningRequest(
        id = "goal-42",
        objective = "Read today's local status",
        principal = "owner",
        constraints = listOf("Do not use the network"),
        sensitivity = sensitivity
    )

    private fun response(json: String, local: Boolean = true) =
        ManaReasoningResult(json, if (local) "local.test" else "cloud.test", local)

    private val validJson = """{"schemaVersion":1,"actions":[{"id":"step.read","toolId":"local.read","input":"today","dependsOn":[],"requestApproval":false}]}"""

    @Test
    fun createsTypedPlanUsingOnlyLocalModelAndTrustedRequestIdentity() = runBlocking {
        val reasoner = FakeReasoner(response(validJson))
        val planner = ManaLocalModelTaskPlanner(reasoner)

        val plan = planner.createPlan(
            task(DataSensitivity.SENSITIVE),
            listOf("local.read", "local.write")
        )

        assertEquals("goal-42", plan.id)
        assertEquals("Read today's local status", plan.objective)
        assertEquals("local.read", plan.actions.single().toolId)
        assertEquals("owner", plan.actions.single().principal)
        assertEquals(DataSensitivity.SENSITIVE, plan.actions.single().sensitivity)
        assertEquals("today", plan.actions.single().input)
        assertFalse(reasoner.lastRequest!!.allowCloud)
        assertTrue(reasoner.lastRequest!!.sensitive)
        assertNull(reasoner.lastRequest!!.preferredCloudProvider)
        assertTrue(reasoner.lastRequest!!.prompt.contains("local.read"))
        assertTrue(reasoner.lastRequest!!.prompt.contains("Do not use the network"))
        assertEquals(1, reasoner.calls)
    }

    @Test
    fun rejectsResponseMarkedAsRemoteEvenWhenCloudWasDisallowed() = runBlocking {
        val reasoner = FakeReasoner(response(validJson, local = false))
        val planner = ManaLocalModelTaskPlanner(reasoner)

        assertFailsWith<IllegalStateException> {
            planner.createPlan(task(), listOf("local.read"))
        }
        assertFalse(reasoner.lastRequest!!.allowCloud)
    }

    @Test
    fun rejectsCapabilityNotInCurrentHydraCatalog() = runBlocking {
        val json = """{"schemaVersion":1,"actions":[{"id":"step.delete","toolId":"system.delete","input":"all","dependsOn":[]}]}"""
        val planner = ManaLocalModelTaskPlanner(FakeReasoner(response(json)))

        assertFailsWith<IllegalArgumentException> {
            planner.createPlan(task(), listOf("local.read"))
        }
    }

    @Test
    fun rejectsModelAttemptToForgePrincipalOrSensitivity() = runBlocking {
        val json = """{"schemaVersion":1,"actions":[{"id":"step.read","toolId":"local.read","input":"secret","dependsOn":[],"principal":"admin","sensitivity":"PUBLIC"}]}"""
        val planner = ManaLocalModelTaskPlanner(FakeReasoner(response(json)))

        assertFailsWith<IllegalArgumentException> {
            planner.createPlan(task(DataSensitivity.SECRET), listOf("local.read"))
        }
    }

    @Test
    fun rejectsInvalidSchemaAndMarkdownWrappedJson() = runBlocking {
        val invalidSchema = """{"schemaVersion":2,"actions":[{"id":"step.read","toolId":"local.read","input":"x","dependsOn":[]}]}"""
        val markdown = "Here is the plan:\n" + validJson
        val first = ManaLocalModelTaskPlanner(FakeReasoner(response(invalidSchema)))
        val second = ManaLocalModelTaskPlanner(FakeReasoner(response(markdown)))

        assertFailsWith<IllegalArgumentException> {
            first.createPlan(task(), listOf("local.read"))
        }
        assertFailsWith<IllegalArgumentException> {
            second.createPlan(task(), listOf("local.read"))
        }
    }

    @Test
    fun failsBeforeModelInvocationWhenPromptOrCatalogIsTooLarge() = runBlocking {
        val reasoner = FakeReasoner(response(validJson))
        val shortPromptPlanner = ManaLocalModelTaskPlanner(reasoner, maxPromptChars = 512)

        assertFailsWith<IllegalArgumentException> {
            shortPromptPlanner.createPlan(task(), listOf("local.read"))
        }
        assertEquals(0, reasoner.calls)

        val oversizedCatalog = (1..513).map { "local.tool_$it" }
        val normalPlanner = ManaLocalModelTaskPlanner(reasoner)
        assertFailsWith<IllegalArgumentException> {
            normalPlanner.createPlan(task(), oversizedCatalog)
        }
        assertEquals(0, reasoner.calls)
    }

    @Test
    fun rejectsEmptyCapabilityCatalog() = runBlocking {
        val reasoner = FakeReasoner(response(validJson))
        val planner = ManaLocalModelTaskPlanner(reasoner)

        assertFailsWith<IllegalArgumentException> {
            planner.createPlan(task(), emptyList())
        }
        assertEquals(0, reasoner.calls)
    }

    @Test
    fun rejectsMoreThanMaximumActions() = runBlocking {
        val actions = (1..65).joinToString(",") { index ->
            """{"id":"step.$index","toolId":"local.read","input":"$index","dependsOn":[]}"""
        }
        val planner = ManaLocalModelTaskPlanner(
            FakeReasoner(response("""{"schemaVersion":1,"actions":[$actions]}"""))
        )

        assertFailsWith<IllegalArgumentException> {
            planner.createPlan(task(), listOf("local.read"))
        }
    }
}
