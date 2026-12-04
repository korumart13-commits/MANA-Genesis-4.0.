package com.mana.launcher

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Read-only ELM327 Classic Bluetooth SPP monitor.
 *
 * Only standard OBD-II Mode 01 sensor queries are sent. There is deliberately no
 * Mode 03/04 DTC operation, actuator command, ECU write, custom command input,
 * or cloud transport. Adapter discovery/pairing stays in Android Settings.
 */
class ManaVehicleDiagnosticsActivity : Activity() {
    private val foreground = 0xFFEAF4FF.toInt()
    private val muted = 0xFF9CB6D4.toInt()
    private val accent = 0xFF54C8F5.toInt()
    private val warning = 0xFFFFC978.toInt()
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var readings: TextView
    @Volatile private var activeSocket: BluetoothSocket? = null
    @Volatile private var pendingSocket: BluetoothSocket? = null
    @Volatile private var connecting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
            setBackgroundColor(0xFF071426.toInt())
        }
        root.addView(text("MANA • VEHICLE DIAGNOSTICS", 22, accent, true))
        root.addView(text(
            "Только чтение стандартных OBD-II Mode 01 датчиков через ELM327 Bluetooth Classic SPP. Нужен уже сопряжённый совместимый адаптер. Показания — сырые данные ECU, не диагноз неисправности.",
            12, muted
        ))
        root.addView(text(
            "Запрещённые операции: очистка DTC, Mode 04, сброс адаптаций, тест исполнительных механизмов, управление двигателем/тормозами/рулём/подушками и любые произвольные команды.",
            12, warning, true
        ))
        status = text("Ожидаю выбора сопряжённого OBD-II адаптера.", 13, foreground, true)
        root.addView(status)
        readings = text("Данные ещё не получены.", 13, foreground)
        root.addView(readings)
        root.addView(button("Обновить список Bluetooth-устройств") { refreshDevices() })
        root.addView(button("Сопряжение / Bluetooth настройки") {
            runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                .onFailure { showMessage("Не удалось открыть Bluetooth настройки: ${it.message}") }
        })
        root.addView(button("Отключить адаптер") { disconnect() })
        setContentView(ScrollView(this).apply { addView(root) })
        refreshDevices()
    }

    override fun onResume() {
        super.onResume()
        if (::root.isInitialized && !connecting) refreshDevices()
    }

    private fun refreshDevices() {
        removeDeviceRows()
        if (!hasBluetoothConnectPermission()) {
            root.addView(text("Для списка сопряжённых устройств Android 12+ требует Nearby Devices.", 12, warning))
            root.addView(button("Разрешить доступ к Bluetooth") {
                if (Build.VERSION.SDK_INT >= 31) {
                    requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH)
                }
            })
            return
        }
        val adapter = bluetoothAdapter()
        if (adapter == null) {
            status.text = "Bluetooth adapter недоступен на этом устройстве."
            root.addView(text("Для автомобиля нужен ELM327 Bluetooth Classic SPP. BLE-only адаптер этим экраном не поддерживается.", 12, muted))
            return
        }
        if (!adapter.isEnabled) {
            status.text = "Bluetooth выключен. Включи его штатно в настройках Android."
            return
        }
        val devices = runCatching { adapter.bondedDevices.orEmpty().toList().sortedBy { it.name.orEmpty().lowercase() } }
            .getOrElse { error ->
                status.text = "Android запретил читать список сопряжённых устройств: ${error.message}"
                return
            }
        if (devices.isEmpty()) {
            status.text = "Сопряжённых устройств не найдено."
            root.addView(text("Сначала выполни обычное сопряжение ELM327 через Bluetooth Settings, затем обнови список.", 12, muted))
            return
        }
        status.text = "Сопряжённых устройств: ${devices.size}. Выбери свой ELM327 адаптер."
        devices.forEach { device ->
            val display = runCatching { device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth-устройство" }
                .getOrDefault("Bluetooth-устройство")
            root.addView(button("ПОДКЛЮЧИТЬ  $display") { connectAndRead(device) })
        }
    }

    private fun removeDeviceRows() {
        // Rebuild the screen after permission/settings handoff so all controls remain deterministic.
        root.removeAllViews()
        root.addView(text("MANA • VEHICLE DIAGNOSTICS", 22, accent, true))
        root.addView(text(
            "Только чтение стандартных OBD-II Mode 01 датчиков через ELM327 Bluetooth Classic SPP. Нужен уже сопряжённый совместимый адаптер. Показания — сырые данные ECU, не диагноз неисправности.",
            12, muted
        ))
        root.addView(text(
            "Запрещённые операции: очистка DTC, Mode 04, сброс адаптаций, тест исполнительных механизмов, управление двигателем/тормозами/рулём/подушками и любые произвольные команды.",
            12, warning, true
        ))
        status = text("Ожидаю выбора сопряжённого OBD-II адаптера.", 13, foreground, true)
        root.addView(status)
        readings = text("Данные ещё не получены.", 13, foreground)
        root.addView(readings)
        root.addView(button("Обновить список Bluetooth-устройств") { refreshDevices() })
        root.addView(button("Сопряжение / Bluetooth настройки") {
            runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                .onFailure { showMessage("Не удалось открыть Bluetooth настройки: ${it.message}") }
        })
        root.addView(button("Отключить адаптер") { disconnect() })
    }

    private fun connectAndRead(device: BluetoothDevice) {
        if (connecting) return
        if (!hasBluetoothConnectPermission()) {
            refreshDevices()
            return
        }
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            showMessage("Включи Bluetooth через настройки Android.")
            return
        }
        disconnect()
        connecting = true
        status.text = "Подключаю ELM327 и настраиваю чтение…"
        readings.text = "Ожидаю ответ адаптера."
        Thread({
            var candidate: BluetoothSocket? = null
            val result = runCatching {
                candidate = device.createRfcommSocketToServiceRecord(SPP_UUID)
                pendingSocket = candidate
                candidate!!.connect()
                activeSocket = candidate
                pendingSocket = null
                sendReadOnlyCommand(candidate!!, "ATZ", 8_000L)
                ManaObd2Protocol.initializationCommands.drop(1).forEach { command ->
                    sendReadOnlyCommand(candidate!!, command, 3_000L)
                }
                val support = sendReadOnlyCommand(candidate!!, ManaObd2Protocol.supportedPidsCommand, 3_000L)
                val values = ManaObd2Protocol.readOnlyPids.map { pid ->
                    val response = sendReadOnlyCommand(candidate!!, pid.command, 3_000L)
                    pid to ManaObd2Protocol.decode(pid, response)
                }
                support to values
            }
            runOnUiThread {
                connecting = false
                result.onSuccess { (supportResponse, values) ->
                    val supported = values.count { it.second != null }
                    status.text = "ELM327 подключён. Ответы стандартных датчиков получены: $supported / ${values.size}. Команды только для чтения."
                    readings.text = buildString {
                        appendLine("ПОДДЕРЖКА PID 01 00")
                        appendLine(supportResponse.trim().ifBlank { "Адаптер не вернул описание поддерживаемых PID." })
                        appendLine()
                        values.forEach { (pid, value) ->
                            appendLine(pid.label + ": " + (value?.let { ManaObd2Protocol.format(it, pid) } ?: "нет данных / не поддерживается"))
                        }
                        appendLine()
                        appendLine("Числа — текущие показания стандартных PID ECU. Они не заменяют сервисную диагностику.")
                    }
                }.onFailure { error ->
                    runCatching { activeSocket?.close() }
                    activeSocket = null
                    runCatching { pendingSocket?.close() }
                    pendingSocket = null
                    runCatching { candidate?.close() }
                    status.text = "Подключение или чтение не выполнено."
                    readings.text = "Причина: ${error.message ?: error.javaClass.simpleName}\nПроверь совместимость Classic SPP, питание адаптера и сопряжение."
                }
            }
        }, "MANA-OBD2-ReadOnly").apply { isDaemon = true; start() }
    }

    private fun sendReadOnlyCommand(socket: BluetoothSocket, command: String, timeoutMs: Long): String {
        require(ManaObd2Protocol.isAllowedCommand(command)) {
            "Команда не входит в read-only whitelist MANA."
        }
        val input = socket.inputStream
        val output = socket.outputStream
        output.write((command + "\r").toByteArray(StandardCharsets.US_ASCII))
        output.flush()

        val response = StringBuilder()
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            while (input.available() > 0) {
                val value = input.read()
                if (value < 0) break
                val ch = value.toChar()
                if (ch == '>') return response.toString()
                if (ch != '\u0000') response.append(ch)
                require(response.length <= MAX_RESPONSE_CHARS) { "ELM327 response exceeded the size limit." }
            }
            Thread.sleep(25L)
        }
        if (response.isNotBlank()) return response.toString()
        throw IOException("ELM327 did not answer the read-only request $command in time.")
    }

    private fun disconnect() {
        val old = activeSocket
        val pending = pendingSocket
        activeSocket = null
        pendingSocket = null
        runCatching { old?.close() }
        runCatching { pending?.close() }
        if (::status.isInitialized) status.text = "OBD-II адаптер отключён."
        if (::readings.isInitialized) readings.text = "Подключение закрыто."
    }

    private fun bluetoothAdapter(): BluetoothAdapter? =
        getSystemService(BluetoothManager::class.java)?.adapter

    private fun hasBluetoothConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BLUETOOTH) refreshDevices()
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(7), 0, dp(7))
            setTextIsSelectable(true)
        }

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        setOnClickListener { action() }
    }

    private fun showMessage(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val REQUEST_BLUETOOTH = 8901
        private const val MAX_RESPONSE_CHARS = 2048
    }
}
