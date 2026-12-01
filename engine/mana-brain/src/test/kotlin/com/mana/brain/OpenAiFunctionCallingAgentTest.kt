package com.mana.brain

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OpenAiFunctionCallingAgentTest {
    private class Secrets : ManaSecretStore {
        override fun readSecret(alias: String): String? =
            if (alias == "openai") "test-secret-never-log" else null
    }

    private class QueueTransport(private val responses: MutableList<String>) : CloudHttpTransport {
        val requests = mutableListOf<CloudHttpRequest>()
        override suspend fun post(request: CloudHttpRequest): CloudHttpResponse {
            requests += request
            return CloudHttpResponse(200, responses.removeAt(0))
        }
    }

    private fun tool(): Pair<ManaAgentFunction, ManaAgentFunctionExecutor> {
        val schema = JsonObject().apply {
            addProperty("type", "object")
            add("properties", JsonObject().apply {
                add("query", JsonObject().apply { addProperty("type", "string") })
            })
            add("required", com.google.gson.JsonArray().apply { add("query") })
            addProperty("additionalProperties", false)
        }
        val spec = ManaAgentFunction("search_project", "Search approved project sources.", schema)
        return spec to ManaAgentFunctionExecutor { _, args -> "found: ${args.get("query").asString}" }
    }

    @Test
    fun executesOnlyRegisteredFunctionAndContinuesToFinalAnswer() = runBlocking {
        val transport = QueueTransport(mutableListOf(
            """{"output":[{"type":"function_call","name":"search_project","call_id":"call_1","arguments":"{\"query\":\"Brain\"}"}]}""",
            """{"output":[{"type":"message","content":[{"type":"output_text","text":"Project result summarized."}]}]}"""
        ))
        val agent = OpenAiFunctionCallingAgent(
            "gpt-6", "openai", Secrets(), mapOf("search_project" to tool()), transport
        )
        assertEquals("Project result summarized.", agent.run("Inspect the Brain module."))
        assertEquals(2, transport.requests.size)
        assertTrue(transport.requests.all { it.url == "https://api.openai.com/v1/responses" })
        assertTrue(transport.requests.all { it.headers["Authorization"] == "Bearer test-secret-never-log" })
        assertTrue(transport.requests[0].body.contains("\"store\":false"))
        assertTrue(transport.requests[1].body.contains("\"function_call_output\""))
        assertTrue(transport.requests[1].body.contains("found: Brain"))
    }

    @Test
    fun unknownFunctionIsNotExecutedAndReceivesRejection() = runBlocking {
        val transport = QueueTransport(mutableListOf(
            """{"output":[{"type":"function_call","name":"run_shell","call_id":"call_2","arguments":"{}"}]}""",
            """{"output":[{"type":"message","content":[{"type":"output_text","text":"No shell access."}]}]}"""
        ))
        val agent = OpenAiFunctionCallingAgent(
            "gpt-6", "openai", Secrets(), mapOf("search_project" to tool()), transport
        )
        assertEquals("No shell access.", agent.run("Run a command."))
        assertTrue(transport.requests[1].body.contains("Tool execution rejected"))
    }

    @Test
    fun missingCredentialStopsBeforeNetwork() = runBlocking {
        val transport = QueueTransport(mutableListOf())
        val agent = OpenAiFunctionCallingAgent(
            "gpt-6", "missing", Secrets(), mapOf("search_project" to tool()), transport
        )
        assertFailsWith<IllegalStateException> { agent.run("hello") }
        assertTrue(transport.requests.isEmpty())
    }
}
