package com.mana.launcher

import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * End-to-end local inference test: official Gemma weights -> LiteRT-LM -> MANA LocalModelRuntime
 * -> MANA Brain. Cloud fallback is explicitly disabled.
 */
@RunWith(AndroidJUnit4::class)
class GemmaLiteRtBrainIntegrationTest {
    @Test(timeout = 900_000)
    fun gemmaRespondsThroughLiteRtAndManaBrainWithoutCloud() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val privateModel = File(context.filesDir, "mana-models/selected-model.litertlm")
        val externalDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val externalModel = externalDownloads?.let { File(it, ManaModelCatalog.MODEL_FILE) }
        val model = when {
            privateModel.isFile -> privateModel
            externalModel?.isFile == true -> externalModel
            else -> throw AssertionError(
                "Gemma model file is missing from app-private staging and app-specific Downloads."
            )
        }

        assertTrue("Gemma model file is unreadable: ${model.absolutePath}", model.canRead())
        assertEquals("Gemma model file size mismatch", ManaModelCatalog.MODEL_SIZE, model.length())
        val actualSha256 = model.inputStream().buffered().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
        assertEquals("Gemma model SHA-256 mismatch", ManaModelCatalog.SHA256, actualSha256)

        // The CI emulator has no physical Adreno GPU; exercise the supported CPU path explicitly.
        val runtime = LocalModelRuntime(
            File(context.cacheDir, "mana-gemma-instrumentation-cache"),
            preferGpu = false,
            maxOutputTokens = 64
        )
        val loaded = CountDownLatch(1)
        val loadResult = AtomicReference<Result<String>?>(null)
        val bridge = ManaBrainBridge(runtime)

        try {
            runtime.load(model) {
                loadResult.set(it)
                loaded.countDown()
            }
            assertTrue("LiteRT-LM did not finish loading Gemma within 12 minutes", loaded.await(12, TimeUnit.MINUTES))
            val loadedName = requireNotNull(loadResult.get()).getOrThrow()
            assertTrue("LocalModelRuntime did not enter ready state", runtime.isReady())
            assertTrue("Expected CPU backend in emulator test", loadedName.contains("CPU"))

            val response = runBlocking {
                bridge.respondDetailed(
                    prompt = "Ответь одним коротким предложением: MANA готова.",
                    allowCloud = false,
                    sensitive = true
                )
            }
            assertTrue("MANA Brain used a cloud provider instead of the local model", response.local)
            assertEquals("local-runtime", response.provider)
            assertTrue("Gemma returned an empty response", response.text.isNotBlank())
        } finally {
            bridge.shutdown()
            runtime.shutdown()
        }
    }
}
