package com.mana.rebuild.core.memory

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaEncryptedMemoryStoreInstrumentedTest {
    private fun tempDirectory(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return File(context.cacheDir, "mana-memory-test-${System.nanoTime()}").apply {
            check(mkdirs())
        }
    }

    private fun sampleRecord() = ManaMemoryRecord(
        id = "device-test-1",
        kind = ManaMemoryRecord.Kind.FACT,
        content = "Локальная секретная запись MANA",
        source = "instrumentation-test",
        createdAtEpochMs = 1_000L,
        confidence = 0.9f
    )

    @Test
    fun writesEncryptedDataAndReadsItBack() {
        val directory = tempDirectory()
        try {
            val store = ManaEncryptedMemoryStore(directory)
            val record = sampleRecord()

            val writeResult = store.writeDetailed(listOf(record))
            assertTrue("Encrypted write should succeed: $writeResult",
                writeResult is ManaEncryptedMemoryStore.WriteResult.Success)
            val encryptedFile = File(directory, "memory-v1.enc")
            assertTrue(encryptedFile.isFile)
            val raw = encryptedFile.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse("Plaintext must not appear in the encrypted file", raw.contains(record.content))

            val result = store.read()
            assertTrue("Read should succeed: $result", result is ManaEncryptedMemoryStore.ReadResult.Success)
            assertEquals(listOf(record), (result as ManaEncryptedMemoryStore.ReadResult.Success).records)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun tamperedCiphertextIsReportedAndNotSilentlyReset() {
        val directory = tempDirectory()
        try {
            val store = ManaEncryptedMemoryStore(directory)
            val writeResult = store.writeDetailed(listOf(sampleRecord()))
            assertTrue("Encrypted write should succeed: $writeResult",
                writeResult is ManaEncryptedMemoryStore.WriteResult.Success)
            val encryptedFile = File(directory, "memory-v1.enc")
            val tampered = encryptedFile.readBytes()
            tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0x01).toByte()
            encryptedFile.writeBytes(tampered)

            assertTrue(store.read() is ManaEncryptedMemoryStore.ReadResult.Failure)
            assertTrue("Corrupt source file must be preserved for recovery", encryptedFile.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun missingFileIsDistinctFromCorruption() {
        val directory = tempDirectory()
        try {
            assertTrue(
                ManaEncryptedMemoryStore(directory).read() is
                    ManaEncryptedMemoryStore.ReadResult.Missing
            )
        } finally {
            directory.deleteRecursively()
        }
    }
}
