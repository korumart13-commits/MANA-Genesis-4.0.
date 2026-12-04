package com.mana.agent

object ObservationStore {
    private val interactionHistory = java.util.ArrayDeque<String>()
    @Volatile var latestText: String = ""
        private set
    @Volatile var capturedAt: Long = 0L
        private set
    @Volatile var foregroundPackage: String = ""
        private set

    @Synchronized fun updateText(value: String) {
        latestText = value.take(6000)
        capturedAt = System.currentTimeMillis()
    }

    @Synchronized fun recordInteraction(packageName: String, kind: String, elementId: String, elementClass: String) {
        if (packageName != foregroundPackage) return
        val entry = "$kind|$elementId|$elementClass".take(240)
        if (interactionHistory.lastOrNull() != entry) interactionHistory.addLast(entry)
        while (interactionHistory.size > 20) interactionHistory.removeFirst()
        capturedAt = System.currentTimeMillis()
    }

    @Synchronized fun snapshotForBrain(): String {
        val result = StringBuilder()
        if (latestText.isNotBlank()) result.append("VISIBLE UI TEXT:").append(10.toChar()).append(latestText).append(10.toChar())
        if (interactionHistory.isNotEmpty()) {
            result.append("RECENT UI INTERACTION METADATA (no typed text or coordinates):").append(10.toChar())
            interactionHistory.forEach { result.append(it).append(10.toChar()) }
        }
        return result.toString().take(6000)
    }

    @Synchronized fun clearText() {
        latestText = ""
        capturedAt = 0L
        interactionHistory.clear()
    }

    @Synchronized fun updatePackage(value: String) {
        if (foregroundPackage != value) {
            latestText = ""
            capturedAt = 0L
            interactionHistory.clear()
            foregroundPackage = value.take(180)
        }
    }

    @Synchronized fun clear() {
        latestText = ""
        capturedAt = 0L
        foregroundPackage = ""
        interactionHistory.clear()
    }
}
