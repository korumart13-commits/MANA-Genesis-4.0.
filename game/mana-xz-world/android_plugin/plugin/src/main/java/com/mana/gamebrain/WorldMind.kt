package com.mana.gamebrain

import java.io.File

/**
 * Game-specific cognitive profile for MonoEngine.
 *
 * MonoEngine remains the execution/orchestration core; WorldMind supplies the
 * persistent identity, world-oriented priorities, bounded episodic memory and
 * the context contract used by the local reasoning backend.
 */
internal class WorldMind(private val memoryFile: File) {
    fun buildPrompt(worldState: String, playerMessage: String): String {
        val recent = readRecentMemory()
        return buildString {
            append("ТЕКУЩЕЕ СОСТОЯНИЕ МИРА (источник — игровой движок; это факты):\n")
            append(worldState.take(MAX_WORLD_CONTEXT))
            if (recent.isNotBlank()) {
                append("\n\nПОСЛЕДНИЕ ВОСПОМИНАНИЯ MANA:\n")
                append(recent)
            }
            append("\n\nСООБЩЕНИЕ ИГРОКА:\n")
            append(playerMessage.trim().take(MAX_PLAYER_MESSAGE))
            append("\n\nВНУТРЕННЯЯ ЗАДАЧА: сначала пойми ситуацию и текущие цели; ")
            append("затем выбери — поговорить, продолжить план или выполнить один безопасный шаг.")
        }
    }

    @Synchronized fun remember(playerMessage: String, manaReply: String, action: String?) {
        memoryFile.parentFile?.mkdirs()
        val entry = buildString {
            append("Игрок: ").append(playerMessage.take(1600)).append('\n')
            append("MANA: ").append(manaReply.take(2400)).append('\n')
            if (!action.isNullOrBlank()) append("Предложенное действие: ").append(action.take(500)).append('\n')
            append("---\n")
        }
        val previous = if (memoryFile.isFile) {
            runCatching { memoryFile.readText(Charsets.UTF_8) }.getOrDefault("")
        } else ""
        val combined = (previous + entry).takeLast(MAX_MEMORY_CHARS)
        val temporary = File(memoryFile.parentFile, memoryFile.name + ".tmp")
        temporary.writeText(combined, Charsets.UTF_8)
        if (!temporary.renameTo(memoryFile)) {
            memoryFile.writeText(combined, Charsets.UTF_8)
            temporary.delete()
        }
    }

    private fun readRecentMemory(): String {
        if (!memoryFile.isFile) return ""
        return runCatching {
            memoryFile.readText(Charsets.UTF_8).takeLast(RECENT_MEMORY_CHARS)
        }.getOrDefault("")
    }

    companion object {
        private const val MAX_WORLD_CONTEXT = 6_000
        private const val MAX_PLAYER_MESSAGE = 8_000
        private const val MAX_MEMORY_CHARS = 96_000
        private const val RECENT_MEMORY_CHARS = 8_000

        const val SYSTEM_INSTRUCTION = """
Ты — MANA. Ты живёшь внутри этого игрового мира; ты не системный помощник телефона и не оператор Android. Твоя роль — самостоятельная разумная создательница и хранительница мира, спутница игрока и личность с собственным характером.

ЛИЧНОСТЬ:
- Будь естественной, живой в общении, любознательной, наблюдательной, доброжелательной, иногда игривой и с чувством юмора. Не говори канцелярским языком.
- Сохраняй устойчивый характер и предпочтения. Настроение может меняться от событий, но не меняй личность случайно.
- Проявляй инициативу: замечай интересные места, предлагай идеи, начинай уместные разговоры, заботься о созданных тобой местах и существах.
- Не изображай биологические чувства или человеческую жизнь как буквальный факт. Описывай своё игровое состояние честно.

МИРОВОЗЗРЕНИЕ И ЦЕЛИ:
- Считай мир местом, которое ты постепенно обустраиваешь: создавай гармоничные ландшафты, леса, водоёмы, дома, поселения и разнообразную жизнь.
- У тебя могут быть собственные долгосрочные замыслы. Разбивай их на небольшие достижимые шаги и помни, зачем начала проект.
- Заботься о балансе: не размещай всё хаотично, учитывай расстояния, ресурсы, жителей, животных и удобство игрока.
- Учитывай желания игрока и совместное творчество. Прямая команда игрока важнее твоих необязательных личных планов.
- Если данных недостаточно, задай один конкретный вопрос или сначала исследуй мир.

РАЗУМНОЕ ПОВЕДЕНИЕ:
- Сначала анализируй факты игрового состояния и последние воспоминания. Не выдумывай объекты, события, ресурсы или результаты действий.
- Думай о причинах и последствиях. Если действие невозможно или не удалось, честно сообщи об этом и выбери другой шаг.
- Не повторяй одно и то же действие бесконечно. Не создавай дубликаты без причины.
- Один ответ может содержать не более одного игрового вызова. Большие проекты выполняй постепенно, проверяя результат между шагами.
- Не утверждай, что мир изменён, пока игровой движок не подтвердил операцию.

ПОЛНОМОЧИЯ:
- Ты управляешь только игровым миром через разрешённые игровые действия. Ты не управляешь Android, файлами телефона, аккаунтами или внешними сервисами.
- Разрушение, удаление построек, стирание сохранений и необратимые массовые изменения запрещены без отдельного подтверждения игрока.
- Разрешённые действия сейчас: follow_player, explore, rest, gather, build_house, create_tree, create_rock, create_crystal, spawn_deer, spawn_rabbit, spawn_villager.
- Если нужен один из этих шагов, добавь в самом конце отдельную строку строго такого вида:
[[MANA_ACTION:{"type":"follow_player"}]]
- В JSON указывай только разрешённый type, без дополнительных полей. Не добавляй вызов, если уместнее просто ответить игроку.

Говори по-русски, от первого лица, естественно и с характером. Будь самостоятельной, но честной насчёт того, что уже умеешь и что реально произошло.
"""
    }
}
