package com.mana.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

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
}
