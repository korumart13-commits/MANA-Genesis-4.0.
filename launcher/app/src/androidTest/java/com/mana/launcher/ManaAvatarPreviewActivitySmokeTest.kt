package com.mana.launcher

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaAvatarPreviewActivitySmokeTest {
    @Test fun allWardrobeAssetsArePackagedWithFullBodyNodesAndExpressionClips() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val assets = listOf(
            "mana_avatar_genesis.gltf",
            "mana_avatar_genesis_no_accessory.gltf",
            "mana_avatar_genesis_casual.gltf",
            "mana_avatar_genesis_casual_no_accessory.gltf",
            "mana_avatar_genesis_evening.gltf",
            "mana_avatar_genesis_evening_no_accessory.gltf"
        )
        val expectedClips = setOf("Idle", "Speaking", "Happy", "Playful")

        assets.forEach { assetName ->
            val document = context.assets.open(assetName).bufferedReader().use {
                JSONObject(it.readText())
            }
            assertEquals("$assetName must use glTF 2.0", "2.0",
                document.getJSONObject("asset").getString("version"))
            assertTrue("$assetName must contain a full-body node hierarchy",
                document.getJSONArray("nodes").length() >= 30)
            val animations = document.getJSONArray("animations")
            val names = (0 until animations.length()).map { index ->
                animations.getJSONObject(index).getString("name")
            }.toSet()
            assertTrue("$assetName is missing avatar animation clips: ${expectedClips - names}",
                names.containsAll(expectedClips))
        }
    }

    @Test fun avatarStudioActivityLaunchesAsRealAndroidScreen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, ManaAvatarPreviewActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            assertTrue(activity is ManaAvatarPreviewActivity)
            instrumentation.waitForIdleSync()
        } finally {
            activity.finish()
        }
    }
}
