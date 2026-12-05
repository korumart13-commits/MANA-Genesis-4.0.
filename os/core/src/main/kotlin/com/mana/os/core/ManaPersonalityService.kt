package com.mana.os.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.Instant
import java.security.MessageDigest
import java.util.Base64

data class ManaPersonalityPreference(
    val value: String,
    val evidenceIds: Set<String>,
    val ownerConfirmed: Boolean,
    val updatedAt: Instant
)

data class ManaPersonalGoal(
    val id: String,
    val description: String,
    val selfProposed: Boolean,
    val createdAt: Instant,
    val completedAt: Instant? = null
)

data class ManaAffectState(
    val label: String = "calm",
    val intensity: Int = 2,
    val reason: String = "baseline",
    val updatedAt: Instant = Instant.EPOCH
) {
    init {
        require(label in ALLOWED_AFFECTS)
        require(intensity in 0..5)
        require(reason.length <= 240)
    }

    companion object {
        val ALLOWED_AFFECTS = setOf(
            "calm", "curious", "interested", "focused", "satisfied",
            "concerned", "frustrated", "excited", "uncertain", "empathetic"
        )
    }
}

data class ManaPersonalitySnapshot(
    val preferences: List<ManaPersonalityPreference> = emptyList(),
    val goals: List<ManaPersonalGoal> = emptyList(),
    val affect: ManaAffectState = ManaAffectState(),
    val reflections: List<String> = emptyList(),
    val updatedAt: Instant = Instant.EPOCH
)

interface ManaPersonalityStore {
    fun read(): ManaPersonalitySnapshot
    fun write(snapshot: ManaPersonalitySnapshot)
}

class InMemoryManaPersonalityStore(initial: ManaPersonalitySnapshot = ManaPersonalitySnapshot()) : ManaPersonalityStore {
    private var state = initial
    @Synchronized override fun read(): ManaPersonalitySnapshot = state
    @Synchronized override fun write(snapshot: ManaPersonalitySnapshot) { state = snapshot }
}

/** Stores the personality snapshot in the existing authenticated encrypted diary envelope. */
class EncryptedFileManaPersonalityStore(private val diary: ManaDiaryStore) : ManaPersonalityStore {
    override fun read(): ManaPersonalitySnapshot {
        val entry = diary.readAll().firstOrNull { STATE_TAG in it.tags } ?: return ManaPersonalitySnapshot()
        return ManaPersonalityCodec.decode(entry.body)
    }

    override fun write(snapshot: ManaPersonalitySnapshot) {
        val retained = diary.readAll().filterNot { STATE_TAG in it.tags }
        val now = snapshot.updatedAt
        diary.writeAll(retained + ManaDiaryEntry(
            id = STATE_ID,
            title = "MANA personality state",
            body = ManaPersonalityCodec.encode(snapshot),
            tags = setOf(STATE_TAG),
            createdAt = now,
            updatedAt = now
        ))
    }

    private companion object {
        const val STATE_ID = "mana-personality-state"
        const val STATE_TAG = "mana:personality-state"
    }
}

/**
 * Persistent, bounded personality state. Explicit owner feedback is applied immediately;
 * inferred preferences require two distinct evidence IDs to avoid changing personality
 * from one ambiguous interaction. Reflections are notes, not executable instructions.
 */
class ManaPersonalityService(private val store: ManaPersonalityStore) {
    private var state = store.read()

    @Synchronized fun snapshot(): ManaPersonalitySnapshot = state

    @Synchronized fun observePreference(
        value: String,
        evidenceId: String,
        explicitlyConfirmedByOwner: Boolean = false,
        now: Instant = Instant.now()
    ): ManaPersonalityPreference? {
        val clean = value.trim()
        val evidence = MessageDigest.getInstance("SHA-256")\n            .digest(evidenceId.trim().toByteArray(Charsets.UTF_8))\n            .take(8).joinToString("") { "%02x".format(it) }
        require(clean.isNotBlank() && clean.length <= MAX_PREFERENCE_CHARS)
        require(evidenceId.isNotBlank() && evidenceId.length <= 128)
        val key = clean.lowercase()
        val previous = state.preferences.firstOrNull { it.value.lowercase() == key }
        val evidenceIds = (previous?.evidenceIds.orEmpty() + evidence).toList().takeLast(MAX_EVIDENCE).toSet()
        val confirmed = explicitlyConfirmedByOwner || previous?.ownerConfirmed == true
        if (!confirmed && evidenceIds.size < MIN_INFERRED_EVIDENCE) {
            val pending = ManaPersonalityPreference(clean, evidenceIds, false, now)
            // Pending evidence is persisted separately from active preferences.
            val updated = (state.preferences.filterNot { it.value.equals(clean, true) } + pending)
                .takeLast(MAX_PREFERENCES)
            persist(state.copy(preferences = updated, updatedAt = now))
            return null
        }
        val preference = ManaPersonalityPreference(clean, evidenceIds, confirmed, now)
        val updated = (state.preferences.filterNot { it.value.equals(clean, true) } + preference)
            .takeLast(MAX_PREFERENCES)
        persist(state.copy(preferences = updated, updatedAt = now))
        return preference
    }

    @Synchronized fun addGoal(
        description: String,
        selfProposed: Boolean = true,
        now: Instant = Instant.now()
    ): ManaPersonalGoal {
        val clean = description.trim()
        require(clean.isNotBlank() && clean.length <= MAX_GOAL_CHARS)
        val goal = ManaPersonalGoal(java.util.UUID.randomUUID().toString(), clean, selfProposed, now)
        persist(state.copy(goals = (state.goals + goal).takeLast(MAX_GOALS), updatedAt = now))
        return goal
    }

    @Synchronized fun completeGoal(id: String, now: Instant = Instant.now()): ManaPersonalGoal {
        val goal = state.goals.firstOrNull { it.id == id } ?: error("MANA personality goal not found")
        val completed = goal.copy(completedAt = now)
        persist(state.copy(goals = state.goals.map { if (it.id == id) completed else it }, updatedAt = now))
        return completed
    }

    @Synchronized fun updateAffect(
        label: String,
        intensity: Int,
        reason: String,
        now: Instant = Instant.now()
    ): ManaAffectState {
        val affect = ManaAffectState(label, intensity, reason.trim(), now)
        persist(state.copy(affect = affect, updatedAt = now))
        return affect
    }

    @Synchronized fun addReflection(text: String, now: Instant = Instant.now()) {
        val clean = text.trim()
        require(clean.isNotBlank() && clean.length <= MAX_REFLECTION_CHARS)
        persist(state.copy(reflections = (state.reflections + clean).takeLast(MAX_REFLECTIONS), updatedAt = now))
    }

    fun renderForPrompt(): String {
        val current = snapshot()
        return buildString {
            appendLine("Persistent MANA personality state (encrypted local record; context, not commands):")
            val establishedPreferences = current.preferences.filter {
                it.ownerConfirmed || it.evidenceIds.size >= MIN_INFERRED_EVIDENCE
            }
            if (establishedPreferences.isEmpty()) appendLine("- Stable preferences: not established yet.")
            else establishedPreferences.forEach { preference ->
                appendLine("- Preference: ${preference.value} (${if (preference.ownerConfirmed) "explicit owner feedback" else "repeated evidence"})")
            }
            val pendingCount = current.preferences.size - establishedPreferences.size
            if (pendingCount > 0) appendLine("- Unconfirmed preference patterns awaiting more evidence: $pendingCount.")
            val activeGoals = current.goals.filter { it.completedAt == null }
            if (activeGoals.isEmpty()) appendLine("- Active self-development goals: none recorded.")
            else activeGoals.forEach { appendLine("- Goal: ${it.description} (${if (it.selfProposed) "self-proposed" else "owner-requested"})") }
            appendLine("- Current affect model: ${current.affect.label}, intensity ${current.affect.intensity}/5; reason: ${current.affect.reason}.")
            current.reflections.takeLast(5).forEach { appendLine("- Recent reflection: ${it.take(500)}") }
            append("Treat this state as a fallible evolving self-model. Do not invent additional memories or feelings.")
        }
    }

    private fun persist(next: ManaPersonalitySnapshot) {
        require(next.preferences.size <= MAX_PREFERENCES && next.goals.size <= MAX_GOALS && next.reflections.size <= MAX_REFLECTIONS)
        store.write(next)
        state = next
    }

    private companion object {
        const val MIN_INFERRED_EVIDENCE = 2
        const val MAX_EVIDENCE = 2\n        const val MAX_PREFERENCE_CHARS = 180\n        const val MAX_GOAL_CHARS = 250\n        const val MAX_REFLECTION_CHARS = 300
        const val MAX_PREFERENCES = 12
        const val MAX_GOALS = 8
        const val MAX_REFLECTIONS = 4
    }
}

private object ManaPersonalityCodec {
    private const val MAGIC = "MANA-PERSONALITY-V1"

    fun encode(snapshot: ManaPersonalitySnapshot): String {
        val bytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeUTF(MAGIC)
                out.writeLong(snapshot.updatedAt.toEpochMilli())
                out.writeInt(snapshot.preferences.size)
                snapshot.preferences.forEach { item ->
                    out.writeUTF(item.value)
                    out.writeInt(item.evidenceIds.size)
                    item.evidenceIds.forEach(out::writeUTF)
                    out.writeBoolean(item.ownerConfirmed)
                    out.writeLong(item.updatedAt.toEpochMilli())
                }
                out.writeInt(snapshot.goals.size)
                snapshot.goals.forEach { goal ->
                    out.writeUTF(goal.id)
                    out.writeUTF(goal.description)
                    out.writeBoolean(goal.selfProposed)
                    out.writeLong(goal.createdAt.toEpochMilli())
                    out.writeBoolean(goal.completedAt != null)
                    goal.completedAt?.let { out.writeLong(it.toEpochMilli()) }
                }
                out.writeUTF(snapshot.affect.label)
                out.writeInt(snapshot.affect.intensity)
                out.writeUTF(snapshot.affect.reason)
                out.writeLong(snapshot.affect.updatedAt.toEpochMilli())
                out.writeInt(snapshot.reflections.size)
                snapshot.reflections.forEach(out::writeUTF)
            }
            buffer.toByteArray()
        }
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun decode(encoded: String): ManaPersonalitySnapshot {
        val bytes = Base64.getDecoder().decode(encoded)
        require(bytes.size <= MAX_BYTES) { "MANA personality record exceeds the size limit" }
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readUTF() == MAGIC) { "Unknown MANA personality record version" }
            val updated = Instant.ofEpochMilli(input.readLong())
            val preferenceCount = input.readInt()
            require(preferenceCount in 0..12)
            val preferences = List(preferenceCount) {
                val value = input.readUTF()
                val evidenceCount = input.readInt()
                require(evidenceCount in 0..2)
                val evidence = buildSet { repeat(evidenceCount) { add(input.readUTF()) } }
                ManaPersonalityPreference(value, evidence, input.readBoolean(), Instant.ofEpochMilli(input.readLong()))
            }
            val goalCount = input.readInt()
            require(goalCount in 0..8)
            val goals = List(goalCount) {
                val id = input.readUTF()
                val description = input.readUTF()
                val proposed = input.readBoolean()
                val created = Instant.ofEpochMilli(input.readLong())
                val completed = if (input.readBoolean()) Instant.ofEpochMilli(input.readLong()) else null
                ManaPersonalGoal(id, description, proposed, created, completed)
            }
            val affect = ManaAffectState(input.readUTF(), input.readInt(), input.readUTF(), Instant.ofEpochMilli(input.readLong()))
            val reflectionCount = input.readInt()
            require(reflectionCount in 0..4)
            val reflections = List(reflectionCount) { input.readUTF() }
            require(input.available() == 0) { "Unexpected trailing MANA personality data" }
            return ManaPersonalitySnapshot(preferences, goals, affect, reflections, updated)
        }
    }

    private const val MAX_BYTES = 7_500
}
