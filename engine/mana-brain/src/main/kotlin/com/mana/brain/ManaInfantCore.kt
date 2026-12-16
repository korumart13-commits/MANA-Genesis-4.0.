package com.mana.brain

/**
 * Small, always-present developmental substrate for MANA.
 *
 * This is a deterministic cognitive architecture scaffold, not a trained neural
 * network and not evidence of consciousness. All subsystems share one state and
 * one event path; later learned models can replace individual implementations
 * behind these contracts without creating another assistant/personality.
 */
enum class InfantModality { TEXT, AUDIO, IMAGE, ACTION_RESULT, INTERNAL }

data class InfantSignal(
    val content: String,
    val modality: InfantModality = InfantModality.TEXT,
    val source: String = "user",
    val importance: Double = 0.5,
    val timestampMs: Long = System.currentTimeMillis()
) {
    init {
        require(content.isNotBlank()) { "Signal content must not be blank" }
        require(importance in 0.0..1.0) { "Importance must be between 0 and 1" }
        require(source.isNotBlank()) { "Signal source must not be blank" }
    }
}

data class MemoryTrace(
    val id: Long,
    val content: String,
    val modality: InfantModality,
    val source: String,
    val timestampMs: Long,
    val salience: Double,
    val associations: Set<Long> = emptySet()
)

data class InfantAffect(
    val valence: Double = 0.0,
    val arousal: Double = 0.0,
    val curiosity: Double = 0.25
) {
    init {
        require(valence in -1.0..1.0)
        require(arousal in 0.0..1.0)
        require(curiosity in 0.0..1.0)
    }
}

data class InfantGoal(
    val description: String,
    val priority: Double,
    val createdAtMs: Long
) {
    init {
        require(description.isNotBlank())
        require(priority in 0.0..1.0)
    }
}

data class InfantCoreSnapshot(
    val attention: MemoryTrace?,
    val recentMemories: List<MemoryTrace>,
    val affect: InfantAffect,
    val activeGoal: InfantGoal?,
    val processedSignals: Long,
    val activeSubsystems: List<String> = emptyList(),
    val moduleActivity: Map<String, Long> = emptyMap()
)

/** A replaceable subsystem participating in the single Infant Core cycle. */
interface InfantSubsystem {
    val id: String
    fun process(signal: InfantSignal, current: InfantCoreSnapshot): InfantCoreSnapshot
}

/**
 * One compact core with perception, attention, memory, affect, association,
 * goal formation and learning hooks present from the first boot.
 */
class ManaInfantCore(
    private val memoryCapacity: Int = DEFAULT_MEMORY_CAPACITY,
    initialSubsystems: List<InfantSubsystem> = defaultSubsystems()
) {
    private val subsystems = initialSubsystems.toMutableList()
    private val memories = ArrayDeque<MemoryTrace>()
    private var attention: MemoryTrace? = null
    private var affect = InfantAffect()
    private var activeGoal: InfantGoal? = null
    private var moduleActivity: Map<String, Long> = emptyMap()
    private var nextMemoryId = 1L
    private var processedSignals = 0L

    init {
        require(memoryCapacity > 0) { "Memory capacity must be positive" }
        require(subsystems.map { it.id }.distinct().size == subsystems.size) {
            "Subsystem identifiers must be unique"
        }
    }

    @Synchronized
    fun installSubsystem(subsystem: InfantSubsystem): Boolean {
        if (subsystems.any { it.id == subsystem.id }) return false
        subsystems.add(subsystem)
        return true
    }

    @Synchronized
    fun installedSubsystemIds(): List<String> = subsystems.map { it.id }

    @Synchronized
    fun observe(signal: InfantSignal): InfantCoreSnapshot {
        val prior = snapshot()
        val trace = MemoryTrace(
            id = nextMemoryId++,
            content = signal.content,
            modality = signal.modality,
            source = signal.source,
            timestampMs = signal.timestampMs,
            salience = signal.importance
        )
        memories.addLast(trace)
        while (memories.size > memoryCapacity) memories.removeFirst()
        processedSignals++

        var state = snapshot()
        for (subsystem in subsystems) {
            state = subsystem.process(signal, state)
        }
        attention = state.attention ?: trace
        affect = state.affect
        activeGoal = state.activeGoal
        moduleActivity = state.moduleActivity
        return snapshot()
    }

    @Synchronized
    fun snapshot(): InfantCoreSnapshot = InfantCoreSnapshot(
        attention = attention,
        recentMemories = memories.toList(),
        affect = affect,
        activeGoal = activeGoal,
        processedSignals = processedSignals,
        activeSubsystems = subsystems.map { it.id },
        moduleActivity = moduleActivity
    )

    companion object {
        const val DEFAULT_MEMORY_CAPACITY = 256

        fun defaultSubsystems(): List<InfantSubsystem> = listOf(
            PerceptionSubsystem(),
            AttentionSubsystem(),
            WorkingMemorySubsystem(),
            AffectSubsystem(),
            GoalSubsystem(),
            AssociationLearningSubsystem()
        )
    }
}

private class PerceptionSubsystem : InfantSubsystem {
    override val id = "perception"
    override fun process(signal: InfantSignal, current: InfantCoreSnapshot) = current
}

private class AttentionSubsystem : InfantSubsystem {
    override val id = "attention"
    override fun process(signal: InfantSignal, current: InfantCoreSnapshot): InfantCoreSnapshot {
        val candidate = current.recentMemories.lastOrNull() ?: return current
        val previous = current.attention
        val shouldFocus = previous == null || candidate.salience >= previous.salience
        return if (shouldFocus) current.copy(attention = candidate) else current
    }
}

private class AffectSubsystem : InfantSubsystem {
    override val id = "affect"
    override fun process(signal: InfantSignal, current: InfantCoreSnapshot): InfantCoreSnapshot {
        val novelty = if (current.recentMemories.size <= 1) 1.0 else 0.35
        val next = InfantAffect(
            valence = current.affect.valence,
            arousal = (0.7 * current.affect.arousal + 0.3 * signal.importance).coerceIn(0.0, 1.0),
            curiosity = (0.7 * current.affect.curiosity + 0.3 * novelty).coerceIn(0.0, 1.0)
        )
        return current.copy(affect = next)
    }
}

private class GoalSubsystem : InfantSubsystem {
    override val id = "goal-formation"
    override fun process(signal: InfantSignal, current: InfantCoreSnapshot): InfantCoreSnapshot {
        if (current.activeGoal != null || signal.source == "internal") return current
        return current.copy(
            activeGoal = InfantGoal(
                description = "Understand: " + signal.content.take(120),
                priority = signal.importance,
                createdAtMs = signal.timestampMs
            )
        )
    }
}

private class AssociationLearningSubsystem : InfantSubsystem {
    override val id = "association-learning"
    override fun process(signal: InfantSignal, current: InfantCoreSnapshot): InfantCoreSnapshot {
        // Initial placeholder: the shared memory/event contract is present.
        // Semantic embeddings and learned association weights are a later module.
        return current
    }
}


/**
 * A small developmental subsystem installed into the same MANA core as skills
 * become available. Each module receives the same event stream and shared state.
 */
class DevelopmentalCognitiveSubsystem(override val id: String) : InfantSubsystem {
    override fun process(signal: InfantSignal, current: InfantCoreSnapshot): InfantCoreSnapshot {
        val content = signal.content.lowercase(java.util.Locale.ROOT)
        val activity = current.moduleActivity + (id to ((current.moduleActivity[id] ?: 0L) + 1L))
        val state = current.copy(moduleActivity = activity)
        return when (id) {
            "episodic_memory" -> state.copy(attention = state.recentMemories.lastOrNull() ?: state.attention)
            "language" -> if (signal.modality == InfantModality.TEXT) {
                state.copy(affect = state.affect.copy(
                    curiosity = (state.affect.curiosity + 0.015).coerceIn(0.0, 1.0)
                ))
            } else state
            "affect_regulation" -> state.copy(affect = state.affect.copy(
                arousal = (state.affect.arousal * 0.96).coerceIn(0.0, 1.0)
            ))
            "social_cognition" -> if (signal.source == "player") {
                state.copy(affect = state.affect.copy(
                    valence = (state.affect.valence + 0.02).coerceIn(-1.0, 1.0)
                ))
            } else state
            "world_model" -> if (signal.source == "world_observation") {
                state.copy(attention = state.recentMemories.lastOrNull() ?: state.attention)
            } else state
            "action_planning" -> if (state.activeGoal == null && signal.source != "internal") {
                state.copy(activeGoal = InfantGoal(
                    description = "Explore: " + signal.content.take(100),
                    priority = signal.importance,
                    createdAtMs = signal.timestampMs
                ))
            } else state
            "voice" -> if (signal.modality == InfantModality.AUDIO) {
                state.copy(affect = state.affect.copy(
                    arousal = (state.affect.arousal + 0.02).coerceIn(0.0, 1.0)
                ))
            } else state
            "creative_tools" -> if (signal.modality == InfantModality.ACTION_RESULT) {
                state.copy(affect = state.affect.copy(
                    curiosity = (state.affect.curiosity + 0.025).coerceIn(0.0, 1.0)
                ))
            } else state
            "reflection" -> if (signal.modality == InfantModality.ACTION_RESULT) {
                val outcome = if ("успешно" in content) 0.04 else -0.025
                state.copy(affect = state.affect.copy(
                    valence = (state.affect.valence + outcome).coerceIn(-1.0, 1.0)
                ))
            } else state
            "autonomous_goals" -> if (signal.source == "internal" && state.activeGoal == null) {
                state.copy(activeGoal = InfantGoal(
                    description = "Investigate: " + signal.content.take(100),
                    priority = signal.importance,
                    createdAtMs = signal.timestampMs
                ))
            } else state
            "integrated_identity" -> state
            else -> state
        }
    }
}

private class WorkingMemorySubsystem : InfantSubsystem {
    override val id = "working_memory"
    override fun process(signal: InfantSignal, current: InfantCoreSnapshot): InfantCoreSnapshot = current
}
