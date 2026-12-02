package com.mana.rebuild.core.memory

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

/** Bounded, versioned binary codec. It contains no Android or filesystem dependencies. */
internal object ManaMemoryCodec {
    private const val MAGIC = 0x4D4D454D // "MMEM"
    private const val VERSION = 1
    const val MAX_RECORDS = 500
    const val MAX_PAYLOAD_BYTES = 4 * 1024 * 1024

    fun encode(records: List<ManaMemoryRecord>): ByteArray {
        require(records.size <= MAX_RECORDS) { "Too many memory records" }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(records.size)
            records.forEach { record ->
                writeString(out, record.id, ManaMemoryRecord.MAX_ID_LENGTH)
                out.writeInt(record.kind.ordinal)
                writeString(out, record.content, ManaMemoryRecord.MAX_CONTENT_CHARS)
                writeString(out, record.source, ManaMemoryRecord.MAX_SOURCE_LENGTH)
                out.writeLong(record.createdAtEpochMs)
                out.writeFloat(record.confidence)
                out.writeBoolean(record.expiresAtEpochMs != null)
                record.expiresAtEpochMs?.let(out::writeLong)
                out.writeBoolean(record.explicitlyApprovedForTraining)
            }
        }
        return bytes.toByteArray().also {
            require(it.size <= MAX_PAYLOAD_BYTES) { "Memory payload exceeds size limit" }
        }
    }

    fun decode(bytes: ByteArray): List<ManaMemoryRecord> {
        require(bytes.size <= MAX_PAYLOAD_BYTES) { "Memory payload exceeds size limit" }
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readInt() == MAGIC) { "Invalid memory data magic" }
            require(input.readInt() == VERSION) { "Unsupported memory data version" }
            val count = input.readInt()
            require(count in 0..MAX_RECORDS) { "Invalid memory record count" }
            val result = ArrayList<ManaMemoryRecord>(count)
            repeat(count) {
                val id = readString(input, ManaMemoryRecord.MAX_ID_LENGTH)
                val kindIndex = input.readInt()
                require(kindIndex in ManaMemoryRecord.Kind.entries.indices) { "Invalid memory kind" }
                val content = readString(input, ManaMemoryRecord.MAX_CONTENT_CHARS)
                val source = readString(input, ManaMemoryRecord.MAX_SOURCE_LENGTH)
                val created = input.readLong()
                val confidence = input.readFloat()
                val expiry = if (input.readBoolean()) input.readLong() else null
                val approved = input.readBoolean()
                result += ManaMemoryRecord(
                    id, ManaMemoryRecord.Kind.entries[kindIndex], content, source,
                    created, confidence, expiry, approved
                )
            }
            require(input.available() == 0) { "Unexpected trailing memory data" }
            require(result.map { it.id }.toSet().size == result.size) { "Duplicate memory IDs" }
            return result
        }
    }

    private fun writeString(out: DataOutputStream, value: String, maxChars: Int) {
        require(value.length <= maxChars) { "Memory field exceeds character limit" }
        val data = value.toByteArray(StandardCharsets.UTF_8)
        out.writeInt(data.size)
        out.write(data)
    }

    private fun readString(input: DataInputStream, maxChars: Int): String {
        val length = input.readInt()
        require(length in 1..(maxChars * 4)) { "Invalid memory field length" }
        val data = ByteArray(length)
        input.readFully(data)
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        val decoded = decoder.decode(java.nio.ByteBuffer.wrap(data)).toString()
        require(decoded.isNotBlank() && decoded.length <= maxChars) { "Invalid memory text" }
        return decoded
    }
}
