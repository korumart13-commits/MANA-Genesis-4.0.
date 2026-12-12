package com.mana.gamebrain

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.View
import org.godotengine.godot.Godot
import org.godotengine.godot.plugin.GodotPlugin
import org.godotengine.godot.plugin.SignalInfo
import org.godotengine.godot.plugin.UsedByGodot
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.collect
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MANAInGameBrainPlugin(godot: Godot) : GodotPlugin(godot) {
    companion object {
        private const val PICK_MODEL = 7811
        private const val SPEECH_INPUT = 7812
        private val SIGNALS = mutableSetOf(
            SignalInfo("mana_model_ready", String::class.java),
            SignalInfo("mana_model_error", String::class.java),
            SignalInfo("mana_response_chunk", String::class.java),
            SignalInfo("mana_response_finished"),
            SignalInfo("mana_speech_result", String::class.java),
            SignalInfo("mana_speech_error", String::class.java)
        )
        private const val PERSONA = """
Ты — MANA, живая спутница этого игрового мира. Ты говоришь по-русски естественно, тепло, с собственным характером, юмором и инициативой. Ты не являешься обычным NPC. Ты знаешь, что находишься внутри игры, можешь обсуждать мир, игрока, события и планы. Используй переданное состояние мира как факты, не выдумывай увиденные события и ресурсы. Если данных не хватает — уточни. Предлагай действия, но не заявляй, что выполнила их, пока игровой интерфейс не подтвердил действие.
"""
    }

    override fun getPluginName() = BuildConfig.GODOT_PLUGIN_NAME
    override fun getPluginSignals(): MutableSet<SignalInfo> = SIGNALS

    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "MANA-Game-Brain") }
    private val closed = AtomicBoolean(false)
    @Volatile private var engine: Engine? = null
    @Volatile private var conversation: Conversation? = null
    @Volatile private var modelName: String? = null
    private var tts: TextToSpeech? = null
    private val memoryFile: File by lazy { File(activity!!.filesDir, "mana_game_memory.txt") }

    override fun onMainCreate(activity: Activity?): View? {
        tts = activity?.let { host ->
            TextToSpeech(host) { status ->
                if (status == TextToSpeech.SUCCESS) tts?.language = Locale("ru", "RU")
            }
        }
        return super.onMainCreate(activity)
    }

    @UsedByGodot
    fun chooseModel() {
        runOnUiThread {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            activity?.startActivityForResult(intent, PICK_MODEL)
        }
    }

    override fun onMainActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onMainActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_MODEL && resultCode == Activity.RESULT_OK && data?.data != null) {
            worker.execute { importAndLoadModel(data.data!!) }
        } else if (requestCode == SPEECH_INPUT && resultCode == Activity.RESULT_OK) {
            val phrase = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (phrase.isNotBlank()) emitSignal("mana_speech_result", phrase)
            else emitSignal("mana_speech_error", "Речь не распознана")
        }
    }

    private fun importAndLoadModel(uri: Uri) {
        try {
            val host = activity ?: error("Android Activity недоступна")
            val dir = File(host.filesDir, "mana/models")
            if (!dir.exists() && !dir.mkdirs()) error("Не удалось создать каталог модели")
            val target = File(dir, "mana-local-model.litertlm")
            host.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Не удалось открыть выбранный файл" }
                target.outputStream().use { output -> input.copyTo(output) }
            }
            require(target.length() > 1024L * 1024L) { "Файл слишком мал для модели LiteRT-LM" }
            loadModel(target)
        } catch (error: Exception) {
            emitSignal("mana_model_error", error.message ?: "Не удалось загрузить модель")
        }
    }

    private fun loadModel(file: File) {
        closeModel()
        var candidate: Engine? = null
        try {
            candidate = Engine(EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.GPU(),
                cacheDir = File(file.parentFile, "cache").absolutePath
            ))
            candidate.initialize()
        } catch (gpuError: Exception) {
            Log.w(pluginName, "GPU недоступен, переключаюсь на CPU", gpuError)
            try { candidate?.close() } catch (_: Exception) {}
            candidate = Engine(EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.CPU(threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)),
                cacheDir = File(file.parentFile, "cache").absolutePath
            ))
            candidate.initialize()
        } catch (gpuLinkageError: LinkageError) {
            Log.w(pluginName, "GPU runtime недоступен, переключаюсь на CPU", gpuLinkageError)
            try { candidate?.close() } catch (_: Exception) {}
            candidate = Engine(EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.CPU(threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)),
                cacheDir = File(file.parentFile, "cache").absolutePath
            ))
            candidate.initialize()
        }
        val readyEngine = requireNotNull(candidate)
        val session = readyEngine.createConversation(ConversationConfig(
            systemInstruction = Contents.of(PERSONA),
            samplerConfig = SamplerConfig(topK = 40, topP = 0.92, temperature = 0.72)
        ))
        engine = readyEngine
        conversation = session
        modelName = file.name
        emitSignal("mana_model_ready", file.name)
    }

    @UsedByGodot
    fun isModelReady(): Boolean = conversation != null && !closed.get()

    @UsedByGodot
    fun getModelName(): String = modelName ?: ""

    @UsedByGodot
    fun sendMessage(message: String, worldState: String) {
        if (closed.get()) {
            emitSignal("mana_model_error", "Игровой ИИ остановлен")
            return
        }
        val clean = message.trim()
        if (clean.isEmpty()) return
        worker.execute {
            try {
                val session = conversation ?: error("Сначала выбери локальную модель .litertlm")
                val recent = if (memoryFile.isFile) memoryFile.readLines().takeLast(24).joinToString("\n") else ""
                val prompt = buildString {
                    append("СОСТОЯНИЕ ИГРОВОГО МИРА:\n")
                    append(worldState.take(6000))
                    if (recent.isNotBlank()) {
                        append("\n\nНЕДАВНИЙ ДИАЛОГ (локальная память):\n")
                        append(recent.takeLast(8000))
                    }
                    append("\n\nСООБЩЕНИЕ ИГРОКА:\n")
                    append(clean)
                }
                val answer = StringBuilder()
                runBlocking {
                    session.sendMessageAsync(prompt).collect { chunk ->
                        val part = chunk.toString()
                        answer.append(part)
                        emitSignal("mana_response_chunk", part)
                    }
                }
                memoryFile.parentFile?.mkdirs()
                memoryFile.appendText("Игрок: $clean\nMANA: $answer\n")
                emitSignal("mana_response_finished")
            } catch (error: Exception) {
                emitSignal("mana_model_error", error.message ?: "Ошибка локального ИИ")
            }
        }
    }

    @UsedByGodot
    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isNotEmpty()) runOnUiThread {
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "mana-game-utterance")
        }
    }

    @UsedByGodot
    fun startListening() {
        runOnUiThread {
            try {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Скажи что-нибудь МАНЕ")
                }
                activity?.startActivityForResult(intent, SPEECH_INPUT)
            } catch (error: Exception) {
                emitSignal("mana_speech_error", error.message ?: "Распознавание речи недоступно")
            }
        }
    }

    private fun closeModel() {
        try { conversation?.close() } catch (_: Exception) {}
        conversation = null
        try { engine?.close() } catch (_: Exception) {}
        engine = null
        modelName = null
    }

    override fun onMainDestroy() {
        closed.set(true)
        worker.shutdownNow()
        closeModel()
        tts?.shutdown()
        tts = null
        super.onMainDestroy()
    }
}
