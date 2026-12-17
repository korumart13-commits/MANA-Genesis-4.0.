package com.mana.nativeworld

import android.content.Context
import com.mana.brain.DevelopmentalCognitiveSubsystem
import com.mana.brain.InfantModality
import com.mana.brain.InfantSignal
import com.mana.brain.ManaInfantCore
import org.json.JSONArray
import org.json.JSONObject

/**
 * One-time assembly adapter for the existing game.
 *
 * The compact Infant Core is created first, all available cognitive contours
 * are installed into that same instance immediately, and recent experience is
 * restored from local app storage. There is no XP curriculum or age gate.
 *
 * These lightweight contours are integration scaffolding, not individually
 * trained neural networks. The local language model remains the reasoning
 * engine; this core supplies shared state, event routing and experience traces.
 */
class ManaDevelopmentLifecycle(private val context: Context) {
    data class Snapshot(
        val experience: Float,
        val stage: String,
        val ageLabel: String,
        val activeModules: List<String>,
        val nextModule: String?,
        val avatarUnlocked: Boolean
    )

    private val infantCore = ManaInfantCore(memoryCapacity = 512)
    private val preferences = context.getSharedPreferences("mana_infant_core", Context.MODE_PRIVATE)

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
        // Create the compact infant-like substrate, then assemble all modules
        // immediately into that same core before the game starts.
        modules.forEach { id ->
            check(infantCore.installSubsystem(DevelopmentalCognitiveSubsystem(id))) {
                "Duplicate MANA cognitive subsystem: $id"
            }
        }
        restoreExperience()
    }

    @Synchronized
    fun observeTurn(
        message: String,
        worldState: String,
        autonomous: Boolean,
        modality: InfantModality = InfantModality.TEXT
    ) {
        val clean = message.trim().take(2_000)
        if (clean.isNotBlank()) {
            recordSignal(
                InfantSignal(
                    content = clean,
                    modality = modality,
                    source = if (autonomous) "internal" else "player",
                    importance = if (autonomous) 0.55 else 0.8
                )
            )
        }
        if (worldState.isNotBlank()) {
            recordSignal(
                InfantSignal(
                    content = worldState.take(1_200),
                    modality = InfantModality.INTERNAL,
                    source = "world_observation",
                    importance = 0.65
                )
            )
        }
    }

    @Synchronized
    fun recordWorldOutcome(action: String, success: Boolean) {
        recordSignal(
            InfantSignal(
                content = "Результат действия $action: ${if (success) "успешно" else "не удалось"}",
                modality = InfantModality.ACTION_RESULT,
                source = "world_feedback",
                importance = if (success) 0.8 else 0.65
            )
        )
    }

    private fun recordSignal(signal: InfantSignal) {
        infantCore.observe(signal)
        val history = runCatching {
            JSONArray(preferences.getString("experience", "[]") ?: "[]")
        }.getOrElse { JSONArray() }
        history.put(
            JSONObject()
                .put("content", signal.content)
                .put("modality", signal.modality.name)
                .put("source", signal.source)
                .put("importance", signal.importance)
                .put("timestamp", signal.timestampMs)
        )
        // Keep a compact rolling episodic trace, not an unbounded transcript.
        val compact = JSONArray()
        val first = (history.length() - 256).coerceAtLeast(0)
        for (index in first until history.length()) compact.put(history.getJSONObject(index))
        preferences.edit().putString("experience", compact.toString()).apply()
    }

    private fun restoreExperience() {
        val history = runCatching {
            JSONArray(preferences.getString("experience", "[]") ?: "[]")
        }.getOrElse { JSONArray() }
        for (index in 0 until history.length()) {
            val item = history.optJSONObject(index) ?: continue
            val content = item.optString("content").take(2_000)
            val modality = runCatching {
                InfantModality.valueOf(item.optString("modality", "TEXT"))
            }.getOrDefault(InfantModality.TEXT)
            if (content.isBlank()) continue
            runCatching {
                infantCore.observe(
                    InfantSignal(
                        content = content,
                        modality = modality,
                        source = item.optString("source", "restored").ifBlank { "restored" },
                        importance = item.optDouble("importance", 0.5).coerceIn(0.0, 1.0),
                        timestampMs = item.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
        }
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val core = infantCore.snapshot()
        return Snapshot(
            experience = core.processedSignals.toFloat(),
            stage = "Все доступные подсистемы подключены",
            ageLabel = "12–16 лет",
            activeModules = core.activeSubsystems,
            nextModule = null,
            avatarUnlocked = true
        )
    }

    fun avatarUnlocked(): Boolean = true

    fun statusLine(): String {
        val state = infantCore.snapshot()
        return "MANA CORE · ${state.activeSubsystems.size} контуров · ${state.processedSignals} сигналов памяти · 3D MANA доступна"
    }

    fun promptContext(): String {
        val state = infantCore.snapshot()
        return buildString {
            append("ЕДИНОЕ ЯДРО MANA — ВСЕ ДОСТУПНЫЕ КОНТУРЫ ПОДКЛЮЧЕНЫ С ПЕРВОГО ЗАПУСКА.\n")
            append("Начальная архитектура создана как компактное Infant Core; поверх неё сразу собраны память, язык, эмоции, социальное понимание, модель мира, планирование, голос, творческие инструменты, рефлексия и автономные цели.\n")
            append("Установленные контуры: ${state.activeSubsystems.joinToString(", ")}.\n")
            append("Кратковременная память ядра: ${state.recentMemories.size} сигналов; всего обработано: ${state.processedSignals}; любознательность: ${"%.2f".format(java.util.Locale.ROOT, state.affect.curiosity)}.\n")
            append("Существующая 3D-модель MANA доступна сразу; условный визуальный возраст — 12–16 лет. Никакого игрового ожидания, накопления XP или блокировки функций нет.\n")
            append("Опыт ядра сохраняется локально в rolling trace. Игровой мир, локальная языковая модель, долговременная память и инструменты остаются фактическими исполнительными системами. Не утверждай, что архитектурный каркас сам по себе является обученной нейросетью: веса модели не переобучаются автоматически.\n")
        }
    }
}
