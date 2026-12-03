package com.mana.launcher

import com.google.gson.JsonParser
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import java.time.Instant

/**
 * Edits one pending Life Manager task using only fields shown in the owner-reviewed plan.
 * The Shogun plan displays the exact JSON input before its one-time approval is consumed.
 */
internal class ManaLifeTaskUpdateHydraTool(
    private val lifeManager: ManaLifeManagerService
) : ManaHydraTool {
    override val id: String = "life.tasks.update"
    override val capability = SecurityCapability("owner", "life.tasks.write", SecurityAction.WRITE)
    override val parallelSafe: Boolean = false

    override fun execute(input: String): String {
        require(input.length <= MAX_INPUT_CHARS) { "life.tasks.update input is too long" }
        val root = try {
            JsonParser.parseString(input)
        } catch (error: RuntimeException) {
            throw IllegalArgumentException("Invalid task update JSON", error)
        }
        require(root.isJsonObject) { "Expected a JSON object with taskId and update fields" }
        val obj = root.asJsonObject
        require(obj.entrySet().all { it.key in ALLOWED_FIELDS }) { "Only taskId, title and dueAt are accepted" }

        val idElement = obj.get("taskId")
        require(idElement != null && idElement.isJsonPrimitive && idElement.asJsonPrimitive.isString) {
            "taskId must be a string"
        }
        val taskId = idElement.asString.trim()
        require(taskId.isNotEmpty() && taskId.length <= MAX_TASK_ID_CHARS) { "taskId is invalid" }

        val title = if (obj.has("title")) {
            val element = obj.get("title")
            require(element.isJsonPrimitive && element.asJsonPrimitive.isString) { "title must be a string" }
            element.asString.trim().also {
                require(it.isNotEmpty() && it.length <= MAX_TITLE_CHARS) { "title is invalid" }
            }
        } else null

        val updateDueAt = obj.has("dueAt")
        val dueAt = if (!updateDueAt || obj.get("dueAt").isJsonNull) {
            null
        } else {
            val element = obj.get("dueAt")
            require(element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                "dueAt must be an ISO-8601 string or null"
            }
            try {
                Instant.parse(element.asString).also { it.toEpochMilli() }
            } catch (error: RuntimeException) {
                throw IllegalArgumentException("dueAt must be a valid ISO-8601 instant", error)
            }
        }
        require(title != null || updateDueAt) { "At least one of title or dueAt must be supplied" }

        val before = lifeManager.list(includeCompleted = true).firstOrNull { it.id == taskId }
            ?: throw IllegalArgumentException("Life Manager task not found")
        require(!before.completed) { "Completed tasks cannot be edited" }

        // This is reached only after Shogun consumes the exact one-time owner approval.
        val updated = lifeManager.update(
            id = taskId,
            title = title,
            dueAt = dueAt,
            updateDueAt = updateDueAt,
            approvedByUser = true
        )
        val oldTitle = before.title.take(MAX_TITLE_CHARS)
        val newTitle = updated.title.take(MAX_TITLE_CHARS)
        val oldDue = before.dueAt?.toString() ?: "не задан"
        val newDue = updated.dueAt?.toString() ?: "не задан"
        return buildString {
            append("Задача обновлена: ").append(updated.id)
            if (title != null) append("; название: «").append(oldTitle).append("» → «").append(newTitle).append("»")
            if (updateDueAt) append("; срок: ").append(oldDue).append(" → ").append(newDue)
        }
    }

    companion object {
        const val MAX_INPUT_CHARS = 1024
        const val MAX_TASK_ID_CHARS = 128
        const val MAX_TITLE_CHARS = 300
        val ALLOWED_FIELDS = setOf("taskId", "title", "dueAt")
    }
}
