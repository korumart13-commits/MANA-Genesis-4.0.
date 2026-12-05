package com.mana.voice

/** Persistent RU → EN → JA language cycle shared by keyboard labels and speech input. */
internal class ManaLanguageState(initialLanguage: String = "ru") {
    private var selected: String = initialLanguage
        .takeIf { it == "ru" || it == "en" || it == "ja" } ?: "ru"

    val english: Boolean
        get() = selected == "en"

    val japanese: Boolean
        get() = selected == "ja"

    val label: String
        get() = when (selected) {
            "en" -> "EN"
            "ja" -> "日本"
            else -> "RU"
        }

    val speechLanguageTag: String
        get() = when (selected) {
            "en" -> "en-US"
            "ja" -> "ja-JP"
            else -> "ru-RU"
        }

    /** Moves through RU → EN → JA; negative direction reverses the order. */
    fun cycle(direction: Int = 1): String {
        val languages = listOf("ru", "en", "ja")
        val currentIndex = languages.indexOf(selected).coerceAtLeast(0)
        val step = if (direction < 0) -1 else 1
        selected = languages[Math.floorMod(currentIndex + step, languages.size)]
        return selected
    }
}
