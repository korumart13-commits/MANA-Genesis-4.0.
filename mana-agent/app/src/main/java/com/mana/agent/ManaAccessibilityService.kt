package com.mana.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class ManaAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var active: ManaAccessibilityService? = null
            private set
        @Volatile var passwordFieldFocused: Boolean = false
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        AgentLog.add(this, "Accessibility подключён пользователем.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        val source = event.source
        passwordFieldFocused = source?.isPassword == true
        ObservationStore.updatePackage(packageName)
        if (!AgentPrefs.observationEnabled(this)) {
            ObservationStore.clearText()
            return
        }
        if (packageName !in AgentPrefs.allowedPackages(this) || isSensitivePackage(packageName)) return
        if (passwordFieldFocused) return
        val interactionKind = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "click"
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> "focus"
            AccessibilityEvent.TYPE_VIEW_SELECTED -> "select"
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> "scroll"
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "content"
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "window"
            else -> null
        }
        if (interactionKind != null) {
            val elementId = source?.viewIdResourceName.orEmpty()
            val elementClass = event.className?.toString().orEmpty()
            ObservationStore.recordInteraction(packageName, interactionKind, elementId, elementClass)
            AgentScheduler.requestSoon(this)
        }
        val root = rootInActiveWindow ?: return
        val collected = StringBuilder()
        collectVisibleText(root, collected, 0)
        if (collected.isNotBlank()) ObservationStore.updateText(collected.toString())
    }

    private fun collectVisibleText(node: AccessibilityNodeInfo?, output: StringBuilder, depth: Int) {
        if (node == null || depth > 18 || output.length >= 6000 || node.isPassword) return
        if (node.isVisibleToUser) {
            val value = node.text?.toString()?.trim().orEmpty()
            val description = node.contentDescription?.toString()?.trim().orEmpty()
            if (value.isNotEmpty()) output.append(value).append(10.toChar())
            if (description.isNotEmpty() && description != value) output.append(description).append(10.toChar())
        }
        for (i in 0 until node.childCount) collectVisibleText(node.getChild(i), output, depth + 1)
    }

    fun tapText(targetPackage: String, targetText: String): Boolean {
        if (targetPackage !in AgentPrefs.allowedPackages(this) || isSensitivePackage(targetPackage)) return false
        if (ObservationStore.foregroundPackage != targetPackage || passwordFieldFocused) return false
        val normalized = targetText.trim()
        if (normalized.isBlank() || normalized.length > 120 || isSensitiveTarget(normalized)) return false
        val root = rootInActiveWindow ?: return false
        val matches = try { root.findAccessibilityNodeInfosByText(normalized) } catch (_: Exception) { emptyList() }
        val node = matches.firstOrNull { it.isVisibleToUser && it.isEnabled && !it.isPassword } ?: return false
        return clickNodeOrParent(node)
    }

    fun goBack(targetPackage: String): Boolean {
        if (targetPackage !in AgentPrefs.allowedPackages(this) || isSensitivePackage(targetPackage)) return false
        if (ObservationStore.foregroundPackage != targetPackage || passwordFieldFocused) return false
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        repeat(5) {
            val candidate = current ?: return false
            if (candidate.isClickable && candidate.isEnabled) {
                return candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = candidate.parent
        }
        return false
    }

    private fun isSensitiveTarget(value: String): Boolean {
        val v = value.lowercase()
        val forbidden = listOf("delete", "remove", "erase", "purchase", "buy", "pay", "payment",
            "send", "transfer", "post", "publish", "confirm", "subscribe", "unsubscribe",
            "в корзину", "купить", "оплатить", "перевести", "удалить", "отправить", "опубликовать",
            "подтвердить", "подписаться")
        return forbidden.any { v.contains(it) }
    }

    private fun isSensitivePackage(name: String): Boolean {
        val value = name.lowercase()
        return listOf("bank", "banking", "wallet", "payment", "pay", "password",
            "authenticator", "bitwarden", "keepass", "1password",
            "revolut", "wise", "paypal", "coinbase", "binance", "metamask",
            "n26", "monzo", "starling", "hsbc", "barclays", "chase",
            "wellsfargo", "capitalone", "santander", "nordea", "danske",
            "mobilepay", "s-pankki", "sber", "tinkoff", "t-bank", "alfabank",
            "gazprombank", "mirpay").any { value.contains(it) }
    }

    override fun onInterrupt() {
        AgentLog.add(this, "Accessibility прерван Android.")
    }

    override fun onDestroy() {
        if (active === this) active = null
        passwordFieldFocused = false
        super.onDestroy()
    }
}
