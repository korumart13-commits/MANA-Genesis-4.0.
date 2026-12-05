package com.mana.os.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.Instant
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

data class ManaSkillStep(
    val toolId: String,
    val inputTemplate: String,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL
) {
    init {
        require(toolId.matches(Regex("[a-z][a-z0-9_.-]{1,63}"))) { "Invalid Hydra tool id." }
        require(inputTemplate.isNotBlank() && inputTemplate.length <= 4_000) { "Skill input template is empty or too long." }
        require(sensitivity != DataSensitivity.SECRET) { "Secret data cannot be stored in a reusable skill." }
        require(!ManaSkillValidation.containsSecret(inputTemplate)) { "Secrets and API credentials cannot be stored in a reusable skill." }
        ManaSkillValidation.validatePlaceholders(inputTemplate)
    }
}

data class ManaSkillDraft(
    val id: String,
    val title: String,
    val description: String,
    val triggerPhrases: List<String>,
    val steps: List<ManaSkillStep>
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,63}"))) { "Invalid skill id." }
        require(title.isNotBlank() && title.length <= 160)
        require(description.isNotBlank() && description.length <= 2_000)
        require(triggerPhrases.isNotEmpty() && triggerPhrases.size <= 16)
        require(triggerPhrases.all { it.isNotBlank() && it.length <= 120 })
        require(steps.isNotEmpty() && steps.size <= 24)
    }
}

data class ManaSkill(
    val id: String,
    val title: String,
    val description: String,
    val triggerPhrases: List<String>,
    val steps: List<ManaSkillStep>,
    val version: Int,
    val successCount: Int,
    val failureCount: Int,
    val consecutiveFailures: Int,
    val enabled: Boolean,
    val createdAt: Instant,
    val lastValidatedAt: Instant,
    val lastExecutedAt: Instant? = null
) {
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(version >= 1 && successCount >= 0 && failureCount >= 0 && consecutiveFailures >= 0)
    }
}

data class ManaSkillObservation(
    val fingerprint: String,
    val taskId: String,
    val objective: String,
    val steps: List<ManaSkillStep>,
    val observedAt: Instant
) {
    init {
        require(fingerprint.matches(Regex("[a-f0-9]{20}")))
        require(taskId.isNotBlank() && taskId.length <= 160)
        require(objective.isNotBlank() && objective.length <= 500)
        require(steps.isNotEmpty() && steps.size <= 8)
    }

    fun asVerifiedReport(): ShogunTaskReport = ShogunTaskReport(
        taskId = taskId,
        results = steps.map { ManaHydraResult(it.toolId, "Previously verified successful execution", observedAt) },
        completed = true
    )
}

interface ManaSkillStore {
    fun readAll(): List<ManaSkill>
    fun writeAll(skills: List<ManaSkill>)
    fun readObservations(): List<ManaSkillObservation> = emptyList()
    fun writeObservations(observations: List<ManaSkillObservation>) = Unit
}

class InMemoryManaSkillStore(initial: List<ManaSkill> = emptyList()) : ManaSkillStore {
    private var values = initial.toList()
    private var observations = emptyList<ManaSkillObservation>()
    @Synchronized override fun readAll(): List<ManaSkill> = values.toList()
    @Synchronized override fun writeAll(skills: List<ManaSkill>) { values = skills.toList() }
    @Synchronized override fun readObservations(): List<ManaSkillObservation> = observations.toList()
    @Synchronized override fun writeObservations(observations: List<ManaSkillObservation>) {
        this.observations = observations.takeLast(MAX_OBSERVATIONS)
    }

    private companion object { const val MAX_OBSERVATIONS = 64 }
}

/**
 * Persists reusable MANA skills inside the authenticated encrypted diary envelope.
 * Skills are data-only workflows: no generated source, shell, Python or bytecode is executed.
 */
class EncryptedFileManaSkillStore(private val diaryStore: ManaDiaryStore) : ManaSkillStore {
    override fun readAll(): List<ManaSkill> = diaryStore.readAll()
        .filter { SKILL_TAG in it.tags }
        .map { entry -> ManaSkillCodec.decode(entry.body, entry.id, entry.title, entry.createdAt) }

    override fun writeAll(skills: List<ManaSkill>) {
        val retained = diaryStore.readAll().filterNot { SKILL_TAG in it.tags }
        val skillEntries = skills.map { skill ->
            ManaDiaryEntry(
                id = skill.id,
                title = skill.title,
                body = ManaSkillCodec.encode(skill),
                tags = setOf(SKILL_TAG, "version:${skill.version}"),
                createdAt = skill.createdAt,
                updatedAt = skill.lastExecutedAt ?: skill.lastValidatedAt
            )
        }
        diaryStore.writeAll(retained + skillEntries)
    }

    override fun readObservations(): List<ManaSkillObservation> = diaryStore.readAll()
        .filter { OBSERVATION_TAG in it.tags }
        .map { entry -> ManaSkillObservationCodec.decode(entry.body) }

    override fun writeObservations(observations: List<ManaSkillObservation>) {
        val retained = diaryStore.readAll().filterNot { OBSERVATION_TAG in it.tags }
        val entries = observations.takeLast(MAX_OBSERVATIONS).map { observation ->
            ManaDiaryEntry(
                id = "mana-observation-${observation.fingerprint}",
                title = "MANA verified learning observation",
                body = ManaSkillObservationCodec.encode(observation),
                tags = setOf(OBSERVATION_TAG),
                createdAt = observation.observedAt,
                updatedAt = observation.observedAt
            )
        }
        diaryStore.writeAll(retained + entries)
    }

    private companion object {
        const val SKILL_TAG = "mana:verified-skill"
        const val OBSERVATION_TAG = "mana:skill-observation"
        const val MAX_OBSERVATIONS = 64
    }
}

data class ManaSkillEvidence(
    val discoveryRun: ShogunTaskReport,
    val validationRun: ShogunTaskReport
)

/**
 * Learns only from two completed, matching Hydra traces: an initial discovery run and
 * a separate verification run. Replays always go through Shogun/Hydra, so current
 * permission grants are rechecked for every tool invocation.
 */
class ManaSkillEvolutionEngine(
    private val store: ManaSkillStore,
    private val shogun: ManaShogun,
    private val hydra: ManaHydraRegistry,
    private val maxConsecutiveFailures: Int = 3
) {
    private val skills = store.readAll().associateByTo(linkedMapOf()) { it.id }
    private val observations = store.readObservations()
        .takeLast(MAX_OBSERVATIONS)
        .associateByTo(linkedMapOf()) { it.fingerprint }

    init {
        require(maxConsecutiveFailures in 1..10)
    }

    @Synchronized
    fun learn(draft: ManaSkillDraft, evidence: ManaSkillEvidence, now: Instant = Instant.now()): ManaSkill {
        val expectedTools = draft.steps.map { it.toolId }
        require(evidence.discoveryRun.taskId.isNotBlank())
        require(evidence.validationRun.taskId.isNotBlank())
        require(evidence.discoveryRun.taskId != evidence.validationRun.taskId) {
            "A skill needs a separate verification run, not a duplicate report."
        }
        validateSuccessfulTrace(evidence.discoveryRun, expectedTools, "discovery")
        validateSuccessfulTrace(evidence.validationRun, expectedTools, "verification")

        val registered = hydra.registeredTools().toSet()
        require(expectedTools.all { it in registered }) { "Skill references an unregistered Hydra tool." }

        val previous = skills[draft.id]
        val skill = ManaSkill(
            id = draft.id,
            title = draft.title.trim(),
            description = draft.description.trim(),
            triggerPhrases = draft.triggerPhrases.map { it.trim() }.distinct(),
            steps = draft.steps,
            version = (previous?.version ?: 0) + 1,
            successCount = previous?.successCount ?: 0,
            failureCount = previous?.failureCount ?: 0,
            consecutiveFailures = 0,
            enabled = true,
            createdAt = previous?.createdAt ?: now,
            lastValidatedAt = now,
            lastExecutedAt = previous?.lastExecutedAt
        )
        skills[draft.id] = skill
        persist()
        return skill
    }

    /**
     * Learns from two distinct successful plans with the same objective and tool sequence.
     * Pending evidence is encrypted alongside skills, so learning can continue after restart.
     */
    @Synchronized
    fun observeSuccessfulPlan(
        plan: ManaTaskPlan,
        report: ShogunTaskReport,
        now: Instant = Instant.now()
    ): ManaSkill? {
        if (!report.completed || report.failure != null) return null
        if (report.results.map { it.toolId } != plan.steps.map { it.toolId }) return null

        val canonical = buildString {
            append(plan.objective.trim().lowercase())
            plan.steps.forEach { step ->
                append('|').append(step.toolId).append('|').append(step.sensitivity.name)
            }
        }
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .take(10)
            .joinToString("") { "%02x".format(it) }
        val safeSteps = runCatching {
            plan.steps.map { ManaSkillStep(it.toolId, it.input, it.sensitivity) }
        }.getOrNull() ?: return null
        val current = ManaSkillObservation(
            fingerprint = fingerprint,
            taskId = report.taskId,
            objective = plan.objective.trim(),
            steps = safeSteps,
            observedAt = now
        )
        val previous = observations.remove(fingerprint)
        if (previous == null || previous.taskId == report.taskId) {
            observations[fingerprint] = current
            persistObservations()
            return null
        }

        val reusableTemplate = ManaSkillTemplateGeneralizer.generalize(previous.steps, current.steps)
        if (reusableTemplate == null) {
            observations[fingerprint] = current
            persistObservations()
            return null
        }

        val skillId = "auto_$fingerprint"
        val existing = skills[skillId]
        if (existing != null && existing.steps == reusableTemplate) {
            observations[fingerprint] = current
            persistObservations()
            return null
        }

        val title = current.objective.take(160).ifBlank { "Repeated MANA workflow" }
        val learned = runCatching {
            learn(
                ManaSkillDraft(
                    id = skillId,
                    title = title,
                    description = current.objective.take(2_000).ifBlank { title },
                    triggerPhrases = listOf(title.take(120)),
                    steps = reusableTemplate
                ),
                ManaSkillEvidence(previous.asVerifiedReport(), report),
                now
            )
        }.getOrNull()
        observations[fingerprint] = current
        persistObservations()
        return learned
    }

    @Synchronized
    fun find(query: String, limit: Int = 5): List<ManaSkill> {
        require(limit in 1..20)
        val terms = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        if (terms.isEmpty()) return emptyList()
        return skills.values.filter { it.enabled }
            .map { skill ->
                val searchable = (listOf(skill.title, skill.description) + skill.triggerPhrases)
                    .joinToString(" ").lowercase()
                val score = terms.count { term -> searchable.contains(term) }
                skill to score
            }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<ManaSkill, Int>> { it.second }
                .thenByDescending { it.first.successCount }
                .thenByDescending { it.first.lastValidatedAt })
            .take(limit)
            .map { it.first }
    }

    @Synchronized
    fun all(): List<ManaSkill> = skills.values.sortedBy { it.title.lowercase() }

    @Synchronized
    fun disable(skillId: String): ManaSkill {
        val skill = skills[skillId] ?: error("Unknown MANA skill: $skillId")
        val updated = skill.copy(enabled = false)
        skills[skillId] = updated
        persist()
        return updated
    }

    @Synchronized
    fun execute(
        skillId: String,
        principal: String,
        variables: Map<String, String> = emptyMap(),
        now: Instant = Instant.now()
    ): ShogunTaskReport {
        require(principal.isNotBlank())
        val skill = skills[skillId] ?: error("Unknown MANA skill: $skillId")
        check(skill.enabled) { "MANA skill is disabled after validation or repeated execution failures." }
        val calls = skill.steps.map { step ->
            ManaHydraCall(
                toolId = step.toolId,
                principal = principal,
                input = expandTemplate(step.inputTemplate, variables),
                sensitivity = step.sensitivity
            )
        }
        val report = shogun.execute(
            ShogunTask(
                id = "skill-${skill.id}-${UUID.randomUUID()}",
                objective = skill.description,
                calls = calls
            )
        )
        val updated = if (report.completed) {
            skill.copy(
                successCount = skill.successCount + 1,
                consecutiveFailures = 0,
                lastExecutedAt = now
            )
        } else {
            val consecutive = skill.consecutiveFailures + 1
            skill.copy(
                failureCount = skill.failureCount + 1,
                consecutiveFailures = consecutive,
                enabled = consecutive < maxConsecutiveFailures,
                lastExecutedAt = now
            )
        }
        skills[skillId] = updated
        persist()
        return report
    }

    private fun validateSuccessfulTrace(report: ShogunTaskReport, expectedTools: List<String>, phase: String) {
        require(report.completed && report.failure == null) { "Skill $phase run did not complete successfully." }
        require(report.results.map { it.toolId } == expectedTools) {
            "Skill $phase run does not match the proposed tool sequence."
        }
    }

    private fun expandTemplate(template: String, variables: Map<String, String>): String {
        variables.forEach { (name, value) ->
            require(name.matches(Regex("[a-z][a-z0-9_]{0,31}"))) { "Invalid skill variable name." }
            require(value.length <= 4_000) { "Skill variable exceeds the safe input limit." }
        }
        val expanded = ManaSkillValidation.PLACEHOLDER.replace(template) { match ->
            val name = match.groupValues[1]
            variables[name] ?: error("Missing MANA skill input: $name")
        }
        require(!ManaSkillValidation.PLACEHOLDER.containsMatchIn(expanded)) { "Unresolved MANA skill input placeholder." }
        require(expanded.length <= 8_000) { "Expanded skill input exceeds the safe limit." }
        require(!ManaSkillValidation.containsSecret(expanded)) { "A reusable skill cannot submit stored credentials." }
        return expanded
    }

    private fun persist() = store.writeAll(skills.values.toList())

    private fun persistObservations() {
        while (observations.size > MAX_OBSERVATIONS) {
            observations.remove(observations.keys.first())
        }
        store.writeObservations(observations.values.toList())
    }

    private companion object {
        const val MAX_OBSERVATIONS = 64
    }
}

/**
 * Derives a reusable input template from two independently successful executions.
 * It only abstracts bounded input values while preserving stable surrounding text.
 * Completely unrelated free-form inputs are rejected rather than guessed.
 */
internal object ManaSkillTemplateGeneralizer {
    private val SIMPLE_VALUE = Regex("""[\p{L}\p{N}_.:-]{1,80}""")

    fun generalize(first: List<ManaSkillStep>, second: List<ManaSkillStep>): List<ManaSkillStep>? {
        if (first.isEmpty() || first.size != second.size) return null
        return first.zip(second).mapIndexed { index, (left, right) ->
            if (left.toolId != right.toolId || left.sensitivity != right.sensitivity) return null
            val template = if (left.inputTemplate == right.inputTemplate) {
                left.inputTemplate
            } else {
                val a = left.inputTemplate
                val b = right.inputTemplate
                var prefix = 0
                while (prefix < minOf(a.length, b.length) && a[prefix] == b[prefix]) prefix++
                var suffix = 0
                while (
                    suffix < a.length - prefix &&
                    suffix < b.length - prefix &&
                    a[a.length - suffix - 1] == b[b.length - suffix - 1]
                ) suffix++
                val aValue = a.substring(prefix, a.length - suffix)
                val bValue = b.substring(prefix, b.length - suffix)
                val variable = "{{input_${index + 1}}}"
                when {
                    aValue.isNotEmpty() && bValue.isNotEmpty() && prefix + suffix >= 4 ->
                        a.substring(0, prefix) + variable + if (suffix > 0) a.takeLast(suffix) else ""
                    SIMPLE_VALUE.matches(a) && SIMPLE_VALUE.matches(b) -> variable
                    else -> return null
                }
            }
            runCatching { ManaSkillStep(left.toolId, template, left.sensitivity) }.getOrNull()
                ?: return null
        }
    }
}

private object ManaSkillValidation {
    val PLACEHOLDER = Regex("""\{\{([a-z][a-z0-9_]{0,31})\}\}""")
    private val SECRET = Regex(
        """(?i)(?:api[_-]?key|password|access[_-]?token|refresh[_-]?token|private[_-]?key)\s*[:=]\s*[^\s]+|sk-[A-Za-z0-9]{16,}"""
    )

    fun validatePlaceholders(value: String) {
        val withoutValid = PLACEHOLDER.replace(value, "")
        require(!withoutValid.contains("{{") && !withoutValid.contains("}}")) {
            "Skill placeholders must use the {{lowercase_name}} format."
        }
    }

    fun containsSecret(value: String): Boolean = SECRET.containsMatchIn(value)
}

private object ManaSkillCodec {
    private const val MAGIC = "MANA-SKILL-V1"
    private const val MAX_TRIGGERS = 16
    private const val MAX_STEPS = 24

    fun encode(skill: ManaSkill): String {
        val bytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { output ->
                output.writeUTF(MAGIC)
                output.writeUTF(skill.description)
                output.writeInt(skill.triggerPhrases.size)
                skill.triggerPhrases.forEach(output::writeUTF)
                output.writeInt(skill.steps.size)
                skill.steps.forEach { step ->
                    output.writeUTF(step.toolId)
                    output.writeUTF(step.inputTemplate)
                    output.writeUTF(step.sensitivity.name)
                }
                output.writeInt(skill.version)
                output.writeInt(skill.successCount)
                output.writeInt(skill.failureCount)
                output.writeInt(skill.consecutiveFailures)
                output.writeBoolean(skill.enabled)
                output.writeLong(skill.lastValidatedAt.toEpochMilli())
                output.writeBoolean(skill.lastExecutedAt != null)
                skill.lastExecutedAt?.let { output.writeLong(it.toEpochMilli()) }
            }
            buffer.toByteArray()
        }
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun decode(encoded: String, id: String, title: String, createdAt: Instant): ManaSkill {
        val bytes = Base64.getDecoder().decode(encoded)
        require(bytes.size <= MAX_ENCODED_BYTES) { "Stored MANA skill exceeds the safe size limit." }
        return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readUTF() == MAGIC) { "Unknown MANA skill format." }
            val description = input.readUTF()
            val triggerCount = input.readInt().also { require(it in 1..MAX_TRIGGERS) }
            val triggers = List(triggerCount) { input.readUTF() }
            val stepCount = input.readInt().also { require(it in 1..MAX_STEPS) }
            val steps = List(stepCount) {
                ManaSkillStep(
                    toolId = input.readUTF(),
                    inputTemplate = input.readUTF(),
                    sensitivity = DataSensitivity.valueOf(input.readUTF())
                )
            }
            val version = input.readInt()
            val successes = input.readInt()
            val failures = input.readInt()
            val consecutive = input.readInt()
            val enabled = input.readBoolean()
            val validatedAt = Instant.ofEpochMilli(input.readLong())
            val executedAt = if (input.readBoolean()) Instant.ofEpochMilli(input.readLong()) else null
            require(input.available() == 0) { "Unexpected data after MANA skill record." }
            ManaSkill(
                id = id,
                title = title,
                description = description,
                triggerPhrases = triggers,
                steps = steps,
                version = version,
                successCount = successes,
                failureCount = failures,
                consecutiveFailures = consecutive,
                enabled = enabled,
                createdAt = createdAt,
                lastValidatedAt = validatedAt,
                lastExecutedAt = executedAt
            )
        }
    }

    private const val MAX_ENCODED_BYTES = 128 * 1024
}

/** Compact codec for encrypted, pending evidence used across app restarts. */
private object ManaSkillObservationCodec {
    private const val MAGIC = "MANA-OBSERVATION-V1"
    private const val MAX_BYTES = 48 * 1024

    fun encode(observation: ManaSkillObservation): String {
        val bytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { output ->
                output.writeUTF(MAGIC)
                output.writeUTF(observation.fingerprint)
                output.writeUTF(observation.taskId)
                output.writeUTF(observation.objective)
                output.writeLong(observation.observedAt.toEpochMilli())
                output.writeInt(observation.steps.size)
                observation.steps.forEach { step ->
                    output.writeUTF(step.toolId)
                    output.writeUTF(step.inputTemplate)
                    output.writeUTF(step.sensitivity.name)
                }
            }
            buffer.toByteArray()
        }
        require(bytes.size <= MAX_BYTES) { "MANA learning observation exceeds the safe size limit." }
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun decode(encoded: String): ManaSkillObservation {
        val bytes = Base64.getDecoder().decode(encoded)
        require(bytes.size <= MAX_BYTES) { "Stored MANA learning observation exceeds the safe size limit." }
        return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readUTF() == MAGIC) { "Unknown MANA learning observation format." }
            val fingerprint = input.readUTF()
            val taskId = input.readUTF()
            val objective = input.readUTF()
            val observedAt = Instant.ofEpochMilli(input.readLong())
            val stepCount = input.readInt().also { require(it in 1..8) }
            val steps = List(stepCount) {
                ManaSkillStep(
                    toolId = input.readUTF(),
                    inputTemplate = input.readUTF(),
                    sensitivity = DataSensitivity.valueOf(input.readUTF())
                )
            }
            require(input.available() == 0) { "Unexpected data after MANA learning observation." }
            ManaSkillObservation(fingerprint, taskId, objective, steps, observedAt)
        }
    }
}

