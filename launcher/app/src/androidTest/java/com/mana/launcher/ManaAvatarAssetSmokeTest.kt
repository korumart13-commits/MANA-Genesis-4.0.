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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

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

            val bufferViews = json.getJSONArray("bufferViews")
            val accessors = json.getJSONArray("accessors")
            val littleEndian = ByteBuffer.wrap(decoded).order(ByteOrder.LITTLE_ENDIAN)
            for (animationIndex in 0 until animations.length()) {
                val animation = animations.getJSONObject(animationIndex)
                val samplers = animation.getJSONArray("samplers")
                val channels = animation.getJSONArray("channels")
                for (channelIndex in 0 until channels.length()) {
                    val channel = channels.getJSONObject(channelIndex)
                    val target = channel.getJSONObject("target")
                    if (target.optString("path") != "rotation") continue
                    val sampler = samplers.getJSONObject(channel.getInt("sampler"))
                    val accessor = accessors.getJSONObject(sampler.getInt("output"))
                    assertEquals("$assetName rotation output must be VEC4", "VEC4",
                        accessor.getString("type"))
                    assertEquals("$assetName rotation output must be FLOAT", 5126,
                        accessor.getInt("componentType"))
                    val view = bufferViews.getJSONObject(accessor.getInt("bufferView"))
                    val stride = view.optInt("byteStride", 16)
                    val start = view.optInt("byteOffset", 0) + accessor.optInt("byteOffset", 0)
                    for (keyIndex in 0 until accessor.getInt("count")) {
                        val offset = start + keyIndex * stride
                        val x = littleEndian.getFloat(offset)
                        val y = littleEndian.getFloat(offset + 4)
                        val z = littleEndian.getFloat(offset + 8)
                        val w = littleEndian.getFloat(offset + 12)
                        val length = sqrt(x * x + y * y + z * z + w * w)
                        assertTrue("$assetName has a non-normalized rotation quaternion",
                            abs(length - 1f) <= 1e-3f)
                    }
                }
            }

            val nodes = json.getJSONArray("nodes")
            val headIndex = (0 until nodes.length()).firstOrNull { index ->
                nodes.getJSONObject(index).optString("name") == "head"
            }
            assertNotNull("$assetName has no head node", headIndex)
            val headChildren = nodes.getJSONObject(requireNotNull(headIndex)).getJSONArray("children")
            val headJointIds = (0 until headChildren.length()).map { headChildren.getInt(it) }
                .filter { !nodes.getJSONObject(it).optString("name").endsWith("_skinned_mesh") }.toSet()
            assertEquals("$assetName head joint count", 26, headJointIds.size)
            val childIds = (0 until headChildren.length()).map { headChildren.getInt(it) }.toSet()
            val childNames = headJointIds.map { nodes.getJSONObject(it).getString("name") }.toSet()
            val requiredHeadParts = setOf(
                "hair_back", "hair_left_lock", "hair_right_lock", "hair_left_glint",
                "hair_right_glint", "ear_left", "ear_right", "hair_cap", "fringe_left",
                "fringe_center", "fringe_right", "ornament", "eye_left_white",
                "eye_right_white", "iris_left", "iris_right", "pupil_left", "pupil_right",
                "eye_glint_left", "eye_glint_right", "brow_left", "brow_right",
                "nose", "mouth", "blush_left", "blush_right"
            )
            assertTrue("$assetName has detached face/hair nodes", childNames.containsAll(requiredHeadParts))
            val bodyRootIndex = (0 until nodes.length()).firstOrNull { index ->
                nodes.getJSONObject(index).optString("name") == "upper_body"
            }
            assertNotNull("$assetName has no upper_body root", bodyRootIndex)
            val rootIndex = requireNotNull(bodyRootIndex)
            val bodyChildren = nodes.getJSONObject(rootIndex).getJSONArray("children")
            val bodyJointIds = (0 until bodyChildren.length()).map { bodyChildren.getInt(it) }
                .filter { !nodes.getJSONObject(it).optString("name").endsWith("_skinned_mesh") }.toSet()
            assertEquals("$assetName body joint count", 22, bodyJointIds.size)
            assertTrue("$assetName head is not attached to upper_body", bodyJointIds.contains(requireNotNull(headIndex)))
            assertEquals("$assetName node count", 99, nodes.length())
            val skins = json.getJSONArray("skins")
            assertEquals("$assetName skin binding count", 49, skins.length())
            val skinnedNodes = (0 until nodes.length()).filter {
                nodes.getJSONObject(it).optString("name").endsWith("_skinned_mesh")
            }
            assertEquals("$assetName skinned mesh node count", 49, skinnedNodes.size)
            skinnedNodes.forEach { meshNodeIndex ->
                val meshNode = nodes.getJSONObject(meshNodeIndex)
                val skin = skins.getJSONObject(meshNode.getInt("skin"))
                val jointIndex = skin.getJSONArray("joints").getInt(0)
                assertEquals("$assetName mesh is not bound to its matching joint",
                    meshNode.getString("name").removeSuffix("_skinned_mesh"),
                    nodes.getJSONObject(jointIndex).getString("name"))
                val primitive = json.getJSONArray("meshes").getJSONObject(meshNode.getInt("mesh"))
                    .getJSONArray("primitives").getJSONObject(0)
                val attrs = primitive.getJSONObject("attributes")
                assertTrue("$assetName missing JOINTS_0", attrs.has("JOINTS_0"))
                assertTrue("$assetName missing WEIGHTS_0", attrs.has("WEIGHTS_0"))
            }
            val totalChannels = (0 until animations.length()).sumOf { index ->
                animations.getJSONObject(index).getJSONArray("channels").length()
            }
            assertEquals("$assetName animation channel count", 78, totalChannels)

            val avatarRootIndex = (0 until nodes.length()).firstOrNull { index ->
                nodes.getJSONObject(index).optString("name") == "mana_avatar_root"
            }
            assertNotNull("$assetName has no scene root", avatarRootIndex)
            val sceneRoots = json.getJSONArray("scenes").getJSONObject(0).getJSONArray("nodes")
            val rootIds = (0 until sceneRoots.length()).map { sceneRoots.getInt(it) }.toSet()
            assertEquals("$assetName must have one mana_avatar_root scene root",
                setOf(requireNotNull(avatarRootIndex)), rootIds)
            assertTrue("$assetName head children are duplicated as scene roots", childIds.intersect(rootIds).isEmpty())

            val parentCounts = IntArray(nodes.length())
            for (parentIndex in 0 until nodes.length()) {
                val children = nodes.getJSONObject(parentIndex).optJSONArray("children") ?: continue
                for (index in 0 until children.length()) {
                    val childIndex = children.getInt(index)
                    assertTrue("$assetName has an invalid child index", childIndex in 0 until nodes.length())
                    parentCounts[childIndex] += 1
                    assertEquals("$assetName node $childIndex has multiple parents", 1, parentCounts[childIndex])
                }
            }
            assertEquals("$assetName avatar root has a parent", 0, parentCounts[requireNotNull(avatarRootIndex)])
            for (index in 0 until nodes.length()) {
                if (index != avatarRootIndex) {
                    assertEquals("$assetName node $index is detached", 1, parentCounts[index])
                }
            }

            val visited = mutableSetOf<Int>()
            val pending = mutableListOf(requireNotNull(avatarRootIndex))
            while (pending.isNotEmpty()) {
                val current = pending.removeAt(pending.lastIndex)
                assertTrue("$assetName hierarchy has a cycle or duplicate node $current", visited.add(current))
                val children = nodes.getJSONObject(current).optJSONArray("children") ?: continue
                for (index in 0 until children.length()) pending.add(children.getInt(index))
            }
            assertEquals("$assetName has unreachable nodes", nodes.length(), visited.size)
        }
    }

    @Test
    fun launcherEntryActivityLaunchesWithoutStartingThe3dRenderer() {
        // Keep the API-level startup smoke test focused on the lightweight launcher entrypoint.
        // SceneView/Filament rendering is validated separately so software-rendered CI emulators
        // do not conflate GPU initialization latency with application process startup.
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity { activity ->
                assertNotNull(activity.window)
                assertNotNull(activity.window.decorView)
                assertNotNull(activity.findViewById<android.view.View>(android.R.id.content))
            }
        } finally {
            scenario.close()
        }
    }
}
