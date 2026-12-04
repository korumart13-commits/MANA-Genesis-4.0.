package com.mana.launcher

import com.mana.os.core.ManaHydraTool
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability

/**
 * Explicit, reviewed catalogue of screens that the MANA Brain may offer to open.
 * Presence means an app entry point exists, not that every hardware-dependent feature is ready.
 */
data class ManaModuleRoute(
    val id: String,
    val title: String,
    val entryPoint: String,
    val limitation: String
)

object ManaModuleRoutes {
    val all = listOf(
        ManaModuleRoute("main", "MANA XZ launcher", "MainActivity", "Launcher behavior and default HOME role require owner selection."),
        ManaModuleRoute("avatar", "3D avatar studio", "ManaAvatarPreviewActivity", "Actual rendering, animation and overlay require device validation and overlay permission."),
        ManaModuleRoute("diagnostics", "MANA diagnostics", "ManaDiagnosticsActivity", "Reports observed app state; physical-device checks remain necessary."),
        ManaModuleRoute("system_status", "System and Engine status", "ManaSystemStatusActivity", "App-process diagnostics only; not firmware or full-device recovery."),
        ManaModuleRoute("recovery", "Recovery Hub", "ManaRecoveryHubActivity", "Safe Android settings handoffs; no factory reset, flashing or partition repair."),
        ManaModuleRoute("shield", "MANA Shield", "ManaShieldActivity", "Read-only security posture; not an antivirus or spyware detector."),
        ManaModuleRoute("updates", "App Update Manager", "ManaAppUpdateActivity", "Requires matching stable signer and explicit Android installer confirmation."),
        ManaModuleRoute("games", "Game Intelligence", "ManaGameIntelligenceActivity", "Read-only monitoring and launch list; no arbitrary game screen control."),
        ManaModuleRoute("minecraft", "Minecraft Companion", "ManaMinecraftCompanionActivity", "Exports a Bedrock pack; live Brain-to-world bridge is not implemented."),
        ManaModuleRoute("vehicle", "Vehicle Diagnostics", "ManaVehicleDiagnosticsActivity", "Read-only ELM327 Classic SPP telemetry; physical adapter/car validation required."),
        ManaModuleRoute("devices", "Bluetooth and connected devices", "ManaDevicesActivity", "Shows paired devices and delegates pairing to Android Settings."),
        ManaModuleRoute("integrations", "Cloud and service integrations", "ManaIntegrationSettingsActivity", "Provider keys are owner-supplied; network calls need explicit consent."),
        ManaModuleRoute("engineering", "Engineering Lab", "ManaEngineeringActivity", "Engineering actions remain owner-gated; no silent code or firmware changes."),
        ManaModuleRoute("documents", "Document Storage", "ManaDocumentStorageActivity", "Uses selected SAF folders; no unrestricted whole-device file access."),
        ManaModuleRoute("future_updates", "Future Updates", "ManaFutureUpdatesActivity", "Tracks roadmap items; does not silently download or install code."),
        ManaModuleRoute("adaptive_learning", "Adaptive Learning", "ManaAdaptiveLearningActivity", "Learning scope is owner-configured; personal data is not uploaded by default."),
        ManaModuleRoute("wallpaper", "Wallpaper Studio", "ManaWallpaperStudioActivity", "Local procedural wallpapers; not neural image generation."),
        ManaModuleRoute("control_center", "MANA Control Center", "ManaControlCenterActivity", "Uses supported Android settings panels; does not replace privileged system quick settings.")
    )

    private val byId = all.associateBy { it.id }

    fun find(id: String): ManaModuleRoute? = byId[id]
}

/** Read-only inventory for Brain planning. */
class ManaModuleCatalogHydraTool : ManaHydraTool {
    override val id: String = "modules.catalog"
    override val capability = SecurityCapability("owner", "modules.read", SecurityAction.READ)
    override val parallelSafe: Boolean = true

    override fun execute(input: String): String {
        require(input.isBlank()) { "modules.catalog does not accept arguments." }
        return ManaModuleRoutes.all.joinToString("\n") { route ->
            "${route.id} | ${route.title} | ${route.entryPoint} | ${route.limitation}"
        }
    }
}

/**
 * Opens only an allowlisted MANA screen. It is intentionally not a generic Intent,
 * component-name, URL, shell or reflection launcher. Shogun exposes it through a
 * one-time owner-reviewed plan.
 */
class ManaModuleOpenHydraTool(
    private val openScreen: (String) -> Unit
) : ManaHydraTool {
    override val id: String = "modules.open"
    override val capability = SecurityCapability("owner", "modules.open", SecurityAction.EXECUTE)

    override fun execute(input: String): String {
        require(input == input.trim() && input.length <= 48) { "Provide one exact MANA module id." }
        val route = ManaModuleRoutes.find(input)
            ?: throw IllegalArgumentException("Unknown or unavailable MANA module id.")
        openScreen(route.id)
        return "Открыт раздел MANA: ${route.title}. Ограничения: ${route.limitation}"
    }
}

/** Read-only, live snapshot. The provider must report observed facts, not inferred readiness. */
class ManaModuleStatusHydraTool(
    private val statusProvider: () -> String
) : ManaHydraTool {
    override val id: String = "modules.status"
    override val capability = SecurityCapability("owner", "modules.status", SecurityAction.READ)
    override val parallelSafe: Boolean = true

    override fun execute(input: String): String {
        require(input.isBlank()) { "modules.status does not accept arguments." }
        val snapshot = statusProvider().trim()
        require(snapshot.isNotBlank()) { "MANA runtime status is unavailable." }
        require(snapshot.length <= 8_000) { "MANA runtime status exceeded the safe response limit." }
        return snapshot
    }
}
