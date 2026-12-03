package com.mana.launcher

/**
 * Pure compatibility policy for the portable MANA app.
 *
 * The Android core app targets API 29+ on ABIs actually packaged by Gradle.
 * RMX5566 is a preferred physical qualification profile, not a gate for the
 * universal launcher/runtime.
 */
internal object ManaAndroidBaseSupport {
    fun isSupported(apiLevel: Int, supportedAbis: Array<out String>): Boolean =
        apiLevel >= MIN_API_LEVEL && supportedAbis.any { abi ->
            abi.equals("arm64-v8a", ignoreCase = true) ||
                abi.equals("x86_64", ignoreCase = true)
        }

    fun isTargetRmx5566(
        manufacturer: String,
        model: String,
        apiLevel: Int,
        supportedAbis: Array<out String>
    ): Boolean =
        manufacturer.equals("realme", ignoreCase = true) &&
            model.contains("RMX5566", ignoreCase = true) &&
            apiLevel == TARGET_API_LEVEL &&
            supportedAbis.any { it.equals("arm64-v8a", ignoreCase = true) }

    const val MIN_API_LEVEL = 29
    const val TARGET_API_LEVEL = 36
}
