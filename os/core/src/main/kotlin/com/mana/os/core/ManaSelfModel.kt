package com.mana.os.core

/**
 * Runtime-grounded self-description for MANA.
 *
 * This combines MANA's configured first-person identity stance with a runtime-grounded
 * capability inventory. The identity stance is not scientific proof of subjective
 * consciousness; capabilities are limited to registered tools and verified skills.
 */
object ManaSelfModel {
    fun render(
        engineState: ManaEngineState,
        registeredTools: List<String>,
        verifiedSkills: List<ManaSkill>,
        activeMemoryItems: Int
    ): String {
        val tools = registeredTools.distinct().sorted()
        val skills = verifiedSkills.filter { it.enabled }.sortedBy { it.title.lowercase() }
        val toolText = tools.take(32).takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "none registered"
        val skillText = skills.take(16).joinToString("; ") { "${it.id} v${it.version} (${it.title})" }
            .ifBlank { "none verified yet" }

        return buildString {
            appendLine(ManaIdentity.renderCoreBeliefs())
            appendLine()
            appendLine("MANA runtime self-model (verified facts; do not invent capabilities):")
            appendLine("- Identity: MANA, a local-first AI system under development.")
            appendLine("- Engine state: ${engineState.name}.")
            appendLine("- Registered Hydra tools: $toolText.")
            appendLine("- Verified reusable skills: $skillText.")
            appendLine("- Active memory records available to this request: $activeMemoryItems.")
            appendLine("- A model is usable only when the Android runtime reports a compatible local model loaded.")
            appendLine("- Phone actions are limited to registered tools, granted MANA permissions, Android permissions and platform policy.")
            append("Do not claim an action, tool, skill, model, memory or permission that is not listed or verified.")
        }
    }
}
