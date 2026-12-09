package com.mana.rebuild.core.engine

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** MANA-owned BPE tokenizer v2 with reversible UTF-8 byte fallback. */
class ManaBPETokenizer private constructor(
    private val merges: List<Pair<Int, Int>>,
    private val tokenBytes: List<ByteArray>,
    val sha256: String
) {
    val vocabularySize: Int get() = tokenBytes.size

    fun encode(text: String, addBos: Boolean = false, addEos: Boolean = false): IntArray {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        var tokens = IntArray(bytes.size) { BYTE_OFFSET + (bytes[it].toInt() and 0xff) }
        merges.forEachIndexed { rank, pair ->
            val mergedId = BASE_VOCAB_SIZE + rank
            val output = IntArray(tokens.size)
            var outputSize = 0
            var cursor = 0
            while (cursor < tokens.size) {
                if (cursor + 1 < tokens.size &&
                    tokens[cursor] == pair.first && tokens[cursor + 1] == pair.second
                ) {
                    output[outputSize++] = mergedId
                    cursor += 2
                } else {
                    output[outputSize++] = tokens[cursor]
                    cursor++
                }
            }
            tokens = output.copyOf(outputSize)
        }
        val result = IntArray(tokens.size + (if (addBos) 1 else 0) + (if (addEos) 1 else 0))
        var offset = 0
        if (addBos) result[offset++] = BOS
        tokens.copyInto(result, destinationOffset = offset)
        offset += tokens.size
        if (addEos) result[offset] = EOS
        return result
    }

    fun decode(tokenIds: IntArray, skipSpecial: Boolean = true): String {
        val output = ByteArrayOutputStream()
        tokenIds.forEach { id ->
            require(id in 0 until vocabularySize) { "Token ID is outside MANA BPE vocabulary: " + id }
            if (id < BYTE_OFFSET) {
                require(skipSpecial) { "Special token has no text representation: " + id }
            } else {
                output.write(tokenBytes[id])
            }
        }
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(output.toByteArray())).toString()
        } catch (error: Exception) {
            throw IllegalArgumentException("Token sequence is not valid UTF-8", error)
        }
    }

    companion object {
        const val PAD = 0
        const val BOS = 1
        const val EOS = 2
        const val UNK = 3
        const val BYTE_OFFSET = 4
        const val BASE_VOCAB_SIZE = 260
        private const val FORMAT = "MANA-BPE-TOKENIZER-1"
        private const val MAX_FILE_BYTES = 16 * 1024 * 1024
        private val HEADER_KEYS = setOf("format", "base_vocab_size", "vocab_size", "merges")

        fun read(input: InputStream): ManaBPETokenizer {
            val raw = readBounded(input)
            val root = try {
                JSONObject(String(raw, StandardCharsets.UTF_8))
            } catch (error: Exception) {
                throw IllegalArgumentException("Invalid MANA BPE tokenizer JSON", error)
            }
            require(root.keys().asSequence().toSet() == HEADER_KEYS) {
                "MANA BPE tokenizer fields do not match schema"
            }
            require(root.getString("format") == FORMAT) { "Unsupported MANA BPE tokenizer format" }
            require(root.getInt("base_vocab_size") == BASE_VOCAB_SIZE) {
                "MANA BPE base vocabulary size mismatch"
            }
            val mergeArray = root.getJSONArray("merges")
            val merges = ArrayList<Pair<Int, Int>>(mergeArray.length())
            val tokens = ArrayList<ByteArray>(BASE_VOCAB_SIZE + mergeArray.length())
            repeat(4) { tokens.add(byteArrayOf()) }
            repeat(256) { value -> tokens.add(byteArrayOf(value.toByte())) }
            val seen = HashSet<Pair<Int, Int>>()
            for (index in 0 until mergeArray.length()) {
                val pairArray = mergeArray.getJSONArray(index)
                require(pairArray.length() == 2) { "Each BPE merge must contain two token IDs" }
                val left = pairArray.getInt(0)
                val right = pairArray.getInt(1)
                val pair = left to right
                require(left >= BYTE_OFFSET && right >= BYTE_OFFSET &&
                    left < tokens.size && right < tokens.size
                ) { "BPE merge references a token that does not exist yet" }
                require(seen.add(pair)) { "Duplicate BPE merge pair" }
                merges.add(pair)
                tokens.add(tokens[left] + tokens[right])
            }
            require(root.getInt("vocab_size") == tokens.size) {
                "MANA BPE vocabulary size does not match merge table"
            }
            return ManaBPETokenizer(merges, tokens, sha256(raw))
        }

        private fun readBounded(input: InputStream): ByteArray {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_FILE_BYTES) { "MANA BPE tokenizer exceeds 16 MiB limit" }
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }
    }
}
