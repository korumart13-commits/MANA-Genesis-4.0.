package com.mana.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaAndroidBaseSupportTest {
    @Test
    fun acceptsAndroidTenArm64AsThePortableBaseline() {
        assertTrue(ManaAndroidBaseSupport.isSupported(29, arrayOf("arm64-v8a")))
    }

    @Test
    fun acceptsPackagedX8664EmulatorAbi() {
        assertTrue(ManaAndroidBaseSupport.isSupported(36, arrayOf("x86_64")))
    }

    @Test
    fun rejectsAndroidNineEvenWhenAbiIsPackaged() {
        assertFalse(ManaAndroidBaseSupport.isSupported(28, arrayOf("arm64-v8a")))
    }

    @Test
    fun rejectsAbiThatIsNotPackaged() {
        assertFalse(ManaAndroidBaseSupport.isSupported(36, arrayOf("armeabi-v7a")))
    }

    @Test
    fun distinguishesTargetRmx5566FromOtherSupportedPhones() {
        assertTrue(
            ManaAndroidBaseSupport.isTargetRmx5566(
                "realme", "RMX5566", 36, arrayOf("arm64-v8a")
            )
        )
        assertFalse(
            ManaAndroidBaseSupport.isTargetRmx5566(
                "Google", "Pixel", 36, arrayOf("arm64-v8a")
            )
        )
    }

    @Test
    fun doesNotQualifyOtherApiOrNonArm64RmxAsTargetHardware() {
        assertFalse(
            ManaAndroidBaseSupport.isTargetRmx5566(
                "realme", "RMX5566", 35, arrayOf("arm64-v8a")
            )
        )
        assertFalse(
            ManaAndroidBaseSupport.isTargetRmx5566(
                "realme", "RMX5566", 36, arrayOf("x86_64")
            )
        )
    }
}
