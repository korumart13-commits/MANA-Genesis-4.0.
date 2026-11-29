package com.mana.launcher

import java.util.Locale

/**
 * Conservative Brain-side fallback policy for the four animations currently present
 * in the MANA glTF asset. A future structured model directive can replace this policy
 * without changing the renderer contract.
 */
object ManaAvatarDecisionPolicy {
    fun decide(prompt: String, response: String): ManaAvatarDirective {
        val request = prompt.lowercase(Locale.ROOT)
        val answer = response.lowercase(Locale.ROOT)
        val suppressPlayful = listOf("не шути", "без шуток", "серьёзно", "серьезно").any(request::contains)
        val playfulCue = listOf(
            "пошути", "шутк", "подкол", "игрив", "с юмором", "ха-ха", "хаха", "😂", "😏", "😉"
        ).any { cue -> request.contains(cue) || answer.contains(cue) }
        if (playfulCue && !suppressPlayful) {
            return ManaAvatarDirective(
                animationName = "Playful",
                expressionIndex = 2,
                intensity = 0.78f,
                reason = "brain-policy:playful-context"
            )
        }

        val positiveCue = listOf(
            "привет", "здравствуй", "доброе утро", "добрый день", "спасибо", "рад помочь", "рада помочь"
        ).any { cue -> request.contains(cue) || answer.contains(cue) }
        if (positiveCue) {
            return ManaAvatarDirective(
                animationName = "Happy",
                expressionIndex = 1,
                intensity = 0.62f,
                reason = "brain-policy:positive-context"
            )
        }

        return ManaAvatarDirective(
            animationName = "Idle",
            expressionIndex = 0,
            intensity = 0.4f,
            reason = "brain-policy:neutral-context"
        )
    }
}
