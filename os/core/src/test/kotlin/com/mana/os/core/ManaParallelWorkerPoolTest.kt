package com.mana.os.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class ManaParallelWorkerPoolTest {
    @Test
    fun executesIndependentItemsConcurrentlyButWithinConfiguredLimit() = runBlocking {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val pool = ManaParallelWorkerPool(maxParallelism = 2, maxBatchSize = 8)

        val results = pool.execute((0 until 6).toList()) { item ->
            val now = active.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, now) }
            try {
                delay(15)
                item * 2
            } finally {
                active.decrementAndGet()
            }
        }

        assertEquals((0 until 6).map { it * 2 }, results.map { it.value })
        assertTrue(peak.get() in 2..2)
        assertEquals(0, active.get())
    }

    @Test
    fun preservesInputOrderAndReportsIndividualFailures() = runBlocking {
        val pool = ManaParallelWorkerPool(maxParallelism = 3)
        val results = pool.execute(listOf(0, 1, 2)) { item ->
            if (item == 1) error("worker failed")
            delay((2 - item) * 5L)
            "result-$item"
        }

        assertEquals(listOf(0, 1, 2), results.map { it.index })
        assertEquals("result-0", results[0].value)
        assertFalse(results[1].succeeded)
        assertEquals("worker failed", results[1].failure)
        assertEquals("result-2", results[2].value)
    }

    @Test
    fun emptyInputReturnsNoResults() = runBlocking {
        assertTrue(ManaParallelWorkerPool().execute<Int, String>(emptyList()) { it.toString() }.isEmpty())
    }

    @Test
    fun rejectsOversizedBatch() = runBlocking {
        val pool = ManaParallelWorkerPool(maxParallelism = 1, maxBatchSize = 1)
        assertFailsWith<IllegalArgumentException> {
            runBlocking { pool.execute(listOf(1, 2)) { it } }
        }
    }

    @Test
    fun validatesParallelismBounds() {
        assertFailsWith<IllegalArgumentException> { ManaParallelWorkerPool(maxParallelism = 0) }
        assertFailsWith<IllegalArgumentException> { ManaParallelWorkerPool(maxParallelism = 5) }
    }
}
