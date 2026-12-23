package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger

class LocalModelRuntimeFailureTest {
    @Test
    fun missingModelReturnsFailureWithoutMarkingRuntimeReady() {
        val root = Files.createTempDirectory("mana-runtime-missing-model").toFile()
        val runtime = LocalModelRuntime(File(root, "cache"))
        val completed = CountDownLatch(1)
        val result = AtomicReference<Result<String>?>(null)

        try {
            runtime.load(File(root, "missing.litertlm")) {
                result.set(it)
                completed.countDown()
            }

            assertTrue("Missing-model callback did not complete", completed.await(5, TimeUnit.SECONDS))
            assertTrue("Missing model must return a failure", requireNotNull(result.get()).isFailure)
            assertFalse("Runtime must not report ready without a model", runtime.isReady())
        } finally {
            runtime.shutdown()
            root.deleteRecursively()
        }
    }

    @Test
    fun inferenceWithoutLoadedModelReturnsFailureInsteadOfCrashing() {
        val root = Files.createTempDirectory("mana-runtime-no-model").toFile()
        val runtime = LocalModelRuntime(File(root, "cache"))
        val completed = CountDownLatch(1)
        val result = AtomicReference<Result<Unit>?>(null)

        try {
            runtime.generate(
                prompt = "test",
                onChunk = {},
                callback = {
                    result.set(it)
                    completed.countDown()
                }
            )

            assertTrue("Inference callback did not complete", completed.await(5, TimeUnit.SECONDS))
            assertTrue("Inference without a model must return a failure", requireNotNull(result.get()).isFailure)
            assertFalse("Runtime must remain unavailable without a model", runtime.isReady())
        } finally {
            runtime.shutdown()
            root.deleteRecursively()
        }
    }

    @Test
    fun shutdownIsIdempotentAndRejectsFutureLoadsCleanly() {
        val root = Files.createTempDirectory("mana-runtime-shutdown").toFile()
        val runtime = LocalModelRuntime(File(root, "cache"))
        runtime.shutdown()
        runtime.shutdown()

        val completed = CountDownLatch(1)
        val result = AtomicReference<Result<String>?>(null)
        runtime.load(File(root, "unused.litertlm")) {
            result.set(it)
            completed.countDown()
        }

        assertTrue("Closed-runtime callback did not complete", completed.await(5, TimeUnit.SECONDS))
        assertTrue("A closed runtime must reject model loads", requireNotNull(result.get()).isFailure)
        root.deleteRecursively()
    }

    @Test
    fun queuedInferenceCancellationCompletesCallbackExactlyOnce() {
        val root = Files.createTempDirectory("mana-runtime-queued-cancel").toFile()
        val executor = Executors.newSingleThreadExecutor()
        val blockerStarted = CountDownLatch(1)
        val releaseBlocker = CountDownLatch(1)
        executor.execute {
            blockerStarted.countDown()
            releaseBlocker.await(5, TimeUnit.SECONDS)
        }
        assertTrue("Executor blocker did not start", blockerStarted.await(5, TimeUnit.SECONDS))

        val runtime = LocalModelRuntime(File(root, "cache"), executor = executor)
        val completed = CountDownLatch(1)
        val callbackCount = AtomicInteger(0)
        val result = AtomicReference<Result<Unit>?>(null)

        try {
            val cancellation = runtime.generate(
                prompt = "queued request",
                onChunk = {},
                callback = {
                    result.set(it)
                    callbackCount.incrementAndGet()
                    completed.countDown()
                }
            )
            cancellation.cancel()
            releaseBlocker.countDown()

            assertTrue("Cancelled queued request did not complete its callback", completed.await(5, TimeUnit.SECONDS))
            assertTrue("Cancelled queued request must report failure", requireNotNull(result.get()).isFailure)
            assertEquals("Cancellation callback must be delivered exactly once", 1, callbackCount.get())
            assertFalse("Runtime must remain unavailable without a model", runtime.isReady())
        } finally {
            releaseBlocker.countDown()
            runtime.shutdown()
            root.deleteRecursively()
        }
    }


    @Test
    fun shutdownRejectsQueuedInferenceBeforeItStarts() {
        val root = Files.createTempDirectory("mana-runtime-shutdown-queued").toFile()
        val executor = Executors.newSingleThreadExecutor()
        val blockerStarted = CountDownLatch(1)
        val releaseBlocker = CountDownLatch(1)
        executor.execute {
            blockerStarted.countDown()
            releaseBlocker.await(5, TimeUnit.SECONDS)
        }
        assertTrue("Executor blocker did not start", blockerStarted.await(5, TimeUnit.SECONDS))

        val runtime = LocalModelRuntime(File(root, "cache"), executor = executor)
        val completed = CountDownLatch(1)
        val result = AtomicReference<Result<Unit>?>(null)

        try {
            runtime.generate(
                prompt = "request queued before shutdown",
                onChunk = {},
                callback = {
                    result.set(it)
                    completed.countDown()
                }
            )
            runtime.shutdown()
            releaseBlocker.countDown()

            assertTrue("Shutdown did not complete queued request callback", completed.await(5, TimeUnit.SECONDS))
            assertTrue("Queued inference must fail after shutdown begins", requireNotNull(result.get()).isFailure)
            assertFalse("Runtime must not become ready after shutdown", runtime.isReady())
        } finally {
            releaseBlocker.countDown()
            runtime.shutdown()
            root.deleteRecursively()
        }
    }

}
