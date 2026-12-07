package com.mana.os.core

import java.nio.file.Files
import java.time.Instant
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManaSecurityServiceTest {
    private val capability = SecurityCapability("mana.diary", "user.diary", SecurityAction.READ)

    @Test fun deniesByDefaultAndAudits() {
        val service = ManaSecurityService()
        val decision = service.authorize(capability)
        assertEquals(SecurityEffect.DENY, decision.effect)
        assertTrue(decision.reason.contains("default deny"))
        assertEquals(1, service.auditSnapshot().size)
    }

    @Test fun allowsOnlyMatchingExplicitGrant() {
        val service = ManaSecurityService()
        service.grant(SecurityGrant(capability))
        assertEquals(SecurityEffect.ALLOW, service.authorize(capability).effect)
        assertEquals(SecurityEffect.DENY,
            service.authorize(capability.copy(action = SecurityAction.SHARE)).effect)
    }

    @Test fun revokeAndExplicitDenyTakeEffect() {
        val service = ManaSecurityService()
        service.grant(SecurityGrant(capability))
        service.revoke(capability)
        assertEquals(SecurityEffect.DENY, service.authorize(capability).effect)
        service.grant(SecurityGrant(capability))
        service.deny(capability)
        assertEquals(SecurityEffect.DENY, service.authorize(capability).effect)
    }

    @Test fun expiredGrantIsRemoved() {
        val service = ManaSecurityService()
        service.grant(SecurityGrant(capability, Instant.parse("2026-01-01T00:00:00Z")))
        val result = service.authorize(capability, now = Instant.parse("2026-01-02T00:00:00Z"))
        assertEquals(SecurityEffect.DENY, result.effect)
        assertTrue(result.reason.contains("expired"))
        assertFalse(service.auditSnapshot().isEmpty())
    }

    @Test fun secretDataCannotBeSharedOrDeletedEvenWithGrant() {
        val service = ManaSecurityService()
        val share = capability.copy(action = SecurityAction.SHARE)
        val delete = capability.copy(action = SecurityAction.DELETE)
        service.grant(SecurityGrant(share))
        service.grant(SecurityGrant(delete))
        assertEquals(SecurityEffect.DENY,
            service.authorize(share, DataSensitivity.SECRET).effect)
        assertEquals(SecurityEffect.DENY,
            service.authorize(delete, DataSensitivity.SECRET).effect)
    }
    @Test fun encryptedGrantSurvivesServiceRecreationWithoutPlaintextOnDisk() {
        val directory = Files.createTempDirectory("mana-security-test").toFile()
        try {
            val file = java.io.File(directory, "security.bin")
            val keyProvider = ManaSecretKeyProvider { _ ->
                SecretKeySpec(ByteArray(32) { index -> (index + 1).toByte() }, "AES")
            }
            val store = EncryptedFileManaSecurityStore(file, keyProvider)
            val first = ManaSecurityService(store)
            first.grant(SecurityGrant(capability))

            val bytes = file.readBytes()
            assertFalse(String(bytes, Charsets.ISO_8859_1).contains("user.diary"))

            val restored = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            assertEquals(SecurityEffect.ALLOW, restored.authorize(capability).effect)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun explicitDenialSurvivesRestartAndGrantClearsIt() {
        val directory = Files.createTempDirectory("mana-security-deny-test").toFile()
        try {
            val file = java.io.File(directory, "security.bin")
            val keyProvider = ManaSecretKeyProvider { _ ->
                SecretKeySpec(ByteArray(32) { index -> (index + 7).toByte() }, "AES")
            }
            ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider)).deny(capability)

            val restored = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            val denied = restored.authorize(capability)
            assertEquals(SecurityEffect.DENY, denied.effect)
            assertTrue(denied.reason.contains("Explicitly denied"))

            restored.grant(SecurityGrant(capability))
            val afterGrant = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            assertEquals(SecurityEffect.ALLOW, afterGrant.authorize(capability).effect)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun expiredPersistentGrantIsRemovedFromEncryptedStore() {
        val directory = Files.createTempDirectory("mana-security-expiry-test").toFile()
        try {
            val file = java.io.File(directory, "security.bin")
            val keyProvider = ManaSecretKeyProvider { _ ->
                SecretKeySpec(ByteArray(32) { index -> (index + 13).toByte() }, "AES")
            }
            val expiredAt = Instant.parse("2026-01-01T00:00:00Z")
            ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
                .grant(SecurityGrant(capability, expiredAt))

            val now = Instant.parse("2026-01-02T00:00:00Z")
            val restored = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            val result = restored.authorize(capability, now = now)
            assertEquals(SecurityEffect.DENY, result.effect)
            assertTrue(result.reason.contains("expired"))

            val afterExpiry = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            val deniedAgain = afterExpiry.authorize(capability, now = now)
            assertEquals(SecurityEffect.DENY, deniedAgain.effect)
            assertTrue(deniedAgain.reason.contains("Explicitly denied"))
            assertFalse(afterExpiry.ensureGrant(SecurityGrant(capability)))
            assertEquals(SecurityEffect.DENY, afterExpiry.authorize(capability, now = now).effect)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun corruptedEncryptedPolicyFailsClosed() {
        val directory = Files.createTempDirectory("mana-security-corrupt-test").toFile()
        try {
            val file = java.io.File(directory, "security.bin")
            val keyProvider = ManaSecretKeyProvider { _ ->
                SecretKeySpec(ByteArray(32) { index -> (index + 17).toByte() }, "AES")
            }
            val store = EncryptedFileManaSecurityStore(file, keyProvider)
            ManaSecurityService(store).grant(SecurityGrant(capability))
            val damaged = file.readBytes()
            damaged[damaged.lastIndex] = (damaged.last().toInt() xor 0x40).toByte()
            file.writeBytes(damaged)

            val restored = runCatching { ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider)) }
            assertTrue(restored.isFailure)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun registrationDefaultDoesNotUndoExplicitDenialAcrossRestart() {
        val directory = Files.createTempDirectory("mana-security-default-deny-test").toFile()
        try {
            val file = java.io.File(directory, "security.bin")
            val keyProvider = ManaSecretKeyProvider { _ ->
                SecretKeySpec(ByteArray(32) { index -> (index + 23).toByte() }, "AES")
            }
            val first = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            first.deny(capability)

            val afterRestart = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            assertFalse(afterRestart.ensureGrant(SecurityGrant(capability)))
            assertEquals(SecurityEffect.DENY, afterRestart.authorize(capability).effect)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun registrationDefaultCreatesOnlyMissingGrant() {
        val service = ManaSecurityService()
        assertTrue(service.ensureGrant(SecurityGrant(capability)))
        assertFalse(service.ensureGrant(SecurityGrant(capability)))
        assertEquals(SecurityEffect.ALLOW, service.authorize(capability).effect)
    }

    @Test fun revokeCreatesPersistentTombstoneAgainstRegistrationDefaults() {
        val directory = Files.createTempDirectory("mana-security-revoke-test").toFile()
        try {
            val file = java.io.File(directory, "security.bin")
            val keyProvider = ManaSecretKeyProvider { _ ->
                SecretKeySpec(ByteArray(32) { index -> (index + 29).toByte() }, "AES")
            }
            val first = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            first.grant(SecurityGrant(capability))
            first.revoke(capability)

            val afterRestart = ManaSecurityService(EncryptedFileManaSecurityStore(file, keyProvider))
            assertFalse(afterRestart.ensureGrant(SecurityGrant(capability)))
            assertEquals(SecurityEffect.DENY, afterRestart.authorize(capability).effect)
        } finally {
            directory.deleteRecursively()
        }
    }

}
