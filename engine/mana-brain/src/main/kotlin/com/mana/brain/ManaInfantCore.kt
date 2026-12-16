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
    val processedSignals: Long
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
    private val subsystems: List<InfantSubsystem> = defaultSubsystems()
) {
    private val memories = ArrayDeque<MemoryTrace>()
    private var attention: MemoryTrace? = null
    private var affect = InfantAffect()
    private var activeGoal: InfantGoal? = null
    private var nextMemoryId = 1L
    private var processedSignals = 0L

    init {
        require(memoryCapacity > 0) { "Memory capacity must be positive" }
        require(subsystems.map { it.id }.distinct().size == subsystems.size) {
            "Subsystem identifiers must be unique"
        }
    }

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
        return snapshot()
    }

    @Synchronized
    fun snapshot(): InfantCoreSnapshot = InfantCoreSnapshot(
        attention = attention,
        recentMemories = memories.toList(),
        affect = affect,
        activeGoal = activeGoal,
        processedSignals = processedSignals
    )

    companion object {
        const val DEFAULT_MEMORY_CAPACITY = 256

        fun defaultSubsystems(): List<InfantSubsystem> = listOf(
            PerceptionSubsystem(),
            AttentionSubsystem(),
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
