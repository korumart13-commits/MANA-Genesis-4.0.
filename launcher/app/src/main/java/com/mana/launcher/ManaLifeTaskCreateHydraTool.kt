package com.mana.launcher

import com.google.gson.JsonParser
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import java.time.Instant

/**
 * Creates exactly one Life Manager task from a bounded, owner-reviewed Shogun plan.
 * This mutating tool is serial-only and requires the one-time owner approval gate.
 */
internal class ManaLifeTaskCreateHydraTool(
    private val lifeManager: ManaLifeManagerService
) : ManaHydraTool {
    override val id: String = "life.tasks.create"
    override val capability = SecurityCapability("owner", "life.tasks.write", SecurityAction.WRITE)
    override val parallelSafe: Boolean = false

    override fun execute(input: String): String {
        require(input.length <= MAX_INPUT_CHARS) { "life.tasks.create input is too long" }
        val root = try {
            JsonParser.parseString(input)
        } catch (error: RuntimeException) {
            throw IllegalArgumentException("Invalid task creation JSON", error)
        }
        require(root.isJsonObject) { "Expected a JSON object with title and optional dueAt" }
        val obj = root.asJsonObject
        require(obj.entrySet().all { it.key == "title" || it.key == "dueAt" }) {
            "Only title and dueAt are accepted"
        }
        val titleElement = obj.get("title")
        require(titleElement != null && titleElement.isJsonPrimitive && titleElement.asJsonPrimitive.isString) {
            "title must be a string"
        }
        val title = titleElement.asString.trim()
        require(title.isNotEmpty() && title.length <= MAX_TITLE_CHARS) { "title is invalid" }

        val dueAt = obj.get("dueAt")?.let { element ->
            require(element.isJsonPrimitive && element.asJsonPrimitive.isString) { "dueAt must be an ISO-8601 string" }
            try {
                Instant.parse(element.asString).also { it.toEpochMilli() }
            } catch (error: RuntimeException) {
                throw IllegalArgumentException("dueAt must be a valid ISO-8601 instant", error)
            }
        }

        // Reaching this call requires Shogun to consume the exact one-time owner approval.
        val created = lifeManager.add(title, dueAt, requiresConfirmation = true)
        return "Создана задача: ${created.title} (ID: ${created.id})"
    }

    companion object {
        const val MAX_INPUT_CHARS = 1024
        const val MAX_TITLE_CHARS = 300
    }
}
