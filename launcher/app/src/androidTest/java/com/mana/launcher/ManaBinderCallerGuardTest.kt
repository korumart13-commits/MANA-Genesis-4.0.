package com.mana.launcher

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManaBinderCallerGuardTest {
    @Test
    fun acceptsTheOwningApplicationUid() {
        ManaBinderCallerGuard.enforceSameApp(Process.myUid(), Process.myUid())
    }

    @Test
    fun rejectsAnotherUid() {
        assertThrows(SecurityException::class.java) {
            ManaBinderCallerGuard.enforceSameApp(Process.myUid() + 1, Process.myUid())
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun engineServiceIsNotExported() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, ManaEngineService::class.java),
            PackageManager.GET_META_DATA
        )
        assertFalse("ManaEngineService must remain private to this application", info.exported)
    }
}
