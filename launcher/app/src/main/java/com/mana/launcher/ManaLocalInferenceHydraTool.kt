package com.mana.launcher

import com.mana.os.core.ManaHydraTool
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * Executes a real local-only Brain request. Hydra exposes this as EXECUTE so Shogun
 * requires a one-time owner approval before model loading/generation can consume resources.
 */
class ManaLocalInferenceHydraTool(
    private val infer: suspend (String) -> Pair<String, Boolean>,
    private val verifiedState: ManaLocalInferenceProbeStatePort = ManaLocalInferenceProbeState
) : ManaHydraTool {
    override val id: String = "model.infer"
    override val capability = SecurityCapability("owner", "model.infer", SecurityAction.EXECUTE)
    override val parallelSafe: Boolean = false

    override fun execute(input: String): String {
        val prompt = input.trim()
        require(prompt.isNotEmpty()) { "model.infer requires a non-empty prompt." }
        require(prompt.length <= MAX_PROMPT_CHARS) { "model.infer prompt is too long." }
        val (answer, isLocal) = runBlocking {
            withContext(Dispatchers.IO) { infer(prompt) }
        }
        require(isLocal) { "Cloud inference is forbidden for model.infer; no result was accepted." }
        require(answer.isNotBlank()) { "Local model returned an empty response." }
        verifiedState.markVerified()
        return buildString {
            append("inference=VERIFIED\nprovider=local\n")
            append(answer.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), " ").take(MAX_OUTPUT_CHARS))
        }
    }

    companion object {
        const val MAX_PROMPT_CHARS = 4_000
        const val MAX_OUTPUT_CHARS = 6_000
    }
}

interface ManaLocalInferenceProbeStatePort {
    fun current(): String
    fun markVerified()
}

/** Process-local evidence only; it resets on app process restart and is not persisted as a claim. */
object ManaLocalInferenceProbeState : ManaLocalInferenceProbeStatePort {
    private val state = AtomicReference("NOT_VERIFIED")
    override fun current(): String = state.get()
    override fun markVerified() { state.set("VERIFIED_IN_THIS_PROCESS") }
}
