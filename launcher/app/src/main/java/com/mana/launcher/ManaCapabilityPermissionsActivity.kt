package com.mana.launcher

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.app.AlertDialog
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import com.mana.os.core.SecurityGrant
import com.mana.os.core.ManaSecurityState

/**
 * Owner-facing management for MANA's own Hydra capability policy.
 *
 * These controls change only MANA's exact principal/resource/action grants.
 * Android runtime permissions, special access, app-ops and OS security remain
 * independently enforced by Android.
 */
class ManaCapabilityPermissionsActivity : ComponentActivity() {
    private val pageBackground = Color.rgb(4, 7, 14)
    private val cardBackground = Color.rgb(13, 32, 59)
    private val accent = Color.rgb(84, 200, 245)
    private val foreground = Color.rgb(234, 244, 255)
    private val muted = Color.rgb(150, 174, 198)

    private lateinit var root: LinearLayout
    private var binder: ManaEngineService.LocalBinder? = null
    private var bound = false

    private val contactsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        renderPolicy(
            if (granted) "Android разрешил MANA доступ к контактам. Теперь отдельно выдай Hydra-разрешение contacts.lookup."
            else "Android не выдал доступ к контактам. Поиск контактов останется недоступен."
        )
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service as? ManaEngineService.LocalBinder
            renderPolicy()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            renderPolicy("Связь с MANA Engine прервана. Переподключись или обнови экран.")
        }

        override fun onBindingDied(name: ComponentName?) {
            binder = null
            renderPolicy("Служба MANA Engine завершилась. Открой экран заново.")
        }

        override fun onNullBinding(name: ComponentName?) {
            binder = null
            renderPolicy("MANA Engine не предоставил Binder.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
            setBackgroundColor(pageBackground)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        renderPolicy("Подключаюсь к MANA Engine…")
    }

    override fun onStart() {
        super.onStart()
        if (!bound) {
            bound = bindService(
                Intent(this, ManaEngineService::class.java),
                connection,
                Context.BIND_AUTO_CREATE
            )
            if (!bound) renderPolicy("Не удалось подключиться к MANA Engine.")
        }
    }

    override fun onStop() {
        if (bound) {
            runCatching { unbindService(connection) }
            bound = false
        }
        binder = null
        super.onStop()
    }

    private fun renderPolicy(message: String? = null) {
        root.removeAllViews()
        root.addView(text("Разрешения и инструменты MANA", 23, foreground, true))
        root.addView(
            text(
                "Здесь настраиваются постоянные права Hydra для владельца. Разрешение или запрет относится к точной паре ресурса и действия.",
                13,
                muted
            )
        )
        root.addView(actionButton("Обновить список") { renderPolicy() })

        val hasAndroidContactsPermission =
            checkSelfPermission(Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        root.addView(
            text(
                if (hasAndroidContactsPermission) "Android READ_CONTACTS: разрешено"
                else "Android READ_CONTACTS: не разрешено",
                13,
                if (hasAndroidContactsPermission) accent else Color.rgb(255, 190, 130)
            )
        )
        if (!hasAndroidContactsPermission) {
            root.addView(actionButton("Разрешить Android-доступ к контактам") {
                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            })
        }

        if (message != null) {
            root.addView(text(message, 13, accent))
        }

        val current = binder
        if (current == null) {
            root.addView(text("MANA Engine ещё не подключён.", 13, muted))
            return
        }
        if (!current.isInitializationComplete()) {
            root.addView(text("MANA Engine запускается. Нажми «Обновить список» после завершения запуска.", 13, accent))
            return
        }
        current.initializationError()?.let { error ->
            root.addView(text("Не удалось открыть хранилище разрешений: $error", 13, Color.rgb(255, 170, 140)))
            root.addView(text("Политика не сброшена. Сначала восстанови зашифрованный файл разрешений.", 12, muted))
            return
        }
        val policy = runCatching { current.capabilityPolicySnapshot() }.getOrElse { error ->
            root.addView(text("Не удалось прочитать политику: ${error.message}", 13, Color.rgb(255, 170, 140)))
            return
        }
        val allowed = policy.grants.associateBy { it.capability }
        val denied = policy.explicitDenials
        val registered = runCatching { current.registeredCapabilities() }.getOrElse { emptyList() }
        val capabilities = (registered + allowed.keys + denied)
            .filter { it.principal == OWNER }
            .distinct()
            .sortedWith(compareBy<SecurityCapability> { it.resource }.thenBy { it.action.name })

        root.addView(text("Постоянные правила: ${capabilities.size}", 15, accent, true))
        if (capabilities.isEmpty()) {
            root.addView(text("Пока нет зарегистрированных правил Hydra.", 13, muted))
        }

        capabilities.forEach { capability ->
            val grant = allowed[capability]
            val isDenied = capability in denied
            addCapabilityRow(capability, grant, isDenied)
        }

        root.addView(
            text(
                "Важно о приватности: разрешая чтение личной памяти, чувствительной памяти, Diary, рефлексий, контактов или Life Manager, ты разрешаешь передавать соответствующие результаты подключённой сессии Hermes. Если в Hermes выбран облачный провайдер, данные могут обрабатываться этим провайдером согласно его настройкам. Выдавай такие права только при доверии к текущей конфигурации Hermes.",
                12,
                Color.rgb(255, 205, 132)
            )
        )
        root.addView(
            text(
                "Разрешения MANA не могут сами включить отсутствующие разрешения Android. Камера, настройки системы, доступ к файлам, контактам и другие защищённые функции всё равно подчиняются правилам Android и подтверждению владельца.",
                12,
                muted
            )
        )
    }

    private fun addCapabilityRow(
        capability: SecurityCapability,
        grant: SecurityGrant?,
        isDenied: Boolean
    ) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(10))
            setBackgroundColor(cardBackground)
        }
        card.addView(text(friendlyName(capability.resource), 15, foreground, true))
        card.addView(text(capability.resource, 12, muted))
        card.addView(text("Действие: ${capability.action.name} • Владелец: ${capability.principal}", 12, muted))
        val status = when {
            isDenied -> "Постоянно запрещено"
            grant?.expiresAt != null -> "Разрешено до ${grant.expiresAt}"
            grant != null -> "Разрешено постоянно"
            else -> "Нет разрешения"
        }
        card.addView(text(status, 13, if (isDenied) Color.rgb(255, 170, 140) else accent, true))
        val actionText = if (grant != null && !isDenied) "Запретить постоянно" else "Разрешить постоянно"
        card.addView(actionButton(actionText) {
            val allow = !(grant != null && !isDenied)
            val confirmation = if (allow) {
                "Постоянно разрешить MANA выполнять действие «${capability.action.name}» для ресурса «${capability.resource}» от имени владельца?"
            } else {
                "Постоянно запретить MANA выполнять действие «${capability.action.name}» для ресурса «${capability.resource}»? Это правило сохранится после перезапуска."
            }
            AlertDialog.Builder(this)
                .setTitle(if (allow) "Выдать разрешение" else "Отозвать разрешение")
                .setMessage(confirmation)
                .setNegativeButton("Отмена", null)
                .setPositiveButton(if (allow) "Разрешить" else "Запретить") { _, _ ->
                    runCatching {
                        binder?.setCapabilityPermission(capability.resource, capability.action, allow)
                            ?: error("MANA Engine is not connected")
                    }.onFailure { error ->
                        renderPolicy("Не удалось изменить правило: ${error.message}")
                        return@setPositiveButton
                    }
                    renderPolicy("Правило сохранено в зашифрованной политике MANA.")
                }
                .show()
        })
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun friendlyName(resource: String): String = when (resource) {
        "device.settings" -> "Открытие системных настроек"
        "device.web" -> "Открытие веб-ссылок"
        "device.apps.launch" -> "Запуск приложений"
        "device.phone.dial" -> "Открытие системного номеронабирателя"
        "device.sms.compose" -> "Подготовка SMS без отправки"
        "device.camera.open" -> "Открытие существующей камеры"
        "device.audio.volume" -> "Изменение громкости"
        "device.display.brightness" -> "Изменение яркости"
        "memory.public.read" -> "Поиск по публичной памяти MANA"
        "memory.public.stats" -> "Статистика публичной памяти"
        "skills.catalog.read" -> "Поиск проверенных навыков"
        "skills.execute" -> "Запуск проверенных навыков"
        "engine.status.read" -> "Просмотр состояния MANA Engine"
        "personality.state.read" -> "Чтение устойчивой модели личности MANA"
        "personality.reflections.read" -> "Чтение личных рефлексий MANA"
        "personality.goals.write" -> "Изменение личных целей MANA"
        "memory.personal.read" -> "Чтение личной памяти MANA"
        "memory.sensitive.read" -> "Чтение чувствительной памяти MANA"
        "memory.personal.write" -> "Запись личной памяти MANA"
        "memory.sensitive.write" -> "Запись чувствительной памяти MANA"
        "diary.entries.read" -> "Чтение личного дневника MANA"
        "diary.entries.write" -> "Создание и изменение записей дневника MANA"
        "contacts.lookup" -> "Поиск имени по одному номеру в адресной книге"
        "life.tasks.read" -> "Чтение личных задач MANA Life Manager"
        "life.tasks.write" -> "Создание и выполнение задач MANA Life Manager"
        "receptionist.policy.read" -> "Чтение настроек Smart Receptionist"
        "receptionist.assessment.read" -> "Оценка входящего вызова Smart Receptionist"
        else -> resource
    }

    private fun actionButton(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        setTextColor(this@ManaCapabilityPermissionsActivity.foreground)
        setBackgroundColor(cardBackground)
        gravity = Gravity.CENTER
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) }
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val OWNER = "owner"
    }
}
