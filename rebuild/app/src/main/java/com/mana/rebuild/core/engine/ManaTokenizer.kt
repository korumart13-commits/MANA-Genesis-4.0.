package com.mana.rebuild.core.engine

import java.nio.charset.StandardCharsets

/**
 * Versioned, reversible UTF-8 byte tokenizer for the first MANA model experiments.
 *
 * It deliberately has no downloaded vocabulary or third-party tokenizer dependency.
 * This is a bootstrap tokenizer, not the final efficient learned subword vocabulary.
 */
class ManaTokenizer {
    val vocabularySize: Int get() = BYTE_TOKEN_OFFSET + BYTE_VOCABULARY_SIZE

    fun encode(
        text: String,
        addBos: Boolean = false,
        addEos: Boolean = false,
        maxTokens: Int = DEFAULT_MAX_TOKENS
    ): IntArray {
        require(maxTokens in 1..MAX_ALLOWED_TOKENS) { "Token limit is outside the supported range" }
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        val required = bytes.size + (if (addBos) 1 else 0) + (if (addEos) 1 else 0)
        require(required <= maxTokens) { "Encoded text exceeds the token limit" }

        val result = IntArray(required)
        var offset = 0
        if (addBos) result[offset++] = BOS
        for (byte in bytes) result[offset++] = BYTE_TOKEN_OFFSET + (byte.toInt() and 0xff)
        if (addEos) result[offset] = EOS
        return result
    }

    /** Decodes byte tokens. Optional special tokens are ignored; unknown IDs are rejected. */
    fun decode(tokenIds: IntArray): String {
        val bytes = ArrayList<Byte>(tokenIds.size)
        for (id in tokenIds) {
            when (id) {
                BOS, EOS, PAD -> Unit
                in BYTE_TOKEN_OFFSET until vocabularySize ->
                    bytes.add((id - BYTE_TOKEN_OFFSET).toByte())
                else -> throw IllegalArgumentException("Token ID is outside this tokenizer vocabulary: $id")
            }
        }
        val data = ByteArray(bytes.size) { index -> bytes[index] }
        return String(data, StandardCharsets.UTF_8)
    }

    companion object {
        const val PAD = 0
        const val BOS = 1
        const val EOS = 2
        const val UNK = 3
        const val BYTE_TOKEN_OFFSET = 4
        const val BYTE_VOCABULARY_SIZE = 256
        const val DEFAULT_MAX_TOKENS = 16_384
        const val MAX_ALLOWED_TOKENS = 1_048_576
    }
}
