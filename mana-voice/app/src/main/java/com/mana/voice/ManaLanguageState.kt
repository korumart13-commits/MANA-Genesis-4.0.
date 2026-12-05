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

    /** Advances to the next keyboard language and returns its persisted tag. */
    fun cycle(): String {
        selected = when (selected) {
            "ru" -> "en"
            "en" -> "ja"
            else -> "ru"
        }
        return selected
    }
}
