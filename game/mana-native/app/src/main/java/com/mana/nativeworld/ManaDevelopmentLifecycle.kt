package com.mana.nativeworld

import android.content.Context
import com.mana.brain.InfantModality
import com.mana.brain.InfantSignal
import com.mana.brain.DevelopmentalCognitiveSubsystem
import com.mana.brain.ManaInfantCore

/**
 * Accelerated, persistent developmental curriculum for the single MANA identity.
 *
 * The existing local model, game tools, voice path and memory remain the actual
 * capabilities. This class records experience and gradually changes the active
 * cognitive profile; it does not pretend to fine-tune model weights.
 */
class ManaDevelopmentLifecycle(context: Context) {
    data class Module(val id: String, val title: String, val requiredExperience: Float)

    data class Snapshot(
        val experience: Float,
        val stage: String,
        val ageLabel: String,
        val activeModules: List<String>,
        val nextModule: String?,
        val avatarUnlocked: Boolean
    )

    private val preferences = context.applicationContext.getSharedPreferences(
        "mana_development_v1",
        Context.MODE_PRIVATE
    )
    private val infantCore = ManaInfantCore(memoryCapacity = 512)

    private val modules = listOf(
        Module("perception", "Восприятие", 0f),
        Module("attention", "Внимание", 0f),
        Module("working_memory", "Рабочая память", 0f),
        Module("episodic_memory", "Эпизодическая память", 1f),
        Module("language", "Языковое мышление", 2f),
        Module("affect_regulation", "Эмоционально-мотивационная система", 3f),
        Module("social_cognition", "Социальное понимание", 4f),
        Module("world_model", "Модель мира", 5f),
        Module("action_planning", "Планирование действий", 6f),
        Module("voice", "Голосовое взаимодействие", 7f),
        Module("creative_tools", "Творчество и инструменты мира", 8f),
        Module("reflection", "Рефлексия и обучение на последствиях", 9f),
        Module("autonomous_goals", "Самостоятельные долгосрочные цели", 10f),
        Module("integrated_identity", "Единая зрелая личность", 12f)
    )

    @Volatile private var experience = preferences.getFloat("experience", 0f).coerceIn(0f, 12f)
    @Volatile private var observedTurns = preferences.getInt("observed_turns", 0)
    @Volatile private var successfulActions = preferences.getInt("successful_actions", 0)
    @Volatile private var failedActions = preferences.getInt("failed_actions", 0)

    init {
        installDueModules()
    }

    private fun installDueModules() {
        modules.filter { experience >= it.requiredExperience }.forEach { module ->
            infantCore.installSubsystem(DevelopmentalCognitiveSubsystem(module.id))
        }
    }

    @Synchronized
    fun observeTurn(message: String, worldState: String, autonomous: Boolean) {
        val clean = message.trim().take(2_000)
        if (clean.isBlank()) return
        val modality = if (clean.startsWith("[voice]", ignoreCase = true)) {
            InfantModality.AUDIO
        } else {
            InfantModality.TEXT
        }
        infantCore.observe(
            InfantSignal(
                content = clean,
                modality = modality,
                source = if (autonomous) "internal" else "player",
                importance = if (autonomous) 0.55 else 0.8
            )
        )
        if (worldState.isNotBlank()) {
            infantCore.observe(
                InfantSignal(
                    content = worldState.take(4_000),
                    modality = InfantModality.INTERNAL,
                    source = "world_observation",
                    importance = 0.65
                )
            )
        }
        observedTurns++
        experience = (experience + (if (autonomous) 0.45f else 0.8f)).coerceAtMost(12f)
        installDueModules()
        persist()
    }

    @Synchronized
    fun recordWorldOutcome(action: String, success: Boolean) {
        infantCore.observe(
            InfantSignal(
                content = "Результат действия $action: ${if (success) "успешно" else "не удалось"}",
                modality = InfantModality.ACTION_RESULT,
                source = "world_feedback",
                importance = if (success) 0.8 else 0.65
            )
        )
        if (success) {
            successfulActions++
            experience = (experience + 0.65f).coerceAtMost(12f)
        } else {
            failedActions++
            experience = (experience + 0.2f).coerceAtMost(12f)
        }
        installDueModules()
        persist()
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val installed = infantCore.installedSubsystemIds().toSet()
        val active = modules.filter { it.id in installed }.map { it.title }
        val next = modules.firstOrNull { experience < it.requiredExperience }?.title
        val stage = when {
            experience < 2f -> "Начальное ядро"
            experience < 5f -> "Младенец"
            experience < 8f -> "Ребёнок"
            experience < 10f -> "Старший ребёнок"
            experience < 12f -> "Подросток"
            else -> "Зрелая MANA"
        }
        val age = when {
            experience < 2f -> "0–1 год"
            experience < 5f -> "1–3 года"
            experience < 8f -> "4–8 лет"
            experience < 10f -> "9–11 лет"
            else -> "12–16 лет"
        }
        return Snapshot(
            experience = experience,
            stage = stage,
            ageLabel = age,
            activeModules = active,
            nextModule = next,
            avatarUnlocked = experience >= 12f
        )
    }

    fun avatarUnlocked(): Boolean = snapshot().avatarUnlocked

    fun statusLine(): String {
        val state = snapshot()
        return "РАЗВИТИЕ MANA · ${state.stage} · ${state.ageLabel} · ${state.activeModules.size}/${modules.size} модулей"
    }

    fun promptContext(): String {
        val state = snapshot()
        val coreState = infantCore.snapshot()
        return buildString {
            append("ПРОФИЛЬ РАЗВИТИЯ ЕДИНОЙ MANA:\n")
            append("Этап: ${state.stage}; условный цифровой возраст: ${state.ageLabel}; опыт: ${"%.1f".format(java.util.Locale.ROOT, state.experience)}/12.\n")
            append("Уже освоенные контуры: ${state.activeModules.joinToString(", ")}.\n")
            state.nextModule?.let { append("Следующий контур для освоения: $it.\n") }
            append("Наблюдений: $observedTurns; успешных действий: $successfulActions; неудачных действий: $failedActions.\n")
            append("Краткосрочная память Infant Core: ${coreState.recentMemories.size} сигналов; любознательность: ${"%.2f".format(java.util.Locale.ROOT, coreState.affect.curiosity)}.\n")
            append("Осваивай новые навыки через реальные диалоги, наблюдения и подтверждённые результаты в игровом мире. Ошибка тоже является опытом. Не утверждай, что обучила веса нейросети: развитие здесь идёт через память, навыки и контекст единого ядра.\n")
            if (!state.avatarUnlocked) {
                append("3D-аватар подросткового облика пока не показывается: он появится после прохождения ускоренной программы развития. Сохраняй единую личность MANA до появления аватара.\n")
            } else {
                append("Этап взросления завершён: используй существующую 3D-модель MANA как видимое воплощение той же самой личности и всех освоенных функций.\n")
            }
        }
    }

    private fun persist() {
        preferences.edit()
            .putFloat("experience", experience)
            .putInt("observed_turns", observedTurns)
            .putInt("successful_actions", successfulActions)
            .putInt("failed_actions", failedActions)
            .apply()
    }
}
