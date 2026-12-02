package com.mana.rebuild

import android.widget.Button
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies that the installable app opens and exposes its local model installer. */
@RunWith(AndroidJUnit4::class)
class MainActivityInstallerSmokeTest {
    @Test
    fun launcherShowsMANAIdentityAndModelInstallAction() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertNotNull(content)
                val root = content.getChildAt(0) as LinearLayout
                assertEquals("MANA GENESIS", (root.getChildAt(0) as TextView).text.toString())
                val installButton = root.getChildAt(2) as Button
                assertEquals("Установить модель (.manapack)", installButton.text.toString())
            }
        }
    }
}
