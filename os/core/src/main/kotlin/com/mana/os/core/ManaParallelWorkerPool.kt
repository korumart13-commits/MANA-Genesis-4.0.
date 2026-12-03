package com.mana.os.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Runs independent in-process work items concurrently.
 *
 * This does not clone the application, create Android processes, or bypass the
 * platform lifecycle. The caller must only submit tasks that are safe to run
 * independently. Concurrency is explicitly bounded and cancellation is propagated.
 */
data class ManaParallelTaskResult<T>(
    val index: Int,
    val value: T? = null,
    val failure: String? = null
) {
    val succeeded: Boolean get() = failure == null
}

class ManaParallelWorkerPool(
    private val maxParallelism: Int = DEFAULT_MAX_PARALLELISM,
    private val maxBatchSize: Int = DEFAULT_MAX_BATCH_SIZE
) {
    init {
        require(maxParallelism in 1..MAX_PARALLELISM_LIMIT)
        require(maxBatchSize in 1..MAX_BATCH_SIZE_LIMIT)
    }

    suspend fun <I, O> execute(
        items: List<I>,
        parallelism: Int = maxParallelism,
        worker: suspend (I) -> O
    ): List<ManaParallelTaskResult<O>> {
        require(parallelism in 1..maxParallelism) { "Requested parallelism exceeds configured limit" }
        require(items.size <= maxBatchSize) { "Parallel batch exceeds limit: $maxBatchSize" }
        if (items.isEmpty()) return emptyList()

        val semaphore = Semaphore(parallelism)
        return coroutineScope {
            items.mapIndexed { index, item ->
                async(Dispatchers.Default) {
                    semaphore.withPermit {
                        try {
                            ManaParallelTaskResult(index = index, value = worker(item))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            ManaParallelTaskResult(
                                index = index,
                                failure = failure.message ?: failure::class.java.simpleName
                            )
                        }
                    }
                }
            }.awaitAll().sortedBy(ManaParallelTaskResult<O>::index)
        }
    }

    companion object {
        const val DEFAULT_MAX_PARALLELISM = 2
        const val DEFAULT_MAX_BATCH_SIZE = 16
        const val MAX_PARALLELISM_LIMIT = 4
        const val MAX_BATCH_SIZE_LIMIT = 64
    }
}
