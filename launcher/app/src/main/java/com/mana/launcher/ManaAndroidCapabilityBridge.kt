package com.mana.launcher

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import com.mana.os.core.SecurityGrant
import java.util.Locale

/**
 * Small permission-bounded Android action bridge for the first MANA AI stage.
 * It launches system-owned UI or changes simple device preferences; it does not
 * use root, shell, hidden APIs or accessibility to bypass Android security.
 */
internal class ManaAndroidCapabilityBridge(
    context: Context,
    private val security: ManaSecurityService,
    private val hydra: ManaHydraRegistry
) {
    private val appContext = context.applicationContext

    fun register() {
        registerTool("device.open_settings", "device.settings", ::openSettings)
        registerTool("device.open_url", "device.web", ::openUrl)
        registerTool("device.launch_app", "device.apps.launch", ::launchApp)
        registerTool("device.dial", "device.phone.dial", ::dial)
        registerTool("device.compose_sms", "device.sms.compose", ::composeSms)
        registerTool("device.open_camera", "device.camera.open", ::openCamera)
        registerTool("device.set_volume", "device.audio.volume", ::setVolume)
        registerTool("device.set_brightness", "device.display.brightness", ::setBrightness)
    }

    private fun registerTool(
        id: String,
        permission: String,
        action: (String) -> String
    ) {
        hydra.register(object : ManaHydraTool {
            override val id: String = id
            override val capability = SecurityCapability(OWNER, permission, SecurityAction.EXECUTE)
            override fun execute(input: String): String = action(input)
        })
        // These capabilities only invoke Android-supported intents or bounded
        // device controls. Sensitive APIs (e.g. direct SMS/calling) are not used.
        security.ensureGrant(SecurityGrant(SecurityCapability(OWNER, permission, SecurityAction.EXECUTE)))
    }

    private fun openSettings(input: String): String {
        val key = input.trim().lowercase(Locale.ROOT)
        val actions = mapOf(
            "wifi" to Settings.ACTION_WIFI_SETTINGS,
            "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
            "display" to Settings.ACTION_DISPLAY_SETTINGS,
            "battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
            "sound" to Settings.ACTION_SOUND_SETTINGS,
            "location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            "apps" to Settings.ACTION_APPLICATION_SETTINGS,
            "accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
            "system" to Settings.ACTION_SETTINGS
        )
        val action = actions[key] ?: error("Unknown settings panel. Use wifi, bluetooth, display, battery, sound, location, apps, accessibility or system.")
        appContext.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Opened Android settings panel: $key"
    }

    private fun openUrl(input: String): String {
        val uri = Uri.parse(input.trim())
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        require(scheme == "https" || scheme == "http") { "Only HTTP and HTTPS links can be opened." }
        require(!uri.host.isNullOrBlank()) { "The URL has no host." }
        appContext.startActivity(
            Intent(Intent.ACTION_VIEW, uri)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "Opened web page: ${uri.host}"
    }

    private fun launchApp(input: String): String {
        val packageName = input.trim()
        require(packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) { "Invalid Android package name." }
        val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
            ?: error("Application is not installed or is not visible to MANA: $packageName")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        return "Launched application: $packageName"
    }

    private fun dial(input: String): String {
        val number = input.trim()
        require(number.matches(Regex("[+0-9() .-]{3,32}"))) { "Invalid phone number." }
        val uri = Uri.fromParts("tel", number.filterNot { it.isWhitespace() }, null)
        appContext.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Opened the system dialer with the requested number. No call was placed."
    }

    private fun composeSms(input: String): String {
        val delimiter = input.indexOf("||")
        require(delimiter > 0) { "SMS input format: phone_number || message" }
        val number = input.substring(0, delimiter).trim()
        val message = input.substring(delimiter + 2).trim()
        require(number.matches(Regex("[+0-9() .-]{3,32}"))) { "Invalid phone number." }
        require(message.isNotBlank() && message.length <= 4_000) { "SMS message is empty or too long." }
        val uri = Uri.fromParts("smsto", number.filterNot { it.isWhitespace() }, null)
        appContext.startActivity(
            Intent(Intent.ACTION_SENDTO, uri)
                .putExtra("sms_body", message)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "Opened the messaging app with the message prepared. The message has not been sent."
    }

    private fun openCamera(input: String): String {
        appContext.startActivity(
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "Opened the installed camera application. No photo was taken automatically."
    }

    private fun setVolume(input: String): String {
        val parts = input.trim().split(Regex("\\s+"), limit = 2)
        require(parts.size == 2) { "Volume input format: media 5, ring 3, alarm 4 or notification 2." }
        val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (parts[0].lowercase(Locale.ROOT)) {
            "media" -> AudioManager.STREAM_MUSIC
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification" -> AudioManager.STREAM_NOTIFICATION
            else -> error("Unknown audio stream.")
        }
        val level = parts[1].toIntOrNull() ?: error("Volume level must be an integer.")
        val maximum = manager.getStreamMaxVolume(stream)
        require(level in 0..maximum) { "Volume must be in the range 0..$maximum." }
        manager.setStreamVolume(stream, level, 0)
        return "Set ${parts[0]} volume to $level of $maximum."
    }

    private fun setBrightness(input: String): String {
        val level = input.trim().toIntOrNull() ?: error("Brightness must be an integer from 0 to 255.")
        require(level in 0..255)
        if (!Settings.System.canWrite(appContext)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${appContext.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            error("Android opened the special Write Settings permission page. Grant it, then repeat the brightness request.")
        }
        check(Settings.System.putInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, level)) {
            "Android refused the brightness update."
        }
        return "Set screen brightness to $level of 255."
    }

    private companion object {
        const val OWNER = "owner"
    }
}
