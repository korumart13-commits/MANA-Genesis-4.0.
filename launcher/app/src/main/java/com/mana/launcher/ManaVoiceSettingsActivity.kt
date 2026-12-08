package com.mana.launcher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/** Owner-facing settings for the existing Android speech services. */
class ManaVoiceSettingsActivity : Activity() {
    private val backgroundColor = Color.rgb(7, 20, 38)
    private val surface = Color.rgb(16, 43, 80)
    private val surfaceAlt = Color.rgb(12, 34, 63)
    private val accent = Color.rgb(84, 200, 245)
    private val foreground = Color.rgb(234, 244, 255)
    private val muted = Color.rgb(164, 190, 216)
    private val outline = Color.rgb(30, 75, 116)

    private var previewTts: TextToSpeech? = null
    private var ttsReady = false
    private var russianVoices: List<Voice> = emptyList()
    private var selectedVoiceName: String? = null
    private var speechRate = DEFAULT_RATE
    private var pitch = DEFAULT_PITCH
    private lateinit var ttsStatus: TextView
    private lateinit var voiceSummary: TextView
    private lateinit var rateSummary: TextView
    private lateinit var pitchSummary: TextView
    private lateinit var recognitionStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        speechRate = prefs.getFloat(KEY_RATE, DEFAULT_RATE).coerceIn(MIN_RATE, MAX_RATE)
        pitch = prefs.getFloat(KEY_PITCH, DEFAULT_PITCH).coerceIn(MIN_PITCH, MAX_PITCH)
        selectedVoiceName = prefs.getString(KEY_VOICE, null)

        val scroll = android.widget.ScrollView(this).apply {
            setBackgroundColor(backgroundColor)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(26), dp(20), dp(28))
        }
        scroll.addView(root)

        addText(root, "MANA Voice", 28, foreground, true)
        addText(root, "Голос и распознавание речи", 14, accent, true, dp(4), dp(7))
        addText(root,
            "Голосовые функции используют службы Android. Прослушивание начинается только после нажатия микрофона; эта страница не включает облачную отправку.",
            12, muted, false, 0, dp(18))

        val speechCard = createCard()
        addText(speechCard, "СИНТЕЗ РЕЧИ", 11, accent, true)
        ttsStatus = text("Проверяем русский голосовой пакет…", 13, muted, false)
        speechCard.addView(ttsStatus, margins(-1, -2, 0, dp(6), 0, dp(8)))
        voiceSummary = text("Голос: автоматический выбор", 13, foreground, true)
        speechCard.addView(voiceSummary)
        speechCard.addView(action("Выбрать русский голос", "Офлайн-голоса идут первыми; сетевые варианты отмечены отдельно.") {
            showVoicePicker()
        })
        speechCard.addView(action("Проверить голос", "Проиграть короткую тестовую фразу.") {
            previewVoice()
        })

        rateSummary = text("", 12, accent, true)
        speechCard.addView(rateSummary, margins(-1, -2, 0, dp(14), 0, dp(3)))
        val rateSeek = SeekBar(this).apply {
            max = 100
            progress = valueToProgress(speechRate, MIN_RATE, MAX_RATE)
        }
        rateSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                speechRate = progressToValue(value, MIN_RATE, MAX_RATE)
                updateSliderLabels()
                applyPreviewVoice()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        speechCard.addView(rateSeek, margins(-1, -2, 0, 0, 0, dp(10)))

        pitchSummary = text("", 12, accent, true)
        speechCard.addView(pitchSummary, margins(-1, -2, 0, dp(3), 0, 0))
        val pitchSeek = SeekBar(this).apply {
            max = 100
            progress = valueToProgress(pitch, MIN_PITCH, MAX_PITCH)
        }
        pitchSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                pitch = progressToValue(value, MIN_PITCH, MAX_PITCH)
                updateSliderLabels()
                applyPreviewVoice()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        speechCard.addView(pitchSeek, margins(-1, -2, 0, 0, 0, dp(5)))
        speechCard.addView(action("Настройки синтеза Android", "Управление движками и установленными языковыми пакетами.") {
            openSystemSettings(Settings.ACTION_SETTINGS)
        })
        root.addView(speechCard, margins(-1, -2, 0, 0, 0, dp(12)))

        val recognitionCard = createCard()
        addText(recognitionCard, "РАСПОЗНАВАНИЕ РЕЧИ", 11, accent, true)
        recognitionStatus = text("", 13, foreground, false)
        recognitionCard.addView(recognitionStatus, margins(-1, -2, 0, dp(5), 0, dp(5)))
        recognitionCard.addView(action("Разрешения микрофона", "Открыть системную карточку приложения MANA.") {
            openSystemSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        })
        recognitionCard.addView(action("Настройки Android", "Системные языки, распознавание и службы доступности.") {
            openSystemSettings(Settings.ACTION_SETTINGS)
        })
        root.addView(recognitionCard, margins(-1, -2, 0, 0, 0, dp(12)))

        val note = createCard()
        addText(note, "ОФЛАЙН-РЕЖИМ", 11, accent, true)
        addText(note,
            "Офлайн-распознавание требует локального русского языкового пакета и поддержки системного движка. Если офлайн-движок не найден, MANA отдельно предупредит перед запуском распознавания, которое может использовать сеть.",
            12, muted, false, dp(4), 0)
        root.addView(note, margins(-1, -2, 0, 0, 0, dp(14)))

        root.addView(action("Сохранить настройки голоса", "Скорость, высота и выбранный русский голос применяются в MANA.") {
            savePreferences()
        })
        root.addView(action("Назад", "Вернуться к оболочке MANA.") { finish() })
        setContentView(scroll)

        updateSliderLabels()
        updateRecognitionStatus()
        initializePreviewTts()
    }

    private fun initializePreviewTts() {
        previewTts = TextToSpeech(this) { result ->
            val engine = previewTts ?: return@TextToSpeech
            if (result != TextToSpeech.SUCCESS) {
                ttsReady = false
                ttsStatus.text = "Системный синтез речи не удалось запустить."
                return@TextToSpeech
            }
            val language = engine.setLanguage(Locale("ru", "RU"))
            ttsReady = language != TextToSpeech.LANG_MISSING_DATA &&
                language != TextToSpeech.LANG_NOT_SUPPORTED
            russianVoices = engine.voices.orEmpty()
                .filter { it.locale.language == "ru" }
                .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenBy { it.name })
            if (ttsReady) {
                val offline = russianVoices.count { !it.isNetworkConnectionRequired }
                val online = russianVoices.count { it.isNetworkConnectionRequired }
                ttsStatus.text = "Русский синтез доступен • офлайн: $offline • онлайн: $online"
                applyPreviewVoice()
            } else {
                ttsStatus.text = "Русский голосовой пакет не найден. Открой настройки синтеза Android."
            }
            updateVoiceSummary()
        }
    }

    private fun preferredOfflineVoice(): Voice? {
        val hints = listOf("female", "woman", "жен", "alena", "irina")
        return russianVoices.firstOrNull { voice ->
            !voice.isNetworkConnectionRequired && hints.any { voice.name.contains(it, true) }
        } ?: russianVoices.firstOrNull { !it.isNetworkConnectionRequired }
    }

    private fun applyPreviewVoice() {
        val engine = previewTts ?: return
        if (!ttsReady) return
        engine.setSpeechRate(speechRate)
        engine.setPitch(pitch)
        val chosen = selectedVoiceName?.let { name -> russianVoices.firstOrNull { it.name == name } }
            ?: preferredOfflineVoice()
        if (chosen != null) engine.voice = chosen
    }

    private fun showVoicePicker() {
        if (russianVoices.isEmpty()) {
            Toast.makeText(this, "Русские голоса пока не обнаружены.", Toast.LENGTH_LONG).show()
            return
        }
        val items = listOf("Автоматический выбор (приоритет офлайн)") +
            russianVoices.map { voice ->
                val type = if (voice.isNetworkConnectionRequired) "онлайн" else "офлайн"
                "${voice.name} • $type"
            }
        AlertDialog.Builder(this)
            .setTitle("Русский голос")
            .setItems(items.toTypedArray()) { _, which ->
                selectedVoiceName = if (which == 0) null else russianVoices[which - 1].name
                applyPreviewVoice()
                updateVoiceSummary()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun previewVoice() {
        if (!ttsReady) {
            Toast.makeText(this, "Русский синтез речи недоступен.", Toast.LENGTH_LONG).show()
            return
        }
        applyPreviewVoice()
        previewTts?.speak("Привет. Это проверка голоса MANA.",
            TextToSpeech.QUEUE_FLUSH, null, "mana-voice-settings-preview")
    }

    private fun savePreferences() {
        val editor = getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putFloat(KEY_RATE, speechRate)
            .putFloat(KEY_PITCH, pitch)
        if (selectedVoiceName.isNullOrBlank()) editor.remove(KEY_VOICE)
        else editor.putString(KEY_VOICE, selectedVoiceName)
        editor.apply()
        Toast.makeText(this, "Настройки голоса сохранены.", Toast.LENGTH_SHORT).show()
    }

    private fun updateVoiceSummary() {
        val chosen = selectedVoiceName?.let { name -> russianVoices.firstOrNull { it.name == name } }
        voiceSummary.text = chosen?.let {
            "Голос: ${it.name} • ${if (it.isNetworkConnectionRequired) "онлайн" else "офлайн"}"
        } ?: "Голос: автоматический выбор с приоритетом офлайн"
    }

    private fun updateSliderLabels() {
        rateSummary.text = "Скорость речи: ${formatValue(speechRate)}"
        pitchSummary.text = "Высота голоса: ${formatValue(pitch)}"
    }

    private fun updateRecognitionStatus() {
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val systemAvailable = SpeechRecognizer.isRecognitionAvailable(this)
        val offlineAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        recognitionStatus.text = buildString {
            append("Микрофон: ")
            append(if (micGranted) "разрешён" else "ожидает разрешения")
            append("\nСистемное распознавание: ")
            append(if (systemAvailable) "обнаружено" else "не обнаружено")
            append("\nОфлайн-распознавание на устройстве: ")
            append(if (offlineAvailable) "служба обнаружена; русский пакет проверяется при запуске"
                else "не обнаружено")
        }
    }

    private fun openSystemSettings(action: String, data: Uri? = null) {
        try {
            val intent = Intent(action)
            if (data != null) intent.data = data
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "Системный экран настроек недоступен.", Toast.LENGTH_LONG).show()
            }
        } catch (_: SecurityException) {
            Toast.makeText(this, "Android не разрешил открыть этот системный экран.", Toast.LENGTH_LONG).show()
        }
    }

    private fun action(title: String, description: String, run: () -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            backgroundColor = rounded(surfaceAlt, dp(12), outline)
            isClickable = true
            isFocusable = true
            setOnClickListener { run() }
        }
        card.addView(text(title, 13, foreground, true))
        card.addView(text(description, 11, muted, false), margins(-1, -2, 0, dp(3), 0, 0))
        return card
    }

    private fun createCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(13), dp(14), dp(13))
        backgroundColor = rounded(surface, dp(15), outline)
    }

    private fun addText(parent: LinearLayout, value: String, size: Int, color: Int,
        bold: Boolean, top: Int = 0, bottom: Int = 0) {
        parent.addView(text(value, size, color, bold), margins(-1, -2, 0, top, 0, bottom))
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(color: Int, radius: Int, stroke: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun margins(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int) =
        LinearLayout.LayoutParams(width, height).apply { setMargins(left, top, right, bottom) }

    private fun valueToProgress(value: Float, minimum: Float, maximum: Float): Int =
        (((value - minimum) / (maximum - minimum)) * 100f).toInt().coerceIn(0, 100)

    private fun progressToValue(progress: Int, minimum: Float, maximum: Float): Float =
        minimum + (maximum - minimum) * progress.coerceIn(0, 100) / 100f

    private fun formatValue(value: Float) = String.format(Locale.ROOT, "%.2f", value)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        previewTts?.stop()
        previewTts?.shutdown()
        previewTts = null
        super.onDestroy()
    }

    companion object {
        const val PREFERENCES = "mana.settings"
        const val KEY_RATE = "voice_speech_rate"
        const val KEY_PITCH = "voice_speech_pitch"
        const val KEY_VOICE = "voice_tts_voice"
        const val DEFAULT_RATE = 0.92f
        const val DEFAULT_PITCH = 1.06f
        const val MIN_RATE = 0.65f
        const val MAX_RATE = 1.35f
        const val MIN_PITCH = 0.70f
        const val MAX_PITCH = 1.30f
    }
}
