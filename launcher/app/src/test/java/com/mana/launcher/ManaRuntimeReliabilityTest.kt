package com.mana.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class LocalModelRuntimeFailureTest {
    private fun loadResult(runtime: LocalModelRuntime, model: File): Result<String> {
        val completed = CountDownLatch(1)
        val result = AtomicReference<Result<String>?>(null)
        runtime.load(model) {
            result.set(it)
            completed.countDown()
        }
        assertTrue("Model-load callback did not complete", completed.await(5, TimeUnit.SECONDS))
        return requireNotNull(result.get())
    }

    @Test
    fun missingModelReturnsFailureWithoutMarkingRuntimeReady() {
        val root = Files.createTempDirectory("mana-runtime-missing-model").toFile()
        val runtime = LocalModelRuntime(File(root, "cache"))
        try {
            assertTrue(loadResult(runtime, File(root, "missing.litertlm")).isFailure)
            assertFalse(runtime.isReady())
        } finally {
            runtime.shutdown()
            root.deleteRecursively()
        }
    }

    @Test
    fun emptyModelAndWrongExtensionAreRejectedBeforeNativeInitialization() {
        val root = Files.createTempDirectory("mana-runtime-invalid-model").toFile()
        val runtime = LocalModelRuntime(File(root, "cache"))
        val empty = File(root, "empty.litertlm").apply { createNewFile() }
        val wrongExtension = File(root, "model.bin").apply { writeText("not a LiteRT-LM model") }
        try {
            assertTrue(loadResult(runtime, empty).isFailure)
            assertTrue(loadResult(runtime, wrongExtension).isFailure)
            assertFalse(runtime.isReady())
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
            assertTrue(requireNotNull(result.get()).isFailure)
            assertFalse(runtime.isReady())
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
        try {
            assertTrue(loadResult(runtime, File(root, "unused.litertlm")).isFailure)
        } finally {
            root.deleteRecursively()
        }
    }
}

class ManaSavedModelStartupResolverTest {
    @Test
    fun verifiedModelTakesPriorityAndSkipsDownloadQuery() {
        val verified = File("verified.litertlm")
        var downloadQueried = false
        var fallbackQueried = false

        val result = resolveSavedModelForStartup(
            verifiedSavedModel = { verified },
            completedDownload = { downloadQueried = true; null },
            fallbackModel = { fallbackQueried = true; null }
        )

        assertSame(verified, result)
        assertFalse(downloadQueried)
        assertFalse(fallbackQueried)
    }

    @Test
    fun completedDownloadIsVerifiedBeforeLegacyFallback() {
        val completed = File("completed.litertlm")
        var fallbackQueried = false

        val result = resolveSavedModelForStartup(
            verifiedSavedModel = { null },
            completedDownload = { completed },
            fallbackModel = { fallbackQueried = true; File("legacy.litertlm") }
        )

        assertSame(completed, result)
        assertFalse(fallbackQueried)
    }

    @Test
    fun legacySelectedModelIsUsedOnlyWhenCatalogHasNoModel() {
        val fallback = File("legacy.litertlm")

        val result = resolveSavedModelForStartup(
            verifiedSavedModel = { null },
            completedDownload = { null },
            fallbackModel = { fallback }
        )

        assertSame(fallback, result)
    }
}
