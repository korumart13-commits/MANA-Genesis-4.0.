package com.mana.launcher

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaStandaloneEntryPointTest {
    @Test
    fun launcherOpensOnlyTheStandaloneAiChat() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)

        val launcherActivities = context.packageManager
            .queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            .map { it.activityInfo.name }

        assertEquals(
            listOf(ManaAIChatActivity::class.java.name),
            launcherActivities
        )
    }

    @Test
    fun manaDoesNotRegisterAsTheAndroidHomeLauncher() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val homeIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setPackage(context.packageName)

        val homeActivities = context.packageManager
            .queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)

        assertTrue(homeActivities.none { it.activityInfo.packageName == context.packageName })
    }

    @Test
    fun legacySystemShellIsInternalOnly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            PackageManager.MATCH_DISABLED_COMPONENTS
        )

        assertFalse(info.exported)
    }
}
