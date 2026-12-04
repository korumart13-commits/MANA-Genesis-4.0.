package com.mana.launcher

/**
 * Whitelisted read-only OBD-II Mode 01 protocol for standard ELM327 SPP adapters.
 * No DTC read/clear, ECU write, actuator test, or arbitrary user-supplied command exists.
 */
internal object ManaObd2Protocol {
    data class Pid(val command: String, val response: String, val label: String, val unit: String)

    val initializationCommands = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")
    val readOnlyPids = listOf(
        Pid("010C", "0C", "Обороты двигателя", "об/мин"),
        Pid("010D", "0D", "Скорость автомобиля", "км/ч"),
        Pid("0105", "05", "Температура охлаждающей жидкости", "°C"),
        Pid("0142", "42", "Напряжение блока управления", "В")
    )
    val supportedPidsCommand = "0100"

    fun isAllowedCommand(command: String): Boolean =
        command in initializationCommands || command == supportedPidsCommand ||
            readOnlyPids.any { it.command == command }

    /** Returns the first positive Mode 01 response value, or null for NO DATA/unsupported. */
    fun decode(pid: Pid, response: String): Double? {
        val safe = response.uppercase()
        if ("NO DATA" in safe || "UNABLE TO CONNECT" in safe || "?" in safe || "ERROR" in safe) return null
        val match = Regex("(?i)41\\s*${pid.response}\\s*([0-9A-F]{2})(?:\\s*([0-9A-F]{2}))?")
            .find(response) ?: return null
        val a = match.groupValues[1].toIntOrNull(16) ?: return null
        val b = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }?.toIntOrNull(16) ?: 0
        return when (pid.response) {
            "0C" -> (a * 256 + b) / 4.0
            "0D" -> a.toDouble()
            "05" -> (a - 40).toDouble()
            "42" -> (a * 256 + b) / 1000.0
            else -> null
        }
    }

    fun format(value: Double, pid: Pid): String = when (pid.response) {
        "0C" -> "%.0f %s".format(java.util.Locale.US, value, pid.unit)
        "0D", "05" -> "%.0f %s".format(java.util.Locale.US, value, pid.unit)
        "42" -> "%.2f %s".format(java.util.Locale.US, value, pid.unit)
        else -> "$value ${pid.unit}"
    }
}
