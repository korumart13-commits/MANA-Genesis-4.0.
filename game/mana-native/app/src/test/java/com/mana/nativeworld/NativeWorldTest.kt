package com.mana.nativeworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeWorldTest {
    @Test
    fun worldUsesTheRequestedLargeWorldScale() {
        assertEquals(190_000f, NativeWorld.WORLD_SIZE, 0f)
        assertEquals(2_969, NativeWorld.CHUNKS_PER_SIDE)
    }

    @Test
    fun movementNeverLeavesWorldBounds() {
        val world = NativeWorld()
        world.playerX = 1.1f
        world.playerZ = 1.1f

        repeat(20) { world.move(forward = 1f, strafe = -1f, delta = 1f) }

        assertTrue(world.playerX >= 1f && world.playerX <= NativeWorld.WORLD_SIZE - 1f)
        assertTrue(world.playerZ >= 1f && world.playerZ <= NativeWorld.WORLD_SIZE - 1f)
    }

    @Test
    fun jumpRequiresGroundedStateAndConsumesStaminaOnce() {
        val world = NativeWorld()
        val before = world.stamina

        assertTrue(world.jump())
        assertFalse(world.grounded)
        assertEquals(before - 2f, world.stamina, 0.001f)
        assertFalse(world.jump())
    }

    @Test
    fun creativePlacementDoesNotConsumeInventory() {
        val world = NativeWorld()
        world.creativeMode = true
        world.inventory["plank"] = 3

        val result = world.placeFromInventory("plank", 95_010f, 95_010f)

        assertTrue(result.startsWith("Размещено"))
        assertEquals(3, world.inventory["plank"])
        assertTrue(world.things.any { it.type == "placed_plank" })
    }

    @Test
    fun survivalPlacementConsumesExactlyOneItem() {
        val world = NativeWorld()
        world.inventory["plank"] = 3

        val result = world.placeFromInventory("plank", 95_010f, 95_010f)

        assertTrue(result.startsWith("Размещено"))
        assertEquals(2, world.inventory["plank"])
    }

    @Test
    fun resetReturnsWorldToVoidAndClearsResources() {
        val world = NativeWorld()
        world.worldCreated = true
        world.inventory["wood"] = 8
        world.things.add(WorldThing("create_tree", 95_010f, 95_010f))

        world.resetWorldToVoid()

        assertFalse(world.worldCreated)
        assertEquals(0, world.inventory["wood"])
        assertTrue(world.things.any { it.type == "spawn_platform" })
        assertFalse(world.things.any { it.type == "create_tree" })
    }
}
