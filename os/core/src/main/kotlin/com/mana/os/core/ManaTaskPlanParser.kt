package com.mana.os.core

data class ManaTaskPlanStep(
    val toolId: String,
    val input: String,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL
)

data class ManaTaskPlan(
    val objective: String,
    val steps: List<ManaTaskPlanStep>
)

/**
 * Strict, opt-in action-plan parser. Ordinary assistant prose is never interpreted as
 * executable input. Only one bounded MANA_PLAN_V1 block is accepted.
 */
object ManaTaskPlanParser {
    const val START = "<MANA_PLAN_V1>"
    const val END = "</MANA_PLAN_V1>"
    private const val MAX_BLOCK_CHARS = 16_000
    private const val MAX_STEPS = 8

    fun parse(response: String): ManaTaskPlan? = runCatching {
        val start = response.indexOf(START)
        if (start < 0) return null
        val bodyStart = start + START.length
        val end = response.indexOf(END, bodyStart)
        if (end < 0 || response.indexOf(START, bodyStart) >= 0) return null
        val body = response.substring(bodyStart, end)
        require(body.length <= MAX_BLOCK_CHARS)

        var objective: String? = null
        val steps = mutableListOf<ManaTaskPlanStep>()
        for (rawLine in body.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("objective:", ignoreCase = true) -> {
                    require(objective == null) { "Duplicate objective." }
                    objective = line.substringAfter(':').trim().also {
                        require(it.isNotBlank() && it.length <= 500)
                    }
                }
                line.startsWith("step:", ignoreCase = true) -> {
                    require(steps.size < MAX_STEPS) { "Too many MANA task steps." }
                    val parts = line.substringAfter(':').split('|', limit = 3).map(String::trim)
                    require(parts.size == 3) { "Each step must be: tool_id | SENSITIVITY | input." }
                    val toolId = parts[0]
                    require(toolId.matches(Regex("[a-z][a-z0-9_.-]{1,63}"))) { "Invalid tool id." }
                    val sensitivity = DataSensitivity.valueOf(parts[1].uppercase())
                    require(sensitivity != DataSensitivity.SECRET) { "Secret data cannot be routed through an automatic task plan." }
                    require(parts[2].length <= 4_000)
                    steps += ManaTaskPlanStep(toolId, parts[2], sensitivity)
                }
                else -> error("Unexpected line in MANA task plan.")
            }
        }
        require(!objective.isNullOrBlank() && steps.isNotEmpty())
        ManaTaskPlan(objective!!, steps)
    }.getOrNull()
}
