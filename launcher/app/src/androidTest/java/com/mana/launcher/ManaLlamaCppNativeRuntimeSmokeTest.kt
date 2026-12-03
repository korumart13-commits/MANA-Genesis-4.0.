package com.mana.launcher

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mana.os.core.JniManaLlamaCppRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Loads the packaged JNI + llama.cpp/GGML shared-library dependency graph on-device.
 * No model weights are required: an invalid empty path must be rejected by the JNI
 * entry point before llama.cpp attempts to open or allocate a model.
 */
@RunWith(AndroidJUnit4::class)
class ManaLlamaCppNativeRuntimeSmokeTest {
    @Test
    fun nativeLibrariesLoadAndJniEntryPointFailsClosedWithoutModel() {
        val runtime = JniManaLlamaCppRuntime()

        val failure = assertThrows(IllegalStateException::class.java) {
            runtime.loadModel("", contextSize = 512, threads = 1)
        }

        assertEquals("Invalid llama.cpp model configuration", failure.message)
    }
}
