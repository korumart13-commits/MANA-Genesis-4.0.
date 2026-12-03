package com.mana.launcher

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaAvatarPreviewActivitySmokeTest {
    @Test fun avatarStudioActivityLaunchesAsRealAndroidScreen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, ManaAvatarPreviewActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            assertTrue(activity is ManaAvatarPreviewActivity)
            instrumentation.waitForIdleSync()
        } finally {
            activity.finish()
        }
    }
}
