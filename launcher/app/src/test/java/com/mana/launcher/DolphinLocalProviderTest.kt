package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DolphinLocalProviderTest {
    @Test fun exposesDolphin29ModelIdentity() {
        val provider = DolphinLocalProvider()
        assertEquals("dolphin-2.9-local", provider.id)
        assertEquals("dphn/dolphin-2.9-llama3-8b", DolphinLocalProvider.MODEL_ID)
        assertEquals("GGUF", DolphinLocalProvider.MODEL_FORMAT)
        assertEquals("Q4_K_M", DolphinLocalProvider.RECOMMENDED_QUANTIZATION)
    }

    @Test fun refusesNonLoopbackEndpoints() {
        assertThrows(IllegalArgumentException::class.java) {
            DolphinLocalProvider("http://example.com:8080")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DolphinLocalProvider("https://127.0.0.1:8080")
        }
    }

    @Test fun acceptsLocalhostAndLoopbackOnly() {
        assertEquals("dolphin-2.9-local", DolphinLocalProvider("http://localhost:8080").id)
        assertEquals("dolphin-2.9-local", DolphinLocalProvider("http://127.0.0.1:8080").id)
    }
}
