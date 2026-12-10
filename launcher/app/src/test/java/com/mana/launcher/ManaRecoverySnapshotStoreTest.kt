package com.mana.launcher

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaRecoverySnapshotStoreTest {
    @Test
    fun checkpointAndDeferredRollbackRestoreKnownGoodDataAndRetainPreviousState() {
        val root = Files.createTempDirectory("mana-recovery-test").toFile()
        try {
            val data = File(root, "files/mana").apply { mkdirs() }
            val recovery = File(root, "files/mana-recovery")
            val payload = File(data, "memory.bin").apply { writeText("known-good-encrypted-payload") }
            val store = ManaRecoverySnapshotStore(data, recovery) { 1_800_000_000_001L }

            val checkpoint = store.createSnapshot()
            payload.writeText("newer-corrupt-or-unwanted-state")
            store.scheduleRestore(checkpoint.file)

            assertEquals("newer-corrupt-or-unwanted-state", payload.readText())
            val result = store.applyPendingRestore()

            assertTrue(result.orEmpty().contains("Откат выполнен"))
            assertEquals("known-good-encrypted-payload", File(data, "memory.bin").readText())
            assertTrue(File(root, "files/mana-rollback-1800000000001/memory.bin").isFile)
            assertFalse(File(recovery, "pending-restore.properties").exists())
            assertEquals("known-good-encrypted-payload", File(data, "memory.bin").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun tamperedPayloadIsRejectedWithoutReplacingCurrentData() {
        val root = Files.createTempDirectory("mana-recovery-tamper").toFile()
        try {
            val data = File(root, "files/mana").apply { mkdirs() }
            val recovery = File(root, "files/mana-recovery")
            val payload = File(data, "diary.bin").apply { writeText("good") }
            val store = ManaRecoverySnapshotStore(data, recovery) { 1_800_000_000_101L }
            val checkpoint = store.createSnapshot()
            val tampered = File(recovery, "mana-snapshot-1800000000102.zip")
            ZipFile(checkpoint.file).use { source ->
                ZipOutputStream(tampered.outputStream()).use { target ->
                    val entries = source.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        target.putNextEntry(ZipEntry(entry.name))
                        if (entry.name == "data/diary.bin") {
                            target.write("evil".toByteArray())
                        } else {
                            source.getInputStream(entry).use { it.copyTo(target) }
                        }
                        target.closeEntry()
                    }
                }
            }

            payload.writeText("current-state")
            val rejection = runCatching { store.scheduleRestore(tampered) }

            assertTrue("Tampered checkpoint must be rejected before scheduling.", rejection.isFailure)
            assertEquals("current-state", payload.readText())
            assertFalse(File(root, "files/mana-rollback-1800000000101").exists())
            assertFalse(File(recovery, "pending-restore.properties").exists())
            assertTrue(store.listSnapshots().none { it.file.name == tampered.name })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun checkpointsNeverIncludeTemporaryOrRecoveryFiles() {
        val root = Files.createTempDirectory("mana-recovery-exclusions").toFile()
        try {
            val data = File(root, "files/mana").apply { mkdirs() }
            File(data, "memory.bin").writeText("encrypted")
            File(data, "transient.part").writeText("partial")
            File(data, "recovery/old.bin").apply { parentFile?.mkdirs(); writeText("preserved-separately") }
            val recovery = File(root, "files/mana-recovery")
            val store = ManaRecoverySnapshotStore(data, recovery) { 1_800_000_000_201L }

            val checkpoint = store.createSnapshot()
            ZipFile(checkpoint.file).use { zip ->
                val names = mutableListOf<String>()
                val entries = zip.entries()
                while (entries.hasMoreElements()) names += entries.nextElement().name
                assertTrue(names.contains("data/memory.bin"))
                assertFalse(names.contains("data/transient.part"))
                assertFalse(names.contains("data/recovery/old.bin"))
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
