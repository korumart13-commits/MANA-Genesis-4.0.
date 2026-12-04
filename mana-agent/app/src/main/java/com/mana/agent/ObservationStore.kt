package com.mana.agent

object ObservationStore {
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

    @Synchronized fun clearText() { latestText = ""; capturedAt = 0L }

    @Synchronized fun updatePackage(value: String) {
        if (foregroundPackage != value) {
            latestText = ""
            capturedAt = 0L
            foregroundPackage = value.take(180)
        }
    }

    @Synchronized fun clear() { latestText = ""; capturedAt = 0L; foregroundPackage = "" }
}
