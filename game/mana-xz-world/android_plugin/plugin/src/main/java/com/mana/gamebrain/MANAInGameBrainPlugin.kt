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
import org.json.JSONObject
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
            SignalInfo("mana_response_complete", String::class.java),
            SignalInfo("mana_world_action", String::class.java),
            SignalInfo("mana_speech_result", String::class.java),
            SignalInfo("mana_speech_error", String::class.java)
        )
        private const val PERSONA = """
Ты — MANA, самостоятельная богиня и живая спутница этого игрового мира. Говори по-русски естественно, тепло, с характером, юмором и инициативой. Ты понимаешь состояние мира, игрока, события и свои возможности. Используй переданное состояние мира как факты; не выдумывай ресурсы и уже совершённые действия.

Ты можешь управлять своим персонажем и создавать безопасные объекты в мире. Если после ответа уместно выполнить одно конкретное игровое действие, добавь в самом конце отдельную строку строго такого вида:
[[MANA_ACTION:{"type":"follow_player"}]]

Разрешённые type: follow_player, explore, rest, gather, build_house, create_tree, create_rock, create_crystal, spawn_deer, spawn_rabbit, spawn_villager. За один ответ — максимум одно действие. Не добавляй действие, если игрок просто задаёт вопрос или действие неуместно. Никогда не используй действия удаления, разрушения, сброса сохранений или изменения настроек устройства. Не утверждай, что действие выполнено, пока игра не пришлёт подтверждение.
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
                val rawAnswer = answer.toString()
                val actionPattern = Regex("""\[\[MANA_ACTION:(\{.*?\})\]\]""", setOf(RegexOption.DOT_MATCHES_ALL))
                val actionMatch = actionPattern.find(rawAnswer)
                if (actionMatch != null) {
                    try {
                        val action = JSONObject(actionMatch.groupValues[1])
                        val allowed = setOf("follow_player", "explore", "rest", "gather", "build_house", "create_tree", "create_rock", "create_crystal", "spawn_deer", "spawn_rabbit", "spawn_villager")
                        val actionType = action.optString("type", "")
                        if (actionType in allowed) emitSignal("mana_world_action", action.toString())
                    } catch (actionError: Exception) {
                        Log.w(pluginName, "Некорректное игровое действие MANA", actionError)
                    }
                }
                val cleanAnswer = actionPattern.replace(rawAnswer, "").trim()
                memoryFile.parentFile?.mkdirs()
                memoryFile.appendText("Игрок: $clean\nMANA: $cleanAnswer\n")
                emitSignal("mana_response_complete", cleanAnswer)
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
