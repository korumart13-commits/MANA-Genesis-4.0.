package com.mana.launcher

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import com.mana.brain.ManaAccessMechanism
import com.mana.brain.ManaCapabilityAccess
import com.mana.brain.ManaCapabilityDescriptor

/**
 * Android-side, read-only capability probe.
 *
 * It reports the permissions and owner-enabled modes that are actually present.
 * It never requests/grants permissions, enables Accessibility, creates an ADB
 * session, provisions Device Owner, or fabricates platform-signature access.
 *
 * requiredGrants tokens:
 * - permission:android.permission.NAME (or a raw android.permission.NAME)
 * - role:android.app.role.ROLE_NAME
 * - appop:android:op_name
 * - special:overlay | special:write_settings | special:usage_stats
 * - special:notification_listener:package/Class
 * - accessibility:package/Class
 * - adb:debug_session (requires an app-managed, owner-authorized live session)
 * - device_owner:managed_device
 * - platform:signature
 */
class AndroidManaCapabilityAccess(
    context: Context,
    private val ownerConfirmationAvailable: (String) -> Boolean = { false },
    private val adbDebugSessionActive: () -> Boolean = { false }
) : ManaCapabilityAccess {
    private val app = context.applicationContext
    private val packageManager = app.packageManager
    private val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    private val devicePolicy = app.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    override fun isSupported(descriptor: ManaCapabilityDescriptor): Boolean =
        when (descriptor.mechanism) {
            ManaAccessMechanism.ANDROID_PUBLIC_API,
            ManaAccessMechanism.RUNTIME_PERMISSION,
            ManaAccessMechanism.SPECIAL_APP_ACCESS -> true
            ManaAccessMechanism.SYSTEM_ROLE -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                app.getSystemService(RoleManager::class.java) != null
            ManaAccessMechanism.ACCESSIBILITY_SERVICE -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
            // These are supported Android mechanisms even when the owner has not
            // provisioned/connected them yet. Their current state is reported as a
            // missing grant below, not mislabelled as an unsupported device.
            ManaAccessMechanism.ADB_DEBUG_SESSION -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            ManaAccessMechanism.DEVICE_OWNER -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
            ManaAccessMechanism.PLATFORM_SIGNED_SERVICE ->
                packageManager.checkSignatures(app.packageName, "android") == PackageManager.SIGNATURE_MATCH
        }

    override fun missingGrants(descriptor: ManaCapabilityDescriptor): Set<String> =
        descriptor.requiredGrants.filterNot(::isGrantPresent).toSet()

    override fun hasOwnerConfirmation(capabilityId: String): Boolean =
        ownerConfirmationAvailable(capabilityId)

    private fun isGrantPresent(token: String): Boolean = when {
        // These permissions did not exist on earlier Android releases; the
        // corresponding capability is not gated by them on those releases.
        token == "android.permission.POST_NOTIFICATIONS" && Build.VERSION.SDK_INT < 33 -> true
        token == "android.permission.BLUETOOTH_CONNECT" && Build.VERSION.SDK_INT < 31 -> true
        token.startsWith("permission:") ->
            app.checkSelfPermission(token.removePrefix("permission:")) == PackageManager.PERMISSION_GRANTED
        token.startsWith("android.permission.") ->
            app.checkSelfPermission(token) == PackageManager.PERMISSION_GRANTED
        token.startsWith("role:") -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) false
            else app.getSystemService(RoleManager::class.java)
                ?.isRoleHeld(token.removePrefix("role:")) == true
        }
        token.startsWith("appop:") -> {
            val op = token.removePrefix("appop:")
            runCatching {
                appOps.checkOpNoThrow(op, Process.myUid(), app.packageName) == AppOpsManager.MODE_ALLOWED
            }.getOrDefault(false)
        }
        token == "special:overlay" ->
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(app)
        token == "special:write_settings" ->
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.System.canWrite(app)
        token == "special:usage_stats" -> {
            val mode = runCatching {
                appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName)
            }.getOrDefault(AppOpsManager.MODE_IGNORED)
            mode == AppOpsManager.MODE_ALLOWED
        }
        token.startsWith("special:notification_listener:") ->
            enabledSecureComponent(Settings.Secure.ENABLED_NOTIFICATION_LISTENERS, token.substringAfterLast(':'))
        token.startsWith("accessibility:") ->
            enabledSecureComponent(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, token.removePrefix("accessibility:"))
        token == "adb:debug_session" -> adbDebugSessionActive()
        token == "device_owner:managed_device" -> devicePolicy.isDeviceOwnerApp(app.packageName)
        token == "platform:signature" ->
            packageManager.checkSignatures(app.packageName, "android") == PackageManager.SIGNATURE_MATCH
        else -> false // Unknown grant identifiers fail closed.
    }

    private fun enabledSecureComponent(setting: String, expectedComponent: String): Boolean {
        if (expectedComponent.isBlank()) return false
        val enabled = Settings.Secure.getString(app.contentResolver, setting).orEmpty()
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expectedComponent, ignoreCase = true)) return true
        }
        return false
    }
}
