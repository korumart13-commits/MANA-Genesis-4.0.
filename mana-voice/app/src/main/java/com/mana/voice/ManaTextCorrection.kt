package com.mana.voice

/**
 * Small, deterministic typo correction used only when the user explicitly
 * enables Auto Replace. This is intentionally not presented as a full
 * predictive or spell-checking engine.
 */
internal object ManaTextCorrection {
    private val russian = mapOf(
        "превет" to "привет",
        "спосибо" to "спасибо",
        "пажалуйста" to "пожалуйста",
        "севодня" to "сегодня",
        "здраствуй" to "здравствуй",
        "пожалуста" to "пожалуйста",
        "извените" to "извините",
        "кароче" to "короче",
        "щас" to "сейчас",
        "вообщем" to "вообще"
    )

    private val english = mapOf(
        "teh" to "the",
        "adn" to "and",
        "recieve" to "receive",
        "wierd" to "weird",
        "becuase" to "because",
        "thier" to "their",
        "definately" to "definitely",
        "seperate" to "separate",
        "occured" to "occurred",
        "untill" to "until",
        "doesnt" to "doesn't",
        "dont" to "don't"
    )

    fun correct(word: String, isEnglish: Boolean): String? {
        if (word.isBlank()) return null
        val replacement = (if (isEnglish) english else russian)[word.lowercase()] ?: return null
        return when {
            word.all { it.isUpperCase() } -> replacement.uppercase()
            word.first().isUpperCase() -> replacement.replaceFirstChar { it.uppercase() }
            else -> replacement
        }
    }
}
