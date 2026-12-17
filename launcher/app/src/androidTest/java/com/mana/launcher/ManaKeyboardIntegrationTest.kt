package com.mana.launcher

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mana.voice.ManaImeService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaKeyboardIntegrationTest {
    @Test
    fun voiceKeyboardIsBundledIntoTheSingleManaApplication() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val component = ComponentName(context, ManaImeService::class.java)
        val info = context.packageManager.getServiceInfo(component, PackageManager.GET_META_DATA)

        assertEquals(context.packageName, info.packageName)
        assertEquals("android.permission.BIND_INPUT_METHOD", info.permission)
        assertTrue(info.exported)
        assertTrue((info.metaData?.getInt("android.view.im", 0) ?: 0) > 0)
    }
}
