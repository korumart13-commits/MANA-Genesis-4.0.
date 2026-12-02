package com.mana.rebuild.core.engine

import java.io.ByteArrayInputStream
import java.io.File\nimport java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaModelInstallerTest {
    @Test
    fun rejectsInvalidCheckpointWithoutReplacingExistingModel() {
        val directory = Files.createTempDirectory("mana-installer-invalid").toFile()
        try {
            val active = File(directory, ManaModelInstaller.ACTIVE_MODEL_NAME)
            val previous = byteArrayOf(1, 2, 3, 4)
            active.writeBytes(previous)

            val result = ManaModelInstaller(directory).install(
                ByteArrayInputStream("not a checkpoint".toByteArray())
            )

            assertTrue(result is ManaModelInstaller.InstallResult.Rejected)
            assertArrayEquals(previous, active.readBytes())
            assertTrue(directory.listFiles()!!.none { it.name.endsWith(".staging") })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsOversizedInputWithoutCreatingActiveModel() {
        val directory = Files.createTempDirectory("mana-installer-large").toFile()
        try {
            val oversized = ByteArray(16 * 1024 * 1024 + 1)
            val result = ManaModelInstaller(directory).install(ByteArrayInputStream(oversized))
            assertTrue(result is ManaModelInstaller.InstallResult.Rejected)
            assertTrue(!File(directory, ManaModelInstaller.ACTIVE_MODEL_NAME).exists())
        } finally {
            directory.deleteRecursively()
        }
    }
}
