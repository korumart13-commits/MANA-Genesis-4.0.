package com.mana.rebuild

import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import androidx.test.platform.app.InstrumentationRegistry
import com.mana.rebuild.core.engine.ManaBrainEngine
import com.mana.rebuild.core.engine.ManaModelV2Installer
import java.io.File
import java.io.FileInputStream
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies the install action and offline chat controls are exposed by the app. */
@RunWith(AndroidJUnit4::class)
class MainActivityInstallerSmokeTest {
    @Test
    fun launcherShowsMANAIdentityInstallerAndLocalChat() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertNotNull(content)
                val scroll = content.getChildAt(0) as ScrollView
                val root = scroll.getChildAt(0) as LinearLayout
                assertEquals("MANA GENESIS", (root.getChildAt(0) as TextView).text.toString())
                val installButton = root.getChildAt(2) as Button
                assertEquals("Установить модель (.manapack)", installButton.text.toString())
                val prompt = root.getChildAt(3) as EditText
                assertEquals("Напиши сообщение MANA", prompt.hint.toString())
                val sendButton = root.getChildAt(4) as Button
                assertEquals("Отправить в MANA", sendButton.text.toString())
                assertFalse("Chat must stay disabled until a local model is loaded", sendButton.isEnabled)
            }
        }
    }
}
