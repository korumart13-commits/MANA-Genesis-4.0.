package com.mana.nativeworld

import android.content.Context
import com.mana.brain.DevelopmentalCognitiveSubsystem
import com.mana.brain.InfantModality
import com.mana.brain.InfantSignal
import com.mana.brain.ManaInfantCore

/**
 * One-time assembly adapter for the existing game.
 *
 * The Infant Core starts small internally, then the complete set of available
 * cognitive contours is installed immediately during app startup. There is no
 * XP curriculum, waiting period, age gate, or gameplay-based module unlocking.
 * The existing avatar is available from the first session.
 *
 * This assembles software modules; it does not claim that model weights have
 * been trained or that placeholder cognitive contours are mature neural models.
 */
class ManaDevelopmentLifecycle(@Suppress("UNUSED_PARAMETER") context: Context) {
    data class Snapshot(
        val experience: Float,
        val stage: String,
        val ageLabel: String,
        val activeModules: List<String>,
        val nextModule: String?,
        val avatarUnlocked: Boolean
    )

    private val infantCore = ManaInfantCore(memoryCapacity = 512)

    private val modules = listOf(
        "episodic_memory",
        "language",
        "affect_regulation",
        "social_cognition",
        "world_model",
        "action_planning",
        "voice",
        "creative_tools",
        "reflection",
        "autonomous_goals",
        "integrated_identity"
    )

    init {
        // The small infant-like substrate is created first by ManaInfantCore.
        // Assemble all available extensions immediately into that same instance.
        modules.forEach { id ->
            check(infantCore.installSubsystem(DevelopmentalCognitiveSubsystem(id))) {
                "Duplicate MANA cognitive subsystem: $id"
            }
        }
    }

    @Synchronized
    fun observeTurn(
        message: String,
        worldState: String,
        autonomous: Boolean,
        modality: InfantModality = InfantModality.TEXT
    ) {
        val clean = message.trim().take(2_000)
        if (clean.isBlank()) return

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
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val core = infantCore.snapshot()
        return Snapshot(
            experience = 12f,
            stage = "Единое ядро собрано",
            ageLabel = "12–16 лет",
            activeModules = core.activeSubsystems,
            nextModule = null,
            avatarUnlocked = true
        )
    }

    fun avatarUnlocked(): Boolean = true

    fun statusLine(): String {
        val state = infantCore.snapshot()
        return "MANA CORE · ${state.activeSubsystems.size} контуров подключено · 3D MANA доступна"
    }

    fun promptContext(): String {
        val state = infantCore.snapshot()
        return buildString {
            append("ЕДИНОЕ ЯДРО MANA — ВСЕ ДОСТУПНЫЕ КОНТУРЫ ПОДКЛЮЧЕНЫ С ПЕРВОГО ЗАПУСКА.\\n")
            append("Начальная архитектура создана как компактное Infant Core; поверх неё сразу собраны память, язык, эмоции, социальное понимание, модель мира, планирование, голос, творческие инструменты, рефлексия и автономные цели.\\n")
            append("Установленные контуры: ${state.activeSubsystems.joinToString(", ")}.\\n")
            append("Кратковременная память ядра: ${state.recentMemories.size} сигналов; любознательность: ${"%.2f".format(java.util.Locale.ROOT, state.affect.curiosity)}.\\n")
            append("Существующая 3D-модель MANA доступна сразу; условный визуальный возраст — 12–16 лет. Никакого игрового ожидания, накопления XP или блокировки функций нет.\\n")
            append("Игровой мир, локальная языковая модель, долговременная память и инструменты остаются фактическими исполнительными системами. Не утверждай, что архитектурный каркас сам по себе является обученной нейросетью: веса модели не переобучаются автоматически.\\n")
        }
    }
}
