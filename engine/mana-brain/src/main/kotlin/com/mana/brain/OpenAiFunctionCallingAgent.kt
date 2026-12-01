package com.mana.brain

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * OpenAI Responses API function-calling adapter.
 *
 * The model can only invoke functions explicitly registered by the host application.
 * This class has no shell, filesystem, GitHub, or Android permissions of its own.
 * The host must implement each function with its own narrow authorization checks.
 */
data class ManaAgentFunction(
    val name: String,
    val description: String,
    val parameters: JsonObject
) {
    init {
        require(name.matches(Regex("[A-Za-z0-9_]{1,64}")))
        require(description.length in 1..1024)
    }
}

fun interface ManaAgentFunctionExecutor {
    /** Execute one registered function. Implementations must enforce authorization. */
    suspend fun execute(name: String, arguments: JsonObject): String
}

class OpenAiFunctionCallingAgent(
    private val model: String,
    private val secretAlias: String,
    private val secrets: ManaSecretStore,
    private val functions: Map<String, Pair<ManaAgentFunction, ManaAgentFunctionExecutor>>,
    private val transport: CloudHttpTransport = UrlConnectionCloudTransport(),
    private val maxToolRounds: Int = 4,
    private val maxToolCalls: Int = 8
) {
    init {
        require(model.matches(Regex("[A-Za-z0-9._:-]{2,100}")))
        require(secretAlias.isNotBlank())
        require(maxToolRounds in 1..8)
        require(maxToolCalls in 1..16)
        require(functions.size <= 16)
        require(functions.all { (name, pair) -> name == pair.first.name })
    }

    suspend fun run(task: String): String {
        require(task.isNotBlank() && task.length <= 50_000)
        val key = secrets.readSecret(secretAlias)?.takeIf { it.isNotBlank() }
            ?: error("OpenAI API credential is not configured.")
        val input = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("role", "user")
                addProperty("content", task)
            })
        }
        val toolDefinitions = JsonArray().apply {
            functions.values.forEach { (spec, _) ->
                add(JsonObject().apply {
                    addProperty("type", "function")
                    addProperty("name", spec.name)
                    addProperty("description", spec.description)
                    add("parameters", spec.parameters)
                    addProperty("strict", true)
                })
            }
        }
        var totalCalls = 0

        repeat(maxToolRounds + 1) { round ->
            val requestBody = JsonObject().apply {
                addProperty("model", model)
                add("input", input)
                addProperty("max_output_tokens", 2048)
                addProperty("store", false)
                if (toolDefinitions.size() > 0) add("tools", toolDefinitions)
            }
            val response = transport.post(
                CloudHttpRequest(
                    "https://api.openai.com/v1/responses",
                    mapOf("Authorization" to "Bearer $key"),
                    requestBody.toString()
                )
            )
            if (response.statusCode !in 200..299) {
                error("OpenAI Responses API returned HTTP ${response.statusCode}. Check API key, model access, and quota.")
            }
            val root = JsonParser.parseString(response.body).asJsonObject
            val output = root.getAsJsonArray("output") ?: error("OpenAI response has no output.")
            val calls = output.filter {
                it.isJsonObject && it.asJsonObject.get("type")?.asString == "function_call"
            }
            if (calls.isEmpty()) {
                val answer = output.filter {
                    it.isJsonObject && it.asJsonObject.get("type")?.asString == "message"
                }.flatMap { item ->
                    (item.asJsonObject.getAsJsonArray("content") ?: JsonArray()).mapNotNull { part ->
                        part.asJsonObject.takeIf { it.get("type")?.asString == "output_text" }
                            ?.get("text")?.asString
                    }
                }.joinToString("")
                return answer.takeIf { it.isNotBlank() }
                    ?: error("OpenAI returned neither a text answer nor a function call.")
            }
            check(round < maxToolRounds) { "OpenAI exceeded the permitted tool-call rounds." }
            totalCalls += calls.size
            check(totalCalls <= maxToolCalls) { "OpenAI exceeded the permitted tool-call limit." }

            // Preserve the model's complete tool-call items before returning tool outputs.
            output.forEach { input.add(it) }
            calls.forEach { callElement ->
                val call = callElement.asJsonObject
                val name = call.get("name")?.asString.orEmpty()
                val callId = call.get("call_id")?.asString.orEmpty()
                require(callId.isNotBlank()) { "OpenAI function call has no call_id." }
                val result = runCatching {
                    val registered = functions[name] ?: error("Function is not registered: $name")
                    val rawArguments = call.get("arguments")?.asString.orEmpty()
                    require(rawArguments.length <= 16_384) { "Function arguments are too large." }
                    val arguments = JsonParser.parseString(rawArguments).asJsonObject
                    registered.second.execute(name, arguments).also {
                        require(it.length <= 32_768) { "Function result is too large." }
                    }
                }.fold(
                    onSuccess = { it },
                    onFailure = { error ->
                        // Do not leak exception messages, credentials, or internal paths to the model.
                        "Tool execution rejected: ${error.javaClass.simpleName}"
                    }
                )
                input.add(JsonObject().apply {
                    addProperty("type", "function_call_output")
                    addProperty("call_id", callId)
                    addProperty("output", result)
                })
            }
        }
        error("OpenAI agent stopped without a final answer.")
    }
}
