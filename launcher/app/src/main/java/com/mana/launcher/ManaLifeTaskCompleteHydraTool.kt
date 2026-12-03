package com.mana.launcher

import com.google.gson.JsonParser
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability

/**
 * Completes one existing Life Manager task.
 * This mutating tool is never parallel-safe and is reachable only through Shogun's
 * one-time owner-approved plan and the dedicated WRITE capability.
 */
internal class ManaLifeTaskCompleteHydraTool(
    private val lifeManager: ManaLifeManagerService
) : ManaHydraTool {
    override val id: String = "life.tasks.complete"
    override val capability = SecurityCapability("owner", "life.tasks.write", SecurityAction.WRITE)
    override val parallelSafe: Boolean = false

    override fun execute(input: String): String {
        require(input.length <= MAX_INPUT_CHARS) { "life.tasks.complete input is too long" }
        val root = try {
            JsonParser.parseString(input)
        } catch (error: RuntimeException) {
            throw IllegalArgumentException("Invalid task completion JSON", error)
        }
        require(root.isJsonObject) { "Expected a JSON object with taskId" }
        val taskIdElement = root.asJsonObject.get("taskId")
        require(taskIdElement != null && taskIdElement.isJsonPrimitive && taskIdElement.asJsonPrimitive.isString) {
            "taskId must be a string"
        }
        val taskId = taskIdElement.asString.trim()
        require(taskId.isNotEmpty() && taskId.length <= MAX_TASK_ID_CHARS) { "taskId is invalid" }

        val task = lifeManager.list(includeCompleted = true).firstOrNull { it.id == taskId }
            ?: throw IllegalArgumentException("Life Manager task not found")
        require(!task.completed) { "Life Manager task is already completed" }

        // Reaching this call requires the Shogun approval gate to consume the owner's one-time approval.
        val completed = lifeManager.complete(taskId, approvedByUser = true)
        val title = completed.title.replace(Regex("[\\r\\n\\t\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .take(MAX_TITLE_CHARS)
        return "Задача завершена: $title"
    }

    companion object {
        const val MAX_INPUT_CHARS = 512
        const val MAX_TASK_ID_CHARS = 128
        const val MAX_TITLE_CHARS = 300
    }
}
