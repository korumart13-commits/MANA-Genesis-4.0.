package com.mana.launcher

import com.mana.os.core.ManaModelArtifact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaLitertLmModelStoreTest {
    @Test
    fun primaryModelIsThePinnedGemma4E2bLiteRtLmArtifact() {
        assertEquals("Gemma 4 E2B IT", ManaLitertLmModelStore.MODEL_NAME)
        assertEquals("gemma-4-E2B-it.litertlm", ManaLitertLmModelStore.MODEL_FILE)
        assertEquals(2_588_147_712L, ManaLitertLmModelStore.MODEL_BYTES)
        assertEquals(
            "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            ManaLitertLmModelStore.MODEL_SHA256
        )
        assertTrue(ManaLitertLmModelStore.MODEL_URL.startsWith("https://huggingface.co/litert-community/"))
        assertEquals("MANA-XZ-FULL-ENGINE", ManaLitertLmModelStore.BUNDLE_ID)
        assertEquals(2, ManaLitertLmModelStore.BUNDLE_SCHEMA)
    }

    @Test
    fun fullEngineBundleUsesLiteRtLmArtifactTypeAndApacheLicense() {
        val artifact = ManaModelArtifact(
            id = ManaLitertLmModelStore.MODEL_ID,
            fileName = ManaLitertLmModelStore.MODEL_FILE,
            expectedBytes = ManaLitertLmModelStore.MODEL_BYTES,
            expectedSha256 = ManaLitertLmModelStore.MODEL_SHA256,
            licenseId = "Apache-2.0",
            licenseAccepted = true,
            maxBytes = 2_700_000_000L
        )
        assertTrue(artifact.fileName.endsWith(".litertlm"))
        assertEquals("Apache-2.0", artifact.licenseId)
        assertEquals(ManaLitertLmModelStore.MODEL_BYTES, artifact.expectedBytes)
    }
}
