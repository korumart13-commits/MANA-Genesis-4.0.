package com.mana.nativeworld

import kotlin.math.*

data class WorldThing(val type: String, val x: Float, val z: Float)

class NativeWorld {
    companion object {
        const val WORLD_SIZE = 4000f
        const val CHUNK_SIZE = 64f
        const val CHUNKS_PER_SIDE = 62
        const val VIEW_RADIUS = 3
        const val DAY_LENGTH_SECONDS = 600f
    }
    var playerX = 2000f
    var playerZ = 2000f
    var playerYaw = 0f
    var dayTime = 0.4f
    var day = 1
    val things = mutableListOf<WorldThing>()
    private val seed = 1337

    fun height(x: Float, z: Float): Float {
        val n = valueNoise(x * .0015f, z * .0015f) * .5f + .5f
        val detail = valueNoise(x * .006f, z * .006f) * 2f
        val h = n.pow(2.2f) * 70f + detail
        val d = hypot(x - WORLD_SIZE * .5f, z - WORLD_SIZE * .5f)
        return 6f + (h - 6f) * ((d - 25f) / 120f).coerceIn(0f, 1f)
    }

    private fun hash(x: Int, z: Int): Float {
        var n = x * 374761393 + z * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x7fffffff).toFloat() / 1073741823.5f - 1f
    }
    private fun smooth(t: Float) = t * t * (3f - 2f * t)
    private fun valueNoise(x: Float, z: Float): Float {
        val ix = floor(x).toInt(); val iz = floor(z).toInt()
        val fx = smooth(x - ix); val fz = smooth(z - iz)
        val a = hash(ix, iz); val b = hash(ix + 1, iz)
        val c = hash(ix, iz + 1); val d = hash(ix + 1, iz + 1)
        return (a + (b-a)*fx) + ((c+(d-c)*fx) - (a+(b-a)*fx))*fz
    }

    fun tick(delta: Float) {
        dayTime += delta / DAY_LENGTH_SECONDS
        if (dayTime >= 1f) { dayTime -= 1f; day++ }
    }
    fun move(forward: Float, strafe: Float, delta: Float) {
        val speed = 8f * delta
        val sin = sin(playerYaw); val cos = cos(playerYaw)
        playerX = (playerX + (-sin * forward + cos * strafe) * speed).coerceIn(1f, WORLD_SIZE-1f)
        playerZ = (playerZ + (-cos * forward - sin * strafe) * speed).coerceIn(1f, WORLD_SIZE-1f)
    }
    fun applyAction(type: String): Boolean {
        val x = (playerX - sin(playerYaw) * 7f).coerceIn(1f, WORLD_SIZE-1f)
        val z = (playerZ - cos(playerYaw) * 7f).coerceIn(1f, WORLD_SIZE-1f)
        when(type) {
            "create_tree", "create_rock", "create_crystal", "build_house", "spawn_deer", "spawn_rabbit", "spawn_villager" -> things.add(WorldThing(type, x, z))
            "explore" -> { playerX = (playerX + 16f).coerceIn(1f, WORLD_SIZE-1f) }
            "rest", "follow_player", "gather" -> Unit
            else -> return false
        }
        return true
    }
    fun snapshot(): String = "Размер мира 4×4 км; чанки 64 м; позиция игрока %.1f, %.1f; высота %.1f; день %d; время %.2f; созданных объектов %d; доступные ресурсы: дерево и камень генерируются в чанках.".format(playerX, playerZ, height(playerX, playerZ), day, dayTime, things.size)
}
