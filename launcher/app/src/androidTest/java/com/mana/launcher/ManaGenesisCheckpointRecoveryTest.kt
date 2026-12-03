package com.mana.launcher

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ManaGenesisCheckpointRecoveryTest {
    @Test
    fun completedWorkStatusSurvivesCheckpointRefresh() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val checkpoint = File(
            File(context.filesDir, "mana"),
            "test-progress-${UUID.randomUUID()}.enc"
        )
        try {
            val service = ManaGenesisFirstBootService(context, checkpoint)
            service.refresh()
            val updated = service.recordWorkStatus(
                "android.permission-onboarding",
                com.mana.os.core.GenesisWorkStatus.IMPLEMENTED
            )
            assertFalse(updated.orderedWork.any { it.id == "android.permission-onboarding" })

            val beforeRefresh = service.readCheckpoint()!!
                .getJSONObject("workStatuses")
                .getString("android.permission-onboarding")
            assertTrue(beforeRefresh == "IMPLEMENTED")

            val afterRefresh = service.refresh()
            assertFalse(afterRefresh.orderedWork.any { it.id == "android.permission-onboarding" })
            val afterStatus = service.readCheckpoint()!!
                .getJSONObject("workStatuses")
                .getString("android.permission-onboarding")
            assertTrue(afterStatus == "IMPLEMENTED")
        } finally {
            checkpoint.delete()
        }
    }

    @Test
    fun unreadableEncryptedCheckpointIsPreservedAndNotOverwritten() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val checkpoint = File(
            File(context.filesDir, "mana"),
            "test-first-boot-${UUID.randomUUID()}.enc"
        )
        val recoveryDirectory = File(context.filesDir, "mana/recovery")
        val prefix = "mana-genesis-checkpoint-"
        var recoveryCopy: File? = null
        try {
            val service = ManaGenesisFirstBootService(context, checkpoint)
            service.refresh()
            val validCiphertext = checkpoint.readBytes()
            assertTrue(validCiphertext.size > 29)

            val corrupted = validCiphertext.copyOf()
            corrupted[corrupted.lastIndex] = (corrupted.last().toInt() xor 0x5a).toByte()
            checkpoint.writeBytes(corrupted)
            val originalCorruptedBytes = checkpoint.readBytes()

            val failure = assertThrows(IllegalStateException::class.java) {
                service.refresh()
            }

            assertTrue(failure.message.orEmpty().contains("original was not modified"))
            assertArrayEquals(originalCorruptedBytes, checkpoint.readBytes())
            recoveryCopy = recoveryDirectory.listFiles()
                ?.filter { it.name.startsWith(prefix) }
                ?.maxByOrNull { it.lastModified() }
            assertTrue("Encrypted recovery copy was not created", recoveryCopy?.isFile == true)
            assertArrayEquals(originalCorruptedBytes, recoveryCopy!!.readBytes())
        } finally {
            checkpoint.delete()
            recoveryCopy?.delete()
        }
    }
}
