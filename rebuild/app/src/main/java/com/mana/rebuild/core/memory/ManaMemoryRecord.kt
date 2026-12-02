package com.mana.rebuild.core.memory

/**
 * Typed metadata for one local MANA memory item.
 *
 * This is a domain contract only: persistence/encryption is implemented by a separate
 * Android storage adapter. Personal memory is never training data by default.
 */
data class ManaMemoryRecord(
    val id: String,
    val kind: Kind,
    val content: String,
    val source: String,
    val createdAtEpochMs: Long,
    val confidence: Float,
    val expiresAtEpochMs: Long? = null,
    val explicitlyApprovedForTraining: Boolean = false
) {
    enum class Kind { FACT, PREFERENCE, EVENT, DOCUMENT, SESSION }

    init {
        require(id.isNotBlank() && id.length <= MAX_ID_LENGTH) { "Invalid memory ID" }
        require(content.isNotBlank() && content.length <= MAX_CONTENT_CHARS) { "Invalid memory content" }
        require(source.isNotBlank() && source.length <= MAX_SOURCE_LENGTH) { "Invalid memory source" }
        require(createdAtEpochMs >= 0L) { "Invalid memory creation time" }
        require(confidence.isFinite() && confidence in 0f..1f) { "Invalid memory confidence" }
        require(expiresAtEpochMs == null || expiresAtEpochMs > createdAtEpochMs) {
            "Memory expiry must be later than creation"
        }
    }

    fun isExpired(nowEpochMs: Long): Boolean =
        expiresAtEpochMs != null && nowEpochMs >= expiresAtEpochMs

    /** Requires explicit per-record consent and excludes expired entries. */
    fun isEligibleForTraining(nowEpochMs: Long): Boolean =
        explicitlyApprovedForTraining && !isExpired(nowEpochMs)

    companion object {
        const val MAX_ID_LENGTH = 128
        const val MAX_SOURCE_LENGTH = 256
        const val MAX_CONTENT_CHARS = 32_768
    }
}
