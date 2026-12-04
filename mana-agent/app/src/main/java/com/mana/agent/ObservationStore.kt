package com.mana.agent

object ObservationStore {
    @Volatile var latestText: String = ""
        private set
    @Volatile var capturedAt: Long = 0L
        private set
    @Volatile var foregroundPackage: String = ""
        private set

    fun updateText(value: String) {
        latestText = value.take(6000)
        capturedAt = System.currentTimeMillis()
    }

    fun updatePackage(value: String) { foregroundPackage = value.take(180) }
    fun clear() { latestText = ""; capturedAt = 0L; foregroundPackage = "" }
}
