package com.mana.launcher

import android.app.DownloadManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaModelCatalogStateTest {
    @Test
    fun pendingRunningAndPausedDownloadsAreReused() {
        assertTrue(isGemmaDownloadInProgress(DownloadManager.STATUS_PENDING))
        assertTrue(isGemmaDownloadInProgress(DownloadManager.STATUS_RUNNING))
        assertTrue(isGemmaDownloadInProgress(DownloadManager.STATUS_PAUSED))
    }

    @Test
    fun terminalAndUnknownStatusesAreNotActiveDownloads() {
        assertFalse(isGemmaDownloadInProgress(DownloadManager.STATUS_SUCCESSFUL))
        assertFalse(isGemmaDownloadInProgress(DownloadManager.STATUS_FAILED))
        assertFalse(isGemmaDownloadInProgress(-1))
    }

    @Test
    fun gemmaTermsPromptIsOnlyNeededWithoutVerifiedModelOrActiveDownload() {
        assertTrue(shouldPromptForGemmaConsent(modelVerified = false, downloadInProgress = false))
        assertFalse(shouldPromptForGemmaConsent(modelVerified = true, downloadInProgress = false))
        assertFalse(shouldPromptForGemmaConsent(modelVerified = false, downloadInProgress = true))
        assertFalse(shouldPromptForGemmaConsent(modelVerified = true, downloadInProgress = true))
    }
}
