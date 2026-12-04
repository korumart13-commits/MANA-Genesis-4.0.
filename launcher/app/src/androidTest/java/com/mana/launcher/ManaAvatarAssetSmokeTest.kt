package com.mana.launcher

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaAvatarAssetSmokeTest {
    private val requiredAnimations = setOf(
        "Idle", "Speaking", "Happy", "Playful", "Listening", "Thinking",
        "Wave", "Walk", "Run", "Nod", "Laugh", "Dance", "Sit", "Surprised"
    )

    @Test
    fun allSixOutfitsArePackagedWithValidEmbeddedBuffersAndFourteenClips() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val variants = listOf(
            "mana_avatar_genesis.gltf",
            "mana_avatar_genesis_no_accessory.gltf",
            "mana_avatar_genesis_casual.gltf",
            "mana_avatar_genesis_casual_no_accessory.gltf",
            "mana_avatar_genesis_evening.gltf",
            "mana_avatar_genesis_evening_no_accessory.gltf"
        )

        variants.forEach { assetName ->
            val json = context.assets.open(assetName).bufferedReader().use { JSONObject(it.readText()) }
            assertEquals("2.0", json.getJSONObject("asset").getString("version"))

            val animations = json.getJSONArray("animations")
            val names = (0 until animations.length()).map { index ->
                animations.getJSONObject(index).getString("name")
            }.toSet()
            assertTrue("$assetName is missing clips: ${requiredAnimations - names}",
                names.containsAll(requiredAnimations))

            val buffer = json.getJSONArray("buffers").getJSONObject(0)
            val encoded = buffer.getString("uri").substringAfter(",")
            val decoded = Base64.decode(encoded, Base64.DEFAULT)
            assertEquals("$assetName embedded buffer length mismatch",
                buffer.getInt("byteLength"), decoded.size)
        }
    }

    @Test
    fun fullScreenAvatarPreviewLaunches() {
        val scenario = ActivityScenario.launch(ManaAvatarPreviewActivity::class.java)
        try {
            scenario.onActivity { activity ->
                assertNotNull(activity.window)
                assertNotNull(activity.window.decorView)
            }
        } finally {
            scenario.close()
        }
    }
}
