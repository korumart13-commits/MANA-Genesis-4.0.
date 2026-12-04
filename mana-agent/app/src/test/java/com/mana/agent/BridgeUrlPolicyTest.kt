package com.mana.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BridgeUrlPolicyTest {
    @Test fun acceptsHttpsRemoteBridge() {
        assertNull(BridgeUrlPolicy.validate("https://mana.example.net"))
    }

    @Test fun acceptsLocalDevelopmentBridge() {
        assertNull(BridgeUrlPolicy.validate("http://127.0.0.1:8765"))
        assertNull(BridgeUrlPolicy.validate("http://localhost:8765"))
    }

    @Test fun rejectsRemoteHttpBridge() {
        assertEquals(
            "Для удалённого сервера обязателен HTTPS. HTTP разрешён только для loopback.",
            BridgeUrlPolicy.validate("http://192.168.1.10:8765")
        )
    }

    @Test fun rejectsEmbeddedCredentialsQueryAndFragment() {
        assertEquals(
            "Логин, пароль, query и fragment в адресе запрещены.",
            BridgeUrlPolicy.validate("https://user:pass@mana.example.net")
        )
        assertEquals(
            "Логин, пароль, query и fragment в адресе запрещены.",
            BridgeUrlPolicy.validate("https://mana.example.net/?token=secret")
        )
    }
}
