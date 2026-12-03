package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManaAppUpdatePolicyTest {
    private val signer = listOf("a".repeat(64))

    @Test
    fun acceptsOnlyNewerSamePackageSameSignerUpdate() {
        assertNull(
            ManaAppUpdatePolicy.validationError(
                installedPackage = "com.mana.launcher",
                installedVersion = 5,
                installedSignerDigests = signer,
                candidatePackage = "com.mana.launcher",
                candidateVersion = 6,
                candidateSignerDigests = signer
            )
        )
    }

    @Test
    fun rejectsDifferentPackage() {
        assertEquals(
            "Package ID не совпадает с установленной MANA.",
            ManaAppUpdatePolicy.validationError(
                "com.mana.launcher", 5, signer,
                "com.other.app", 6, signer
            )
        )
    }

    @Test
    fun rejectsSameOrOlderVersion() {
        assertEquals(
            "Версия APK не новее установленной версии.",
            ManaAppUpdatePolicy.validationError(
                "com.mana.launcher", 5, signer,
                "com.mana.launcher", 5, signer
            )
        )
    }

    @Test
    fun rejectsSignerMismatchAndMissingSigners() {
        assertEquals(
            "Сертификат APK не совпадает с установленной MANA; обновление заблокировано.",
            ManaAppUpdatePolicy.validationError(
                "com.mana.launcher", 5, signer,
                "com.mana.launcher", 6, listOf("b".repeat(64))
            )
        )
        assertEquals(
            "Не удалось получить сертификат подписи APK.",
            ManaAppUpdatePolicy.validationError(
                "com.mana.launcher", 5, emptyList(),
                "com.mana.launcher", 6, signer
            )
        )
    }
}
