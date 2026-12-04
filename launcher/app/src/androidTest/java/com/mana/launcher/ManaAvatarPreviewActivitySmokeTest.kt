package com.mana.launcher

import android.content.Intent
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaAvatarPreviewActivitySmokeTest {
    @Test fun avatarExpressionsResolveToTheSameAnimationAcrossAllViews() {
        assertEquals("Idle", ManaAvatarState.animationFor(speaking = false, expression = 0))
        assertEquals("Happy", ManaAvatarState.animationFor(speaking = false, expression = 1))
        assertEquals("Playful", ManaAvatarState.animationFor(speaking = false, expression = 2))
        assertEquals("Speaking", ManaAvatarState.animationFor(speaking = false, expression = 3))
        assertEquals("Speaking", ManaAvatarState.animationFor(speaking = true, expression = 0))
        assertEquals("Speaking", ManaAvatarState.animationFor(speaking = true, expression = 1))
        assertEquals("Speaking", ManaAvatarState.animationFor(speaking = true, expression = 2))
        assertEquals("Speaking", ManaAvatarState.animationFor(speaking = true, expression = 3))
    }

    @Test fun wardrobeSelectorMapsEveryOutfitAndAccessoryCombination() {
        assertEquals("mana_avatar_genesis.gltf", ManaAvatarAssetSelector.assetName(0, true))
        assertEquals("mana_avatar_genesis_no_accessory.gltf", ManaAvatarAssetSelector.assetName(0, false))
        assertEquals("mana_avatar_genesis_casual.gltf", ManaAvatarAssetSelector.assetName(1, true))
        assertEquals("mana_avatar_genesis_casual_no_accessory.gltf", ManaAvatarAssetSelector.assetName(1, false))
        assertEquals("mana_avatar_genesis_evening.gltf", ManaAvatarAssetSelector.assetName(2, true))
        assertEquals("mana_avatar_genesis_evening_no_accessory.gltf", ManaAvatarAssetSelector.assetName(2, false))
        assertEquals("mana_avatar_genesis.gltf", ManaAvatarAssetSelector.assetName(-1, true))
        assertEquals("mana_avatar_genesis.gltf", ManaAvatarAssetSelector.assetName(99, true))
    }

    @Test fun allWardrobeAssetsContainTheArticulatedFullBodyRigAndAnimationTracks() {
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
        val requiredRigNodes = setOf(
            "mana_rig_root", "mana_torso_rig", "mana_head_rig",
            "mana_shoulder_left", "mana_shoulder_right",
            "mana_elbow_left", "mana_elbow_right",
            "mana_wrist_left", "mana_wrist_right",
            "mana_hip_left", "mana_hip_right",
            "mana_knee_left", "mana_knee_right",
            "mana_ankle_left", "mana_ankle_right"
        )
        val expectedAnimationTargets = mapOf(
            "Idle" to setOf("mana_torso_rig", "mana_head_rig", "mana_shoulder_left", "mana_shoulder_right", "mana_hip_left", "mana_hip_right"),
            "Speaking" to setOf("mana_head_rig", "mana_shoulder_left", "mana_shoulder_right", "mana_elbow_left", "mana_elbow_right"),
            "Happy" to setOf("mana_head_rig", "mana_torso_rig", "mana_shoulder_left", "mana_shoulder_right", "mana_elbow_left", "mana_elbow_right"),
            "Playful" to setOf("mana_head_rig", "mana_shoulder_right", "mana_wrist_right")
        )

        assets.forEach { assetName ->
            val document = context.assets.open(assetName).bufferedReader().use {
                JSONObject(it.readText())
            }
            assertEquals("$assetName must use glTF 2.0", "2.0",
                document.getJSONObject("asset").getString("version"))

            val nodes = document.getJSONArray("nodes")
            assertEquals("$assetName must include original model plus articulated joints", 78, nodes.length())
            val nodeIndices = (0 until nodes.length()).associate { index ->
                nodes.getJSONObject(index).getString("name") to index
            }
            requiredRigNodes.forEach { name ->
                assertNotNull("$assetName is missing rig node $name", nodeIndices[name])
            }

            fun childNames(parentName: String): Set<String> {
                val parent = nodes.getJSONObject(nodeIndices.getValue(parentName))
                val childIndices = parent.optJSONArray("children") ?: return emptySet()
                return (0 until childIndices.length()).map { child ->
                    nodes.getJSONObject(childIndices.getInt(child)).getString("name")
                }.toSet()
            }
            val sceneRoots = document.getJSONArray("scenes").getJSONObject(0).getJSONArray("nodes")
            assertEquals("$assetName must expose one rig root in the active scene",
                setOf("mana_rig_root"),
                (0 until sceneRoots.length()).map { index ->
                    nodes.getJSONObject(sceneRoots.getInt(index)).getString("name")
                }.toSet())
            val visitedNodes = mutableSetOf<Int>()
            val visitingNodes = mutableSetOf<Int>()
            fun visitNode(index: Int) {
                assertTrue("$assetName contains an invalid node index $index", index in 0 until nodes.length())
                assertTrue("$assetName contains a node cycle at $index", visitingNodes.add(index))
                assertTrue("$assetName gives node $index multiple parents", visitedNodes.add(index))
                val children = nodes.getJSONObject(index).optJSONArray("children")
                if (children != null) {
                    for (childIndex in 0 until children.length()) visitNode(children.getInt(childIndex))
                }
                visitingNodes.remove(index)
            }
            for (rootIndex in 0 until sceneRoots.length()) visitNode(sceneRoots.getInt(rootIndex))
            assertEquals("$assetName must keep every node connected to the active scene", nodes.length(), visitedNodes.size)
            assertTrue("$assetName torso must parent the head, shoulders and hips",
                childNames("mana_torso_rig").containsAll(
                    setOf("mana_head_rig", "mana_shoulder_left", "mana_shoulder_right", "mana_hip_left", "mana_hip_right")
                ))
            assertTrue("$assetName left arm must be a connected shoulder -> upper arm -> elbow -> forearm/wrist chain",
                childNames("mana_shoulder_left").contains("mana_upper_arm_left") &&
                    childNames("mana_upper_arm_left").contains("mana_elbow_left") &&
                    childNames("mana_elbow_left").containsAll(setOf("mana_forearm_left", "mana_wrist_left")) &&
                    childNames("mana_wrist_left").contains("mana_hand_left"))
            assertTrue("$assetName right arm must be a connected shoulder -> upper arm -> elbow -> forearm/wrist chain",
                childNames("mana_shoulder_right").contains("mana_upper_arm_right") &&
                    childNames("mana_upper_arm_right").contains("mana_elbow_right") &&
                    childNames("mana_elbow_right").containsAll(setOf("mana_forearm_right", "mana_wrist_right")) &&
                    childNames("mana_wrist_right").contains("mana_hand_right"))
            assertTrue("$assetName left leg must be a connected hip -> leg -> knee -> shin -> ankle chain",
                childNames("mana_hip_left").contains("mana_leg_left") &&
                    childNames("mana_leg_left").contains("mana_knee_left") &&
                    childNames("mana_knee_left").contains("mana_shin_left") &&
                    childNames("mana_shin_left").contains("mana_ankle_left") &&
                    childNames("mana_ankle_left").containsAll(setOf("mana_boot_left", "mana_boot_cuff_left")))
            assertTrue("$assetName right leg must be a connected hip -> leg -> knee -> shin -> ankle chain",
                childNames("mana_hip_right").contains("mana_leg_right") &&
                    childNames("mana_leg_right").contains("mana_knee_right") &&
                    childNames("mana_knee_right").contains("mana_shin_right") &&
                    childNames("mana_shin_right").contains("mana_ankle_right") &&
                    childNames("mana_ankle_right").containsAll(setOf("mana_boot_right", "mana_boot_cuff_right")))

            val meshes = document.getJSONArray("meshes")
            assertTrue("$assetName lost body/hair/face meshes", meshes.length() >= 20)
            val meshNames = (0 until meshes.length()).map { meshes.getJSONObject(it).getString("name") }.toSet()
            assertTrue("$assetName lost sculpted hair or face geometry",
                meshNames.containsAll(setOf(
                    "MANA_Sculpted_BackHair", "MANA_Sculpted_LeftSideLock",
                    "MANA_Sculpted_RightSideLock", "MANA_Sculpted_HairCap",
                    "MANA_Sculpted_LeftFringe", "MANA_Sculpted_CenterFringe",
                    "MANA_Sculpted_RightFringe", "MANA_Sculpted_Face"
                )))
            assertTrue("$assetName must retain its PBR materials", document.getJSONArray("materials").length() >= 12)

            val animations = document.getJSONArray("animations")
            val namedAnimations = (0 until animations.length()).associate { index ->
                val animation = animations.getJSONObject(index)
                animation.getString("name") to animation
            }
            assertTrue("$assetName is missing animation clips: \${expectedClips - namedAnimations.keys}",
                namedAnimations.keys.containsAll(expectedClips))
            expectedClips.forEach { clip ->
                val animation = namedAnimations.getValue(clip)
                val channels = animation.getJSONArray("channels")
                assertTrue("$assetName/$clip must animate multiple body parts", channels.length() >= 6)
                val targets = (0 until channels.length()).map { channelIndex ->
                    val target = channels.getJSONObject(channelIndex).getJSONObject("target")
                    nodes.getJSONObject(target.getInt("node")).getString("name")
                }.toSet()
                assertTrue("$assetName/$clip is missing body animation tracks: \${expectedAnimationTargets.getValue(clip) - targets}",
                    targets.containsAll(expectedAnimationTargets.getValue(clip)))
            }

            val extras = document.getJSONObject("asset").getJSONObject("extras")
            assertEquals("$assetName must declare the transform-driven articulation contract",
                "hierarchical-transform-v1", extras.getString("manaAvatarRig"))
            assertEquals("$assetName must declare the exact animation channel count", 34,
                extras.getInt("manaAnimationChannels"))
            assertEquals("$assetName must not claim weighted skin deformation",
                "not-weighted", extras.getString("manaSkinning"))

            val buffers = document.getJSONArray("buffers")
            for (bufferIndex in 0 until buffers.length()) {
                val buffer = buffers.getJSONObject(bufferIndex)
                val encoded = buffer.getString("uri").substringAfter("base64,")
                val decoded = Base64.decode(encoded, Base64.DEFAULT)
                assertEquals("$assetName buffer $bufferIndex byteLength mismatch",
                    buffer.getInt("byteLength"), decoded.size)
            }
            val bufferViews = document.getJSONArray("bufferViews")
            for (viewIndex in 0 until bufferViews.length()) {
                val view = bufferViews.getJSONObject(viewIndex)
                val bufferIndex = view.getInt("buffer")
                assertTrue("$assetName bufferView $viewIndex references a missing buffer",
                    bufferIndex in 0 until buffers.length())
                assertTrue("$assetName bufferView $viewIndex exceeds its buffer",
                    view.getInt("byteOffset") + view.getInt("byteLength") <=
                        buffers.getJSONObject(bufferIndex).getInt("byteLength"))
            }
            val accessors = document.getJSONArray("accessors")
            for (accessorIndex in 0 until accessors.length()) {
                val viewIndex = accessors.getJSONObject(accessorIndex).getInt("bufferView")
                assertTrue("$assetName accessor $accessorIndex references a missing bufferView",
                    viewIndex in 0 until bufferViews.length())
            }
            for (animationIndex in 0 until animations.length()) {
                val animation = animations.getJSONObject(animationIndex)
                val samplers = animation.getJSONArray("samplers")
                val channels = animation.getJSONArray("channels")
                for (samplerIndex in 0 until samplers.length()) {
                    val sampler = samplers.getJSONObject(samplerIndex)
                    val inputIndex = sampler.getInt("input")
                    val outputIndex = sampler.getInt("output")
                    val inputAccessor = accessors.getJSONObject(inputIndex)
                    val outputAccessor = accessors.getJSONObject(outputIndex)
                    assertEquals("$assetName/$animationIndex sampler $samplerIndex keyframe count mismatch",
                        inputAccessor.getInt("count"), outputAccessor.getInt("count"))
                    assertEquals("$assetName/$animationIndex time accessor must be SCALAR",
                        "SCALAR", inputAccessor.getString("type"))
                }
                for (channelIndex in 0 until channels.length()) {
                    val channel = channels.getJSONObject(channelIndex)
                    val samplerIndex = channel.getInt("sampler")
                    assertTrue("$assetName has a channel with an invalid sampler",
                        samplerIndex in 0 until samplers.length())
                    val target = channel.getJSONObject("target")
                    assertTrue("$assetName has a channel with an invalid target node",
                        target.getInt("node") in 0 until nodes.length())
                    val outputIndex = samplers.getJSONObject(samplerIndex).getInt("output")
                    val expectedType = when (target.getString("path")) {
                        "rotation" -> "VEC4"
                        "translation", "scale" -> "VEC3"
                        else -> null
                    }
                    if (expectedType != null) {
                        assertEquals("$assetName/$animationIndex channel output type mismatch",
                            expectedType, accessors.getJSONObject(outputIndex).getString("type"))
                    }
                }
            }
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
