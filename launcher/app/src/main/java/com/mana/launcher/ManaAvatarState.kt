package com.mana.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * One shared avatar directive owned by the MANA Brain bridge.
 * Renderers consume the selected animation; they do not choose a personality or reaction.
 */
data class ManaAvatarDirective(
    val animationName: String = "Idle",
    val expressionIndex: Int = 0,
    val intensity: Float = 0.4f,
    val reason: String = "startup-neutral",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

object ManaAvatarState {
    var directive by mutableStateOf(ManaAvatarDirective())
        private set

    @Volatile
    private var brainSelectedAnimation: String = "Idle"

    @Volatile
    private var emotionJournalSink: ((ManaAvatarDirective) -> Unit)? = null

    fun setEmotionJournalSink(sink: ((ManaAvatarDirective) -> Unit)?) {
        emotionJournalSink = sink
    }

    /** Lock-free scalar snapshot for the legacy OpenGL render thread. */
    @Volatile
    var renderExpressionIndex: Int = 0
        private set
    @Volatile
    var renderIsSpeaking: Boolean = false
        private set

    /** Speech synthesis is a temporary presentation override, not an emotion decision. */
    var isSpeaking: Boolean
        get() = directive.animationName == "Speaking"
        set(value) {
            renderIsSpeaking = value
            directive = directive.copy(
                animationName = if (value) "Speaking" else brainSelectedAnimation,
                updatedAtMillis = System.currentTimeMillis()
            )
        }

    /** Owner preview control; the next Brain response replaces this preview. */
    var expressionIndex: Int
        get() = directive.expressionIndex
        set(value) {
            val safeIndex = value.coerceIn(0, 2)
            val animation = when (safeIndex) {
                1 -> "Happy"
                2 -> "Playful"
                else -> "Idle"
            }
            brainSelectedAnimation = animation
            renderExpressionIndex = safeIndex
            directive = directive.copy(
                animationName = if (renderIsSpeaking) "Speaking" else animation,
                expressionIndex = safeIndex,
                intensity = 0.55f,
                reason = "owner-preview",
                updatedAtMillis = System.currentTimeMillis()
            )
        }

    /** Called only by the Brain-side decision policy after a response is produced. */
    fun applyBrainDecision(decision: ManaAvatarDirective) {
        require(decision.animationName in SUPPORTED_ANIMATIONS) {
            "Unsupported MANA avatar animation: ${decision.animationName}"
        }
        brainSelectedAnimation = decision.animationName
        renderExpressionIndex = decision.expressionIndex.coerceIn(0, 2)
        val applied = decision.copy(
            animationName = if (renderIsSpeaking) "Speaking" else decision.animationName,
            expressionIndex = renderExpressionIndex,
            intensity = decision.intensity.coerceIn(0f, 1f),
            reason = decision.reason.take(160),
            updatedAtMillis = System.currentTimeMillis()
        )
        directive = applied
        // Journal I/O runs on the Brain request worker, never on the renderer/UI thread.
        runCatching { emotionJournalSink?.invoke(applied) }
    }

    fun resetToNeutral(reason: String = "brain-unavailable") {
        brainSelectedAnimation = "Idle"
        renderExpressionIndex = 0
        renderIsSpeaking = false
        directive = ManaAvatarDirective(
            animationName = "Idle",
            expressionIndex = 0,
            intensity = 0.35f,
            reason = reason.take(160),
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private val SUPPORTED_ANIMATIONS = setOf("Idle", "Speaking", "Happy", "Playful")
}
