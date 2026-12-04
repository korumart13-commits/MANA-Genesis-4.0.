package com.mana.agent

object AgentTaskPolicy {
    private val supportedActions = setOf("tap_text", "go_back")
    private val safeNavigationLabels = listOf(
        "open", "settings", "menu", "home", "back", "search", "library", "profile",
        "map", "inventory", "pause", "resume", "play", "start",
        "открыть", "настройки", "меню", "главная", "назад", "поиск",
        "библиотека", "профиль", "карта", "инвентарь", "пауза", "играть", "старт"
    )
    private val sensitiveWords = listOf(
        "delete", "remove", "erase", "purchase", "buy", "pay", "payment",
        "send", "transfer", "post", "publish", "confirm", "subscribe", "unsubscribe",
        "в корзину", "купить", "оплатить", "перевести", "удалить", "отправить",
        "опубликовать", "подтвердить", "подписаться"
    )
    private val sensitivePackages = listOf(
        "bank", "banking", "wallet", "payment", "pay", "password",
        "authenticator", "bitwarden", "keepass", "1password"
    )

    fun rejectionReason(
        action: String,
        targetPackage: String,
        targetText: String,
        requiresConfirmation: Boolean,
        automaticActionsEnabled: Boolean,
        allowedPackages: Set<String>
    ): String? {
        if (action !in supportedActions) return "Действие не поддерживается."
        if (requiresConfirmation) return "Brain запросил подтверждение пользователя."
        if (!automaticActionsEnabled) return "Автоматическое управление выключено."
        if (targetPackage.isBlank() || targetPackage !in allowedPackages) return "Приложение отсутствует в локальном списке разрешений."
        if (sensitivePackages.any { targetPackage.lowercase().contains(it) }) return "Финансовые и аутентификационные приложения запрещены."
        if (action == "tap_text") {
            if (targetText.isBlank() || targetText.length > 120) return "Недопустимая цель на экране."
            val normalized = targetText.trim().lowercase()
            if (sensitiveWords.any { normalized.contains(it) }) return "Действие похоже на отправку, оплату, публикацию или удаление."
            if (safeNavigationLabels.none { normalized == it || normalized.startsWith("$it ") }) {
                return "Автоматическое нажатие разрешено только для ограниченных навигационных элементов."
            }
        }
        return null
    }
}
