package com.mana.agent

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_CAPTURE = 4108
        private const val REQUEST_MANA_PAIR = 4109
    }

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var endpointField: EditText
    private lateinit var tokenField: EditText
    private lateinit var allowlistField: EditText
    private lateinit var observationSwitch: Switch
    private lateinit var statusView: TextView
    private lateinit var observationView: TextView
    private lateinit var logView: TextView

    private val navy = Color.rgb(7, 20, 38)
    private val panel = Color.rgb(16, 43, 80)
    private val pale = Color.rgb(214, 232, 248)
    private val cyan = Color.rgb(84, 200, 245)
    private val warning = Color.rgb(255, 199, 106)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildDashboard()
        refreshLocalState()
    }

    private fun buildDashboard() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 30, 22, 28)
            setBackgroundColor(navy)
        }
        val scroll = ScrollView(this).apply { addView(root) }

        root.addView(label("MANA AGENT", 28f, Color.WHITE))
        root.addView(label("Исполнительное приложение единой MANA", 14f, cyan))
        root.addView(label("Один Brain · отдельное исполнительное тело · единая память на стороне Brain", 13f, pale))
        statusView = label("BRAIN: НЕ ПОДКЛЮЧЕНА", 16f, warning)
        root.addView(statusView)

        section(root, "1. Подключение к MANA Brain")
        endpointField = input("https://адрес-mana-engine-bridge").apply {
            setText(AgentPrefs.endpoint(this@MainActivity))
        }
        root.addView(endpointField)
        tokenField = input("Токен MANA Bridge").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        root.addView(tokenField)
        root.addView(button("Подключить MANA Brain на этом телефоне") { openLocalManaPairing() })
        root.addView(button("Сохранить и проверить Bridge вручную") { saveAndCheckBridge() })
        root.addView(button("Удалить сохранённый токен") {
            AgentPrefs.clearToken(this)
            tokenField.setText("")
            statusView.text = "ТОКЕН УДАЛЁН"
            statusView.setTextColor(warning)
            AgentLog.add(this, "Сохранённый токен удалён пользователем.")
        })
        root.addView(label(
            "Удалённый адрес обязан использовать HTTPS. HTTP допускается только для localhost/127.0.0.1. Токен шифруется Android Keystore и не попадает в журнал.",
            12f, pale
        ))

        section(root, "2. Автономная работа")
        val autonomous = Switch(this).apply {
            text = "Разрешить MANA Brain ставить задания Agent"
            setTextColor(Color.WHITE)
            textSize = 15f
            isChecked = AgentPrefs.autonomous(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                if (checked && (AgentPrefs.endpoint(this@MainActivity).isBlank() || AgentPrefs.token(this@MainActivity).isNullOrBlank())) {
                    isChecked = false
                    statusView.text = "Сначала настройте подключение к Brain."
                    statusView.setTextColor(warning)
                } else {
                    AgentPrefs.setAutonomous(this@MainActivity, checked)
                    if (checked) {
                        val ok = AgentScheduler.enable(this@MainActivity)
                        if (!ok) {
                            AgentPrefs.setAutonomous(this@MainActivity, false)
                            isChecked = false
                        }
                        statusView.text = if (ok) "АВТОНОМНЫЙ ЦИКЛ ВКЛЮЧЁН" else "ANDROID НЕ ПРИНЯЛ ФОНОВОЕ ЗАДАНИЕ"
                        statusView.setTextColor(if (ok) cyan else warning)
                        AgentLog.add(this@MainActivity, if (ok) "Планировщик автономных задач включён." else "Не удалось включить JobScheduler.")
                    } else {
                        AgentScheduler.disable(this@MainActivity)
                        statusView.text = "АВТОНОМНЫЙ ЦИКЛ ОСТАНОВЛЕН"
                        statusView.setTextColor(warning)
                        AgentLog.add(this@MainActivity, "Автономный цикл остановлен пользователем.")
                    }
                }
            }
        }
        root.addView(autonomous)
        root.addView(label("Android запускает периодические задания примерно раз в 15 минут, когда считает это подходящим. Это не круглосуточный гарантированный процесс.", 12f, pale))

        section(root, "3. Зрение и разрешённые приложения")
        allowlistField = input("Пакеты через запятую, например com.example.game").apply {
            setText(AgentPrefs.allowedPackages(this@MainActivity).joinToString(", "))
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(allowlistField)
        root.addView(button("Сохранить список разрешённых приложений") {
            AgentPrefs.setAllowedPackages(this, allowlistField.text.toString())
            AgentLog.add(this, "Список разрешённых приложений обновлён.")
            refreshLocalState()
        })
        observationSwitch = Switch(this).apply {
            text = "Разрешить MANA наблюдать за экраном"
            setTextColor(Color.WHITE)
            textSize = 15f
            isChecked = AgentPrefs.observationEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                if (checked && AgentPrefs.allowedPackages(this@MainActivity).isEmpty()) {
                    isChecked = false
                    statusView.text = "Сначала укажите приложения, которые MANA может наблюдать."
                    statusView.setTextColor(warning)
                } else {
                    AgentPrefs.setObservationEnabled(this@MainActivity, checked)
                    if (!checked) {
                        ObservationStore.clear()
                        stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
                    }
                    AgentLog.add(this@MainActivity, if (checked) "Наблюдение разрешено пользователем." else "Наблюдение полностью остановлено пользователем.")
                    refreshLocalState()
                }
            }
        }
        root.addView(observationSwitch)
        root.addView(button("Включить службу чтения интерфейса") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(label("В настройках Android включите MANA Agent вручную. Для приложений из списка MANA может читать доступный текст и сохранять метаданные нажатий, фокуса, прокрутки и смены окон. Введённый текст и координаты касаний не записываются. Фильтр банковских/парольных приложений основан на признаках имени пакета и не является полной классификацией: не добавляйте такие приложения в список.", 12f, pale))
        root.addView(button("Начать наблюдение экрана (системное разрешение)") {
            if (AgentPrefs.allowedPackages(this).isEmpty()) {
                statusView.text = "Сначала укажите хотя бы один пакет приложения."
                statusView.setTextColor(warning)
            } else if (!AgentPrefs.observationEnabled(this)) {
                statusView.text = "Сначала включите переключатель «Разрешить MANA наблюдать за экраном»."
                statusView.setTextColor(warning)
            } else {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                @Suppress("DEPRECATION")
                startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
            }
        })
        root.addView(button("Полностью остановить наблюдение") {
            AgentPrefs.setObservationEnabled(this, false)
            observationSwitch.isChecked = false
            ObservationStore.clear()
            stopService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
            AgentLog.add(this, "Наблюдение и захват экрана полностью остановлены.")
            refreshLocalState()
        })

        val share = CheckBox(this).apply {
            text = "Разрешить отправку OCR-текста в MANA Brain по её заданию"
            setTextColor(Color.WHITE)
            isChecked = AgentPrefs.shareObservations(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                AgentPrefs.setShareObservations(this@MainActivity, checked)
                if (!checked) ObservationStore.clearText()
                AgentLog.add(this@MainActivity, if (checked) "Передача OCR Brain разрешена." else "Передача OCR Brain отключена.")
            }
        }
        root.addView(share)
        root.addView(button("Передать текущее OCR-наблюдение Brain вручную") { sendCurrentObservation() })
        observationView = label("Последнее распознанное содержимое пока отсутствует.", 13f, pale)
        observationView.setTextIsSelectable(true)
        root.addView(observationView)

        section(root, "4. Управление приложениями")
        val actions = Switch(this).apply {
            text = "Разрешить ограниченные автоматические действия"
            setTextColor(Color.WHITE)
            textSize = 15f
            isChecked = AgentPrefs.automaticActions(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                if (checked && AgentPrefs.allowedPackages(this@MainActivity).isEmpty()) {
                    isChecked = false
                    statusView.text = "Сначала задайте список разрешённых приложений."
                    statusView.setTextColor(warning)
                } else {
                    AgentPrefs.setAutomaticActions(this@MainActivity, checked)
                    AgentLog.add(this@MainActivity, if (checked) "Ограниченные действия разрешены в allowlist." else "Автоматические действия выключены.")
                }
            }
        }
        root.addView(actions)
        root.addView(label("Поддерживаются только точечный tap по текстовому элементу и Back в активном приложении из списка. Покупки, платежи, отправка, публикация, удаление и подтверждения блокируются. Задания, помеченные Brain как требующие подтверждения, не выполняются автоматически.", 12f, pale))

        section(root, "5. Журнал и диагностика")
        root.addView(button("Обновить состояние и журнал") { refreshLocalState() })
        root.addView(button("Очистить локальный журнал") {
            AgentLog.clear(this)
            refreshLocalState()
        })
        logView = label("", 11f, pale)
        logView.setTextIsSelectable(true)
        root.addView(logView)

        root.addView(label("MANA Agent 0.2.0 · Brain остаётся единственным источником целей, личности и общей памяти. Нет скрытого наблюдения, обхода защит или исполнения произвольного кода.", 12f, cyan))
        setContentView(scroll)
    }

    private fun openLocalManaPairing() {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("mana://agent/pair"))
        try {
            startActivityForResult(intent, REQUEST_MANA_PAIR)
        } catch (_: Exception) {
            statusView.text = "MANA OS не найдена. Установите и запустите основное приложение MANA."
            statusView.setTextColor(warning)
        }
    }

    private fun saveAndCheckBridge() {
        val base = endpointField.text.toString().trim()
        val policy = BridgeUrlPolicy.validate(base)
        if (policy != null) {
            statusView.text = policy
            statusView.setTextColor(warning)
            return
        }
        AgentPrefs.setEndpoint(this, BridgeUrlPolicy.normalize(base))
        val enteredToken = tokenField.text.toString().trim()
        if (enteredToken.isNotEmpty() && !AgentPrefs.saveToken(this, enteredToken)) {
            statusView.text = "Не удалось защитить токен через Android Keystore."
            statusView.setTextColor(warning)
            return
        }
        if (AgentPrefs.token(this).isNullOrBlank()) {
            statusView.text = "Введите токен MANA Bridge."
            statusView.setTextColor(warning)
            return
        }
        statusView.text = "ПРОВЕРКА СОЕДИНЕНИЯ…"
        statusView.setTextColor(cyan)
        io.execute {
            var reply = BridgeClient(this).health()
            var attempts = 0
            while (!reply.ok && attempts < 5) {
                try { Thread.sleep(450) } catch (_: InterruptedException) { break }
                reply = BridgeClient(this).health()
                attempts++
            }
            runOnUiThread {
                statusView.text = if (reply.ok) "BRAIN BRIDGE ПОДКЛЮЧЁН · ${reply.message}" else "BRIDGE: ${reply.message}"
                statusView.setTextColor(if (reply.ok) cyan else warning)
                AgentLog.add(this, if (reply.ok) "Проверка Brain Bridge успешна." else "Проверка Brain Bridge: ${reply.message}")
                refreshLocalState()
            }
        }
    }

    private fun sendCurrentObservation() {
        val text = ObservationStore.latestText
        if (text.isBlank()) {
            statusView.text = "Нет свежего OCR-текста для передачи."
            statusView.setTextColor(warning)
            return
        }
        if (!AgentPrefs.shareObservations(this)) {
            statusView.text = "Сначала явно разрешите передачу OCR в настройке выше."
            statusView.setTextColor(warning)
            return
        }
        io.execute {
            val reply = BridgeClient(this).submitObservation(text)
            runOnUiThread {
                statusView.text = if (reply.ok) "НАБЛЮДЕНИЕ ПЕРЕДАНО BRAIN" else "ОШИБКА ПЕРЕДАЧИ: ${reply.message}"
                statusView.setTextColor(if (reply.ok) cyan else warning)
                AgentLog.add(this, if (reply.ok) "OCR-наблюдение передано Brain вручную." else "Передача OCR не удалась: ${reply.message}")
                refreshLocalState()
            }
        }
    }

    private fun refreshLocalState() {
        if (::observationView.isInitialized) {
            val text = ObservationStore.latestText
            observationView.text = if (text.isBlank()) "OCR: нет данных. Включите Accessibility для разрешённого приложения и запустите Observer."
                else "Приложение: ${ObservationStore.foregroundPackage}\nОбновлено: ${ObservationStore.capturedAt}\n\n${text.take(1800)}"
        }
        if (::logView.isInitialized) logView.text = AgentLog.read(this).ifBlank { "Журнал пока пуст." }
    }

    private fun section(root: LinearLayout, title: String) {
        root.addView(label(title, 19f, cyan).apply { setPadding(0, 24, 0, 8) })
    }

    private fun label(value: String, size: Float, color: Int): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            setPadding(0, 8, 0, 8)
        }

    private fun input(hintValue: String): EditText =
        EditText(this).apply {
            hint = hintValue
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setPadding(12, 8, 12, 8)
            setBackgroundColor(panel)
            maxLines = 2
        }

    private fun button(title: String, action: () -> Unit): Button =
        Button(this).apply {
            text = title
            setOnClickListener { action() }
        }

    @Deprecated("Deprecated in Android; used to receive the MediaProjection consent result.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_MANA_PAIR) {
            if (resultCode == RESULT_OK && data != null) {
                val pairedEndpoint = data.getStringExtra("mana_agent_endpoint").orEmpty()
                val pairedToken = data.getStringExtra("mana_agent_token").orEmpty()
                if (pairedEndpoint.isNotBlank() && pairedToken.isNotBlank() &&
                    AgentPrefs.saveToken(this, pairedToken)) {
                    AgentPrefs.setEndpoint(this, pairedEndpoint)
                    endpointField.setText(pairedEndpoint)
                    tokenField.setText("")
                    statusView.text = "ТОКЕН ПОЛУЧЕН И ЗАШИФРОВАН — ПРОВЕРКА BRAIN…"
                    statusView.setTextColor(cyan)
                    saveAndCheckBridge()
                } else {
                    statusView.text = "Не удалось сохранить данные сопряжения."
                    statusView.setTextColor(warning)
                }
            } else {
                statusView.text = "Сопряжение отменено."
                statusView.setTextColor(warning)
            }
        } else if (requestCode == REQUEST_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val start = Intent(this, ScreenCaptureService::class.java).apply {
                    action = ScreenCaptureService.ACTION_START
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(start) else startService(start)
                statusView.text = "НАБЛЮДЕНИЕ ЗАПУЩЕНО — СМОТРИТЕ ПОСТОЯННОЕ УВЕДОМЛЕНИЕ"
                statusView.setTextColor(cyan)
            } else {
                statusView.text = "Разрешение на захват экрана не выдано."
                statusView.setTextColor(warning)
            }
        }
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }
}
