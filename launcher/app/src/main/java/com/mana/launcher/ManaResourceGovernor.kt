package com.mana.launcher

import android.app.ActivityManager
import android.content.Context
import android.os.Debug

/** Read-only runtime budget snapshot; never claims to reserve or unlock system RAM. */
object ManaResourceGovernor {
    data class Snapshot(
        val totalRamMb: Long,
        val availableRamMb: Long,
        val appPssMb: Long,
        val lowMemory: Boolean,
        val recommendedProfile: String
    )

    fun shouldUnloadModel(context: Context): Boolean {
        val state = snapshot(context)
        return state.lowMemory || state.availableRamMb < maxOf(384L, state.totalRamMb / 10L)
    }

    fun canLoadModel(context: Context, modelFile: java.io.File): Boolean =
        canLoadModelBytes(context, modelFile.length())

    /** Checks the RAM budget from model metadata before a large embedded asset is copied. */
    fun canLoadModelBytes(context: Context, modelBytes: Long): Boolean {
        if (modelBytes <= 0L) return false
        val state = snapshot(context)
        // Quantized weights are memory-mapped; reserve model size plus runtime/context headroom.
        val minimumFreeMb = minimumAvailableRamMbForModel(modelBytes)
        return !state.lowMemory && state.availableRamMb >= minimumFreeMb
    }

    internal fun minimumAvailableRamMbForModel(modelBytes: Long): Long {
        require(modelBytes > 0L) { "Model file must not be empty" }
        val modelMb = ((modelBytes + 1_048_575L) / 1_048_576L).coerceAtLeast(1L)
        // Headroom accounts for llama.cpp context/KV cache, sampler and Android's own
        // foreground workload. Keep a little extra margin for a 3K-token context.
        val runtimeOverheadMb = maxOf(896L, modelMb / 2L)
        return modelMb + runtimeOverheadMb + 384L
    }

    fun snapshot(context: Context): Snapshot {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        val pss = Debug.MemoryInfo()
        Debug.getMemoryInfo(pss)
        val total = memory.totalMem / (1024L * 1024L)
        val available = memory.availMem / (1024L * 1024L)
        val appPss = pss.totalPss.toLong() / 1024L
        val profile = when {
            memory.lowMemory || available < total * 0.12 -> "ЭКОНОМНЫЙ: выгружать необязательные модули и уменьшить контекст модели"
            available < total * 0.25 -> "СБАЛАНСИРОВАННЫЙ: ограничить параллельные задачи"
            else -> "ПОЛНЫЙ: можно запускать доступные модули по запросу"
        }
        return Snapshot(total, available, appPss, memory.lowMemory, profile)
    }
}
