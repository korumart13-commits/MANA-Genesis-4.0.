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
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import android.os.StatFs
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MANAInGameBrainPlugin(godot: Godot) : GodotPlugin(godot) {
    companion object {
        private const val PICK_MODEL = 7811
        private const val SPEECH_INPUT = 7812
        private val SIGNALS = mutableSetOf(
            SignalInfo("mana_model_ready", String::class.java),
            SignalInfo("mana_model_error", String::class.java),
            SignalInfo("mana_model_download_progress", String::class.java),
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

    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "MANA-MonoEngine") }
    private val closed = AtomicBoolean(false)
    private var monoEngine: MonoEngine? = null
    private var tts: TextToSpeech? = null

    override fun onMainCreate(activity: Activity?): View? {
        tts = activity?.let { host ->
            TextToSpeech(host) { status ->
                if (status == TextToSpeech.SUCCESS) tts?.language = Locale("ru", "RU")
            }
        }
        return super.onMainCreate(activity)
    }

    @UsedByGodot
    fun downloadDefaultModel() {
        if (closed.get()) return
        worker.execute { downloadAndLoadDefaultModel() }
    }

    private fun downloadAndLoadDefaultModel() {
        val host = activity ?: run {
            emitSignal("mana_model_error", "Android Activity недоступна")
            return
        }
        val modelDir = File(host.filesDir, "mana/models")
        val target = File(modelDir, "mana-local-model.litertlm")
        val expectedSha256 = "ab7838cdfc8f77e54d8ca45eadceb20452d9f01e4bfade03e5dce27911b27e42"
        val modelUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/95d108359598714b42933b5efff29987823e688b/gemma-4-E2B-it.litertlm"
        val temporary = File(modelDir, "mana-local-model.litertlm.partial")
        try {
            if (!modelDir.exists() && !modelDir.mkdirs()) error("Не удалось создать каталог локальной модели")
            if (target.isFile && target.length() > 2_000_000_000L && sha256(target) == expectedSha256) {
                val localEngine = monoEngine ?: MonoEngine(File(host.filesDir, "mana/game-memory.txt")).also { monoEngine = it }
                localEngine.loadModel(target)
                emitSignal("mana_model_ready", localEngine.modelName())
                return
            }
            val available = StatFs(host.filesDir.absolutePath).availableBytes
            require(available >= 3_000_000_000L) {
                "Для локального ИИ нужно освободить не менее 3 ГБ памяти телефона"
            }
            temporary.delete()
            emitSignal("mana_model_download_progress", "Подключаюсь к источнику локальной модели…")
            val connection = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 30_000
                readTimeout = 60_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "MANA-Virtual-World/1.0")
            }
            try {
                connection.connect()
                require(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "Источник модели вернул HTTP ${connection.responseCode}"
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                connection.inputStream.use { input ->
                    temporary.outputStream().buffered(1024 * 1024).use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        var lastReported = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            downloaded += count
                            if (downloaded - lastReported >= 32L * 1024L * 1024L) {
                                lastReported = downloaded
                                emitSignal("mana_model_download_progress", "Загружено %.2f ГБ".format(downloaded / 1_000_000_000.0))
                            }
                            if (downloaded > 3_000_000_000L) error("Размер файла модели превысил безопасный предел")
                        }
                    }
                }
                require(downloaded > 2_000_000_000L) { "Файл модели загружен не полностью" }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                require(actual == expectedSha256) { "Контрольная сумма локальной модели не совпала; файл отклонён" }
            } finally {
                connection.disconnect()
            }
            if (target.exists()) target.delete()
            check(temporary.renameTo(target)) { "Не удалось сохранить проверенную локальную модель" }
            val localEngine = monoEngine ?: MonoEngine(File(host.filesDir, "mana/game-memory.txt")).also { monoEngine = it }
            localEngine.loadModel(target)
            emitSignal("mana_model_ready", localEngine.modelName())
        } catch (error: Exception) {
            temporary.delete()
            emitSignal("mana_model_error", error.message ?: "Не удалось подготовить локальный ИИ")
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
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
            val localEngine = monoEngine ?: MonoEngine(File(host.filesDir, "mana/game-memory.txt")).also { monoEngine = it }
            localEngine.loadModel(target)
            emitSignal("mana_model_ready", localEngine.modelName())
        } catch (error: Exception) {
            emitSignal("mana_model_error", error.message ?: "Не удалось загрузить модель")
        }
    }

    private fun loadModel(file: File) {
        val host = activity ?: error("Android Activity недоступна")
        val localEngine = monoEngine ?: MonoEngine(File(host.filesDir, "mana/game-memory.txt")).also { monoEngine = it }
        localEngine.loadModel(file)
        emitSignal("mana_model_ready", localEngine.modelName())
    }

    @UsedByGodot
    fun isModelReady(): Boolean = monoEngine?.isReady() == true && !closed.get()

    @UsedByGodot
    fun getModelName(): String = monoEngine?.modelName().orEmpty()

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
                val localEngine = monoEngine ?: error("Сначала выбери локальную модель .litertlm")
                val turn = localEngine.respond(clean, worldState) { part ->
                    emitSignal("mana_response_chunk", part)
                }
                turn.worldAction?.let { emitSignal("mana_world_action", it) }
                emitSignal("mana_response_complete", turn.text)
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
        try { monoEngine?.close() } catch (_: Exception) {}
        monoEngine = null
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
