package com.mana.agent

import java.net.URI

object BridgeUrlPolicy {
    fun validate(raw: String): String? {
        if (raw.isBlank()) return "Укажите адрес MANA Engine Bridge."
        val uri = try { URI(raw.trim()) } catch (_: Exception) { return "Адрес имеет неверный формат." }
        if (!uri.isAbsolute || uri.host.isNullOrBlank()) return "Нужен полный адрес с доменом."
        if (uri.userInfo != null || uri.fragment != null || uri.query != null) return "Логин, пароль, query и fragment в адресе запрещены."
        val scheme = uri.scheme.lowercase()
        val host = uri.host.lowercase()
        if (scheme == "https") return null
        if (scheme == "http" && host in setOf("localhost", "127.0.0.1", "::1")) return null
        return "Для удалённого сервера обязателен HTTPS. HTTP разрешён только для loopback."
    }

    fun normalize(raw: String): String = raw.trim().trimEnd('/')
}
