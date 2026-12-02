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
import com.mana.rebuild.diagnostics.ManaDiagnostics
import java.io.File
import java.io.FileInputStream
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
                val rememberButton = root.getChildAt(5) as Button
                assertEquals("Запомнить моё последнее сообщение", rememberButton.text.toString())
                assertFalse("Memory save must stay disabled until a local model and explicit prompt exist", rememberButton.isEnabled)
                val memoryButton = root.getChildAt(6) as Button
                assertEquals("Моя локальная память", memoryButton.text.toString())
                val diaryButton = root.getChildAt(7) as Button
                assertEquals("Запись в дневник", diaryButton.text.toString())
                val searchButton = root.getChildAt(8) as Button
                assertEquals("Найти в памяти", searchButton.text.toString())
                val diagnosticsButton = root.getChildAt(9) as Button
                assertEquals("Диагностика телефона (только чтение)", diagnosticsButton.text.toString())
            }
        }
    }

    @Test
    fun readOnlyDiagnosticsReportContainsDeviceHealthSectionsWithoutSensitiveIdentifiers() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val report = ManaDiagnostics.createReport(context)
        assertTrue(report.contains("УСТРОЙСТВО"))
        assertTrue(report.contains("SDK:"))
        assertTrue(report.contains("ОЗУ доступно:"))
        assertTrue(report.contains("Внутреннее хранилище свободно:"))
        assertTrue(report.contains("БАТАРЕЯ"))
        assertTrue(report.contains("ГРАНИЦЫ ДОСТУПА"))
        assertFalse(report.contains("IMEI:"))
        assertFalse(report.contains("Android ID:"))
    }

    @Test
    fun installsBootstrapManapackAndRunsLocalInferenceWhenFixtureIsProvided() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = try {
            instrumentation.context.assets.open("MANA-Experimental-Bootstrap.manapack")
        } catch (_: Exception) {
            org.junit.Assume.assumeTrue(
                "Experimental .manapack fixture is supplied by the dedicated Android CI job", false
            )
            return
        }
        val modelDirectory = File(context.cacheDir, "mana-manapack-instrumentation")
        modelDirectory.deleteRecursively()
        try {
            val install = fixture.use { ManaModelV2Installer(modelDirectory).installPackage(it) }
            assertTrue("MANAPKG2 import failed: $install",
                install is ManaModelV2Installer.InstallResult.Installed)
            val active = ManaModelV2Installer.activeVersionDirectory(modelDirectory)
            assertNotNull("Active model pointer was not created", active)
            val engine = ManaBrainEngine()
            val checkpoint = File(active!!, ManaModelV2Installer.CHECKPOINT_FILE)
            val tokenizer = File(active, ManaModelV2Installer.TOKENIZER_FILE)
            val load = FileInputStream(checkpoint).use { checkpointInput ->
                FileInputStream(tokenizer).use { tokenizerInput ->
                    engine.loadV2(checkpointInput, tokenizerInput)
                }
            }
            assertTrue("MANAMDL2 runtime load failed: $load",
                load is ManaBrainEngine.V2LoadResult.Loaded)
            val response = engine.generateText(
                "Привет, MANA", maxNewTokens = 2, temperature = 0f, topK = 1, seed = 7L
            )
            assertNotNull("Local inference returned null", response)
        } finally {
            modelDirectory.deleteRecursively()
        }
    }

}
