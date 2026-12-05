package com.mana.os.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class ManaCloneRole(val instruction: String) {
    ANALYST("Разложи задачу на факты, ограничения и проверяемые выводы. Не придумывай источники."),
    ALTERNATIVE("Найди другой, независимый путь решения. Укажи преимущества и слабые места."),
    CONNECTOR("Свяжи полезные идеи, дополни рассуждение недостающими деталями и найди новые возможности.")
}

data class ManaCloneResult(
    val cloneId: String,
    val role: ManaCloneRole,
    val text: String?,
    val provider: String?,
    val local: Boolean?,
    val failure: String? = null
)

data class ManaNeuralMeshReport(
    val cloneResults: List<ManaCloneResult>,
    val successfulClones: Int,
    val failedClones: Int
) {
    init {
        require(cloneResults.isNotEmpty())
        require(successfulClones == cloneResults.count { it.text != null })
        require(failedClones == cloneResults.size - successfulClones)
    }
}

/**
 * Bounded collective reasoning. Clones are independent prompt/context instances,
 * not copies of model weights. They share the configured reasoning provider and
 * cannot execute tools or mutate the engine.
 */
class ManaNeuralMesh(
    private val reasoning: ManaReasoningPort,
    private val maxClones: Int = 3,
    private val maxParallelClones: Int = 2,
    private val maxCloneOutputChars: Int = 4_000
) {
    private val permits = Semaphore(maxParallelClones)

    init {
        require(maxClones in 2..5)
        require(maxParallelClones in 1..maxClones)
        require(maxCloneOutputChars in 256..8_000)
    }

    suspend fun deliberate(
        task: String,
        context: String,
        allowCloud: Boolean,
        sensitive: Boolean,
        preferredCloudProvider: String? = null
    ): ManaNeuralMeshReport {
        require(task.isNotBlank() && task.length <= 8_000)
        require(context.length <= 24_000)
        val roles = ManaCloneRole.entries.take(maxClones)
        val results = coroutineScope {
            roles.mapIndexed { index, role ->
                async(Dispatchers.IO) {
                    permits.withPermit {
                        val prompt = buildString {
                            appendLine("Ты временная аналитическая копия MANA.")
                            appendLine("ID копии: mana-clone-${index + 1}.")
                            appendLine("Твоя роль: ${role.name}. ${role.instruction}")
                            appendLine("Работай независимо. Не ищи противоречия между идеями и не объявляй прежние мысли ошибочными только из-за появления нового варианта. Развивай и дополняй общую картину. Не выдавай догадки за факты.")
                            appendLine("Не выполняй действия, не вызывай инструменты, не меняй память или настройки.")
                            appendLine("Не создавай другие копии. Верни краткий структурированный результат.")
                            appendLine("Контекст задачи MANA:")
                            appendLine(context)
                            appendLine("Задача пользователя:")
                            appendLine(task)
                            append("Результат копии:")
                        }
                        try {
                            val response = reasoning.respond(
                                ManaReasoningRequest(
                                    prompt = prompt,
                                    allowCloud = allowCloud && !sensitive,
                                    sensitive = sensitive,
                                    preferredCloudProvider = preferredCloudProvider
                                )
                            )
                            ManaCloneResult(
                                cloneId = "mana-clone-${index + 1}",
                                role = role,
                                text = response.text.take(maxCloneOutputChars),
                                provider = response.provider,
                                local = response.local
                            )
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            ManaCloneResult(
                                cloneId = "mana-clone-${index + 1}",
                                role = role,
                                text = null,
                                provider = null,
                                local = null,
                                failure = (failure.message ?: failure::class.java.simpleName).take(300)
                            )
                        }
                    }
                }
            }.awaitAll()
        }
        check(results.any { it.text != null }) { "All MANA Neural Mesh clones failed." }
        return ManaNeuralMeshReport(
            cloneResults = results,
            successfulClones = results.count { it.text != null },
            failedClones = results.count { it.text == null }
        )
    }
}
