#!/usr/bin/env python3
"""Static contract guard for the one-button realme C85 4G MANA installer.

This validates source/documentation wiring only; it is not a device or model-runtime test.
"""
from pathlib import Path
import json
import re
import subprocess

root = Path(__file__).resolve().parents[1]
activity = (root / "launcher/app/src/main/java/com/mana/launcher/MainActivity.kt").read_text()
coordinator = (root / "launcher/app/src/main/java/com/mana/launcher/ManaOneTapSetupCoordinator.kt").read_text()
setup_doc = (root / "launcher/LOCAL_MODEL_SETUP.md").read_text()
wallpaper_studio = (root / "launcher/app/src/main/java/com/mana/launcher/ManaWallpaperStudioActivity.kt").read_text()
wallpaper_worker = (root / "launcher/app/src/main/java/com/mana/launcher/ManaWallpaperWorker.kt").read_text()
avatar_studio = (root / "launcher/app/src/main/java/com/mana/launcher/ManaAvatarPreviewActivity.kt").read_text()
control_center = (root / "launcher/app/src/main/java/com/mana/launcher/ManaControlCenterActivity.kt").read_text()
recovery_hub = (root / "launcher/app/src/main/java/com/mana/launcher/ManaRecoveryHubActivity.kt").read_text()
android_manifest = (root / "launcher/app/src/main/AndroidManifest.xml").read_text()
app_gradle = (root / "launcher/app/build.gradle.kts").read_text()
requirements = (root / "docs/MANA_GENESIS_4_0_NON_NEGOTIABLE_REQUIREMENTS_AND_GAPS.md").read_text()
workflow = (root / ".github/workflows/mana-launcher.yml").read_text()
bootstrap = (root / "platform/bootstrap_aosp16.sh").read_text()
manifest_root = __import__("xml.etree.ElementTree", fromlist=["ElementTree"]).parse(root / "platform/local_manifests/mana.xml").getroot()
package_manifest = json.loads((root / "distribution/Ω/config/mana-package.json").read_text())
module_manifest = json.loads((root / "distribution/Ω/config/modules.json").read_text())
default_settings = json.loads((root / "distribution/Ω/config/default-settings.json").read_text())

local_inference_module = next(module for module in module_manifest["modules"] if module["id"] == "brain.local_inference")
assert module_manifest["modulePolicy"]["localInferenceRequired"] is False
assert local_inference_module["required"] is False
assert "Qwen3_1.7B_Q4_K_M_GGUF_bundled_in_single_APK" in local_inference_module["status"]
assert "llama_cpp_JNI_ARM64_x86_64_GGML_dependencies_included" in local_inference_module["status"]
assert "real_device_inference_validation_pending" in local_inference_module["status"]
assert "no Gemma weights or Gemma install flow" in local_inference_module["model"]
assert 'ndkVersion = "27.2.12479018"' in app_gradle
assert 'abiFilters += setOf("arm64-v8a", "x86_64")' in app_gradle
assert 'path = file("../../os/native/llama-jni/CMakeLists.txt")' in app_gradle
assert 'version = "3.22.1"' in app_gradle
launcher_workflow = (root / ".github/workflows/mana-launcher.yml").read_text()
assert 'for ABI in arm64-v8a x86_64;' in launcher_workflow
assert 'for LIB in libmana_llama_jni.so libllama.so libggml.so libggml-cpu.so libggml-base.so;' in launcher_workflow
assert 'grep -qx "lib/$ABI/$LIB"' in launcher_workflow

native_smoke = (root / "launcher/app/src/androidTest/java/com/mana/launcher/ManaLlamaCppNativeRuntimeSmokeTest.kt").read_text()
assert "JniManaLlamaCppRuntime" in native_smoke
assert 'runtime.loadModel("", contextSize = 512, threads = 1)' in native_smoke
assert "Invalid llama.cpp model configuration" in native_smoke

persona_bridge = (root / "launcher/app/src/main/java/com/mana/launcher/ManaBrainBridge.kt").read_text()
persona_test = (root / "launcher/app/src/test/java/com/mana/launcher/ManaBrainBridgeTest.kt").read_text()
assert "personaLocalProviders" in persona_bridge
assert "ManaPersona.SYSTEM_PROMPT" in persona_bridge
assert "additionalLocalProvidersReceiveTheSharedManaPersona" in persona_test

emulator_script = (root / "tools/run_mana_emulator_smoke.sh").read_text()
emulator_workflow = (root / ".github/workflows/mana-emulator-smoke.yml").read_text()
assert "trap collect_diagnostics EXIT" in emulator_script
assert "logcat -b all -d -t 30000" in emulator_script
assert "mana-emulator-diagnostics" in emulator_workflow
assert "MANA-Android-API${{ matrix.api-level }}-diagnostics" in emulator_workflow

engine_service = (root / "launcher/app/src/main/java/com/mana/launcher/ManaEngineService.kt").read_text()
engine_runtime = (root / "os/core/src/main/kotlin/com/mana/os/core/ManaEngineRuntime.kt").read_text()
android_runtime = (root / "launcher/app/src/main/java/com/mana/launcher/ManaEngineAndroidRuntime.kt").read_text()
assert "startupExecutor.execute" in engine_service
assert "MANA-Engine-Bootstrap" in engine_service
service_on_create = engine_service[engine_service.index("override fun onCreate"):engine_service.index("private fun startGenesisBootstrapJobs")]
assert "ManaEngineProcessOwner.acquire(applicationContext, ManaAndroidKeyProvider())" in service_on_create
assert "ManaEngineProcessOwner.acquire(this, ManaAndroidKeyProvider())" not in service_on_create
assert "Previously verified local model restored" not in engine_service
assert "Bundled Qwen3 activation deferred until the first owner prompt" in engine_service
assert "ensureSavedModelLoaded(this)" not in engine_service
assert "Отчёт первого запуска MANA" in activity

setup_coordinator = (root / "launcher/app/src/main/java/com/mana/launcher/ManaOneTapSetupCoordinator.kt").read_text()
assert '"READY"' in setup_coordinator
assert '"READY_WITH_LIMITATIONS"' in setup_coordinator
assert '"OWNER_ACTION_REQUIRED"' in setup_coordinator
assert 'putString("setup_readiness", reportStatus)' in setup_coordinator

first_boot = (root / "launcher/app/src/main/java/com/mana/launcher/ManaGenesisFirstBootService.kt").read_text()
first_boot_recovery_test = (root / "launcher/app/src/androidTest/java/com/mana/launcher/ManaGenesisCheckpointRecoveryTest.kt").read_text()
assert "if (file.exists()) readCheckpoint()" in first_boot
assert "checkpointReadFailure" in first_boot
assert "ManaEncryptedDataRecovery.preserve" in first_boot
assert "unreadableEncryptedCheckpointIsPreservedAndNotOverwritten" in first_boot_recovery_test
assert "completedWorkStatusSurvivesCheckpointRefresh" in first_boot_recovery_test
assert 'put("workStatuses", statusObject)' in first_boot
assert "recordWorkStatus(" in first_boot
assert "incompleteDependencies" in first_boot
assert "previousStatuses: Map<String, GenesisWorkStatus>" in (root / "os/core/src/main/kotlin/com/mana/os/core/ManaGenesisBacklog.kt").read_text()
assert "previouslyCompletedWorkIsNotRequeuedWhenEvidenceRemainsAvailable" in (root / "os/core/src/test/kotlin/com/mana/os/core/ManaGenesisBacklogTest.kt").read_text()
assert "completedWorkReopensWhenItsRequiredEvidenceDisappears" in (root / "os/core/src/test/kotlin/com/mana/os/core/ManaGenesisBacklogTest.kt").read_text()

engine_runtime = (root / "os/core/src/main/kotlin/com/mana/os/core/ManaEngineRuntime.kt").read_text()
engine_runtime_test = (root / "os/core/src/test/kotlin/com/mana/os/core/ManaEngineRuntimeTest.kt").read_text()
assert "parallelism = decision.workers" in engine_runtime
assert "independentWorkHonorsFailClosedResourceWorkerLimit" in engine_runtime_test
for workflow_path in (
    ".github/workflows/mana-launcher.yml",
    ".github/workflows/mana-emulator-smoke.yml",
    ".github/workflows/mana-android-build.yml",
    ".github/workflows/mana-apk.yml",
    ".github/workflows/mana-android-emulators.yml",
):
    workflow_text = (root / workflow_path).read_text()
    assert "ndk;27.2.12479018" in workflow_text and "cmake;3.22.1" in workflow_text, (
        f"{workflow_path} must install the pinned NDK and CMake for Gradle native builds"
    )

for required in (
    "ManaOneTapSetupCoordinator(applicationContext).run()",
    "initializeUiAfterEngineConnected()",
    "startManaOneTapSetup()",
    "ManaAvatarHomeScreen(",
    "onAvatarLongPress = {",
    "startAvatarVoiceCommand()",
    "onSwipeUp = { showDrawer() }",
    "private fun enterLauncherPage()",
    "page.visibility = View.VISIBLE",
    'hint = "Скажи или напиши MANA…"',
):
    assert required in activity, f"Automatic setup/avatar flow missing: {required}"
on_create = activity[activity.index("override fun onCreate"):activity.index("private fun showOneTapSetupScreen")]
assert "buildShell()" in on_create, "MANA HOME must exist before Engine startup"
assert "loadApps()" in on_create, "App inventory begins before Engine readiness"
assert "startManaOneTapSetup()" in on_create, "First-run setup must begin automatically"
setup_screen = activity[activity.index("private fun showOneTapSetupScreen"):activity.index("private fun startManaOneTapSetup")]
engine_fallback = activity[activity.index("private fun showEngineUnavailableScreen"):activity.index("private fun initializeUiAfterEngineConnected")]
assert "setContentView(" not in setup_screen, "Setup must not replace the real HOME launcher"
assert "setContentView(" not in engine_fallback, "Engine failure must not replace the real HOME launcher"
engine_ui_init = activity[activity.index("private fun initializeUiAfterEngineConnected"):activity.index("override fun onNewIntent")]
assert "buildShell()" not in engine_ui_init, "Engine readiness must not be required to create HOME"
assert "MANA-App-Inventory" in activity, "App inventory work must stay off the UI thread"
assert "override fun onBackPressed()" in activity, "Back must close the composer or return from the app drawer"
assert '"УСТАНОВИТЬ MANA"' not in activity
assert '"ПРОДОЛЖИТЬ УСТАНОВКУ MANA"' not in activity

assert "DownloadManager" not in activity, "Legacy automatic model-download flow must stay out of base setup"

base_support = (root / "launcher/app/src/main/java/com/mana/launcher/ManaAndroidBaseSupport.kt").read_text()
base_support_test = (root / "launcher/app/src/test/java/com/mana/launcher/ManaAndroidBaseSupportTest.kt").read_text()
for required in (
    "ManaAndroidBaseSupport.isSupported(Build.VERSION.SDK_INT, supportedAbis)",
    "ManaAndroidBaseSupport.isTargetRmx5566(",
):
    assert required in coordinator, f"Universal device compatibility policy missing: {required}"
for required in (
    "MIN_API_LEVEL = 29",
    '"arm64-v8a"',
    '"x86_64"',
    "TARGET_API_LEVEL = 36",
    'manufacturer.equals("realme", ignoreCase = true)',
    'model.contains("RMX5566", ignoreCase = true)',
):
    assert required in base_support, f"Device compatibility rule missing: {required}"
for required in (
    "acceptsAndroidTenArm64AsThePortableBaseline",
    "acceptsPackagedX8664EmulatorAbi",
    "rejectsAndroidNineEvenWhenAbiIsPackaged",
    "distinguishesTargetRmx5566FromOtherSupportedPhones",
):
    assert required in base_support_test, f"Compatibility unit test missing: {required}"

# One offline Qwen3 model is bundled in the single APK; no runtime model downloader or Gemma path.
assert not (root / "launcher/app/src/main/java/com/mana/launcher/ManaModelCatalog.kt").exists()
engine_owner = (root / "launcher/app/src/main/java/com/mana/launcher/ManaEngineProcessOwner.kt").read_text()
assert "DolphinLocalProvider" in engine_owner
assert "ManaGgufModelStore(app).installBundledQwen3()" in engine_owner
assert "MANA-Qwen3-FirstBoot" in engine_owner
assert "Qwen3 1.7B Q4_K_M installed" in engine_owner
assert "LocalModelRuntime(" in engine_owner

gguf_store = (root / "launcher/app/src/main/java/com/mana/launcher/ManaGgufModelStore.kt").read_text()
llama_provider = (root / "launcher/app/src/main/java/com/mana/launcher/ManaLlamaCppInferenceProvider.kt").read_text()
model_manager = (root / "os/core/src/main/kotlin/com/mana/os/core/ManaModelManagerService.kt").read_text()
build_gradle = (root / "launcher/app/build.gradle.kts").read_text()
one_apk_workflow = (root / ".github/workflows/mana-xz-one-apk.yml").read_text()
assert "ManaLlamaCppInferenceProvider" in engine_owner
assert "ManaGgufModelStore" in engine_owner
assert "listOf(llamaProvider, dolphinProvider)" in engine_owner
assert "ownerAcceptedLicense" in gguf_store
assert "ModelArtifactIntegrity.matches" in gguf_store
assert "ManaModelManagerService" in gguf_store
assert "installBundledQwen3()" in gguf_store
assert "BUNDLED_QWEN3_ASSET" in gguf_store
assert "RECOMMENDED_MODEL_SHA256" in gguf_store
assert "downloadRecommendedQwen3" not in gguf_store
assert "downloadRecommendedGemma4" not in activity
assert "Gemma" not in activity
assert "ManaLitertLmModelStore" not in engine_owner
assert "MANA-REASONING/1" in llama_provider
assert "JniManaLlamaCppRuntime" in llama_provider
assert "gguf" in model_manager.lower()
assert "Подтверждаю права и импорт" in activity
assert "Intent.ACTION_OPEN_DOCUMENT" in activity
assert "ManaGgufModelStore(app).installBundledQwen3()" in engine_owner

# The avatar interaction surface is conversational, not a model-management/debug dashboard.
composer_start = activity.index("    private fun toggleAvatarPanel(")
composer_end = activity.index("    private fun showPlanner()", composer_start)
composer_source = activity[composer_start:composer_end]
for forbidden in (
    "Проверить локальные backend",
    "Импортировать локальную GGUF-модель",
    "Открыть 3D-аватар MANA",
    "Голос Маны",
    "Закрыть"
):
    assert forbidden not in composer_source, f"Developer control leaked into avatar composer: {forbidden}"
assert 'inputRow.addView(chatInput, LinearLayout.LayoutParams(-1, -2))' in composer_source
assert 'action("➤")' not in composer_source
assert 'action("🎙")' not in composer_source
assert "Голосовой ввод MANA" not in composer_source
assert "Отправить запрос MANA" not in composer_source
assert "rootFrame.addView(page, FrameLayout.LayoutParams(-1, -1))" in activity
assert "private fun startAvatarVoiceCommand()" in activity
assert "prepareManaOfflineQwen" in build_gradle
assert "assets.srcDir(layout.buildDirectory.dir(\"generated/manaQwenAssets\"))" in build_gradle
assert "noCompress += setOf(\"onnx\", \"gguf\")" in build_gradle
assert "Qwen_Qwen3-1.7B-Q4_K_M.gguf" in build_gradle
assert "72c5c3cb38fa32d5256e2fe30d03e7a64c6c79e668ad84057e3bd66e250b24fb" in build_gradle
assert "MANA-XZ-single-APK" in one_apk_workflow
assert "assets/mana/models/Qwen_Qwen3-1.7B-Q4_K_M.gguf" in one_apk_workflow
assert "sha256sum" in one_apk_workflow
assert not (root / ".github/workflows/mana-full-engine-bundle.yml").exists()
assert not (root / ".github/workflows/mana-full-engine-split.yml").exists()
model_catalog = (root / "models/LOCAL_MODEL_CATALOG.md").read_text()
assert "Qwen3 1.7B Q4_K_M" in model_catalog
assert "Gemma" not in model_catalog
assert "Qwen3 1.7B Q4_K_M GGUF" in setup_doc
assert "Gemma не входит" in setup_doc
assert "llama.cpp" in setup_doc
assert "prepareManaOfflineQwen" in setup_doc
assert "Termux" in requirements
assert "УСТАНОВИТЬ MANA" in requirements
assert "app/build/outputs/apk/debug/*.apk" in workflow
assert "app/build/outputs/apk/release/app-release-unsigned.apk" in workflow
assert "MANA-XZ-source.zip" in workflow
assert "MANA-Omega-FULL-INSTALLER.zip" not in workflow
for wallpaper_source in (wallpaper_studio, wallpaper_worker):
    assert "WallpaperManager.FLAG_LOCK" in wallpaper_source
    assert "FLAG_SYSTEM" not in wallpaper_source
assert "PeriodicWorkRequestBuilder<ManaWallpaperWorker>" in wallpaper_studio
assert "coerceIn(15, 180)" in wallpaper_studio
assert "coerceIn(15, 180)" in wallpaper_worker
# The launcher no longer exposes any network model download or Gemma installation action.
assert "downloadRecommendedGemma4" not in activity
assert "verifyLoadedGemma4" not in activity
assert "chooseFullEngineBundle" not in activity
assert "downloadOfficialModel()" not in activity[activity.index("override fun onCreate"):activity.index("override fun onNewIntent")]
assert "Qwen3 1.7B Q4_K_M installed" in engine_owner
assert "DolphinLocalProvider" in (root / "launcher/app/src/main/java/com/mana/launcher/ManaEngineProcessOwner.kt").read_text()
assert "startupExecutor.execute" in engine_service
service_on_create = engine_service[engine_service.index("override fun onCreate"):engine_service.index("private fun startGenesisBootstrapJobs")]
assert "startupExecutor.execute {" in service_on_create
assert "ManaEngineProcessOwner.acquire(applicationContext, ManaAndroidKeyProvider())" in service_on_create
assert "ManaEngineProcessOwner.acquire(this, ManaAndroidKeyProvider())" not in service_on_create
assert "MANA-Engine-Bootstrap" in engine_service
assert "binder.think(" in activity

# Text/voice commands must invoke real actions and leave visible error state, not just show a spinner.
assert "private fun executeSimpleLauncherCommand(prompt: String): Boolean" in activity
assert "if (executeSimpleLauncherCommand(prompt)) return" in activity
for local_command in (
    '"покажи приложения"',
    '"открой модули"',
    '"открой настройки mana"',
    '"открой дневник"',
    '"открой память"',
    '"открой задачи"',
    '"открой планировщик"',
    '"открой приложение "',
):
    assert local_command in activity, f"Allowlisted launcher command missing: {local_command}"
assert "onAvatarLongPress = {" in activity
assert "startAvatarVoiceCommand()" in activity
assert "if (inferenceInProgress)" in activity
assert "binder.engineStatus()" in activity
assert "statusSnapshot(): Pair<ManaEngineState, String?>" in engine_runtime
assert "fun isReady(): Boolean = engineState == ManaEngineState.READY" in engine_runtime
assert "fun isReady(): Boolean = runtime.isReady()" in android_runtime
assert "fun statusSnapshot(): Pair<com.mana.os.core.ManaEngineState, String?> = runtime.statusSnapshot()" in android_runtime
assert "binder.isReady()" in activity

# SpeechRecognizer is destroyed only through the main-thread lifecycle helper.
assert "private fun destroySpeechRecognizer(" in activity
assert "runOnUiThread { destroySpeechRecognizer(recognizer, cancel) }" in activity
assert "SpeechRecognizer.isRecognitionAvailable(this)" in activity
assert "TextToSpeech(applicationContext)" in activity
voice_engine = (root / "launcher/app/src/main/java/com/mana/launcher/ManaOfflineVoiceEngine.kt").read_text()
assert "AudioFormat.ENCODING_PCM_16BIT" in voice_engine
assert "RejectedExecutionException" in voice_engine
assert "AudioTrack.STATE_INITIALIZED" in voice_engine

# The mobile CPU inference profile is intentionally bounded but no longer capped at two cores.
assert "private const val CONTEXT_SIZE = 3_072" in llama_provider
assert "private const val MAX_THREADS = 4" in llama_provider
assert "private const val MAX_OUTPUT_TOKENS = 256" in llama_provider
brain_source = (root / "engine/mana-brain/src/main/kotlin/com/mana/brain/ManaBrain.kt").read_text()
assert "DEFAULT_LOCAL_TIMEOUT_MS = 150_000L" in brain_source
assert "runtimeOverheadMb = maxOf(896L, modelMb / 2L)" in (root / "launcher/app/src/main/java/com/mana/launcher/ManaResourceGovernor.kt").read_text()
home_avatar = (root / "launcher/app/src/main/java/com/mana/launcher/ManaAvatarHomeScreen.kt").read_text()
assert "ManaAvatarHomeScreen(" in activity
assert "combinedClickable(" in home_avatar
assert "onLongClick = onAvatarLongPress" in home_avatar
assert "detectVerticalDragGestures(" in home_avatar
assert "onSwipeUp = { showDrawer() }" in activity
assert "private fun enterLauncherPage()" in activity
assert "SceneView(" in home_avatar and "rememberModelInstance" in home_avatar
assert "БЫСТРЫЕ ВИДЖЕТЫ" not in activity
assert 'navItems = listOf(' not in activity
assert "if (avatarEnabled &&" not in activity
assert "inferenceMutex.withLock" in llama_provider
assert "modelStore.installBundledQwen3()" in llama_provider
assert "bundledQwen3SizeBytes()" in llama_provider
assert "SceneView(" in avatar_studio and "rememberModelInstance" in avatar_studio
assert "mana_avatar_genesis.gltf" in (root / "launcher/app/src/main/java/com/mana/launcher/ManaAvatarAssetSelector.kt").read_text()

for required in (
    "MANA AVATAR STUDIO",
    "avatar_outfit_index",
    "avatar_accessory_enabled",
    "ManaFloatingAvatarService",
    "Settings.canDrawOverlays",
):
    assert required in avatar_studio, f"Avatar studio feature missing: {required}"
for required in (
    "MANA • CONTROL CENTER",
    "ACTION_WIFI_SETTINGS",
    "ACTION_BLUETOOTH_SETTINGS",
    "ACTION_SECURITY_SETTINGS",
    "ACTION_APPLICATION_DETAILS_SETTINGS",
):
    assert required in control_center, f"Control center feature missing: {required}"
assert ".ManaControlCenterActivity" in android_manifest
assert ".ManaRecoveryHubActivity" in android_manifest
for required in (
    "ДИАГНОСТИКА АВТОМОБИЛЯ",
    "ВОССТАНОВЛЕНИЕ СВЯЗИ",
    "ВОССТАНОВЛЕНИЕ СИСТЕМЫ",
    "ACTION_WIRELESS_SETTINGS",
):
    assert required in recovery_hub, f"Recovery hub contract missing: {required}"
vehicle_activity = (root / "launcher/app/src/main/java/com/mana/launcher/ManaVehicleDiagnosticsActivity.kt").read_text()
assert "ACTION_BLUETOOTH_SETTINGS" in vehicle_activity, "OBD-II module must delegate Bluetooth pairing to Android Settings"

lock_screen = (root / "launcher/app/src/main/java/com/mana/launcher/ManaLockScreenActivity.kt").read_text()
for required in (
    "MANA  •  GENESIS 4.0",
    "SimpleDateFormat(\"HH:mm\"",
    "BatteryManager.BATTERY_PROPERTY_CAPACITY",
    "createConfirmDeviceCredentialIntent",
    "Settings.ACTION_SECURITY_SETTINGS",
):
    assert required in lock_screen, f"MANA lock screen feature missing: {required}"
assert ".ManaLockScreenActivity" in android_manifest
assert "Intent(this, ManaLockScreenActivity::class.java)" in activity
assert 'private var appCategory = "Все"' in activity
assert "appCategoryFor(info)" in activity
assert "ЦЕНТР ПРИЛОЖЕНИЙ MANA" in activity
assert "Settings.ACTION_HOME_SETTINGS" in activity
assert "android.intent.category.LAUNCHER" in android_manifest
assert "<queries>" in android_manifest
assert "androidx.compose.material3:material3" in app_gradle

for required in (
    "private fun showContactIntelligence()",
    "private fun showSmartReceptionist()",
    "ManaSmartReceptionistPolicy(settings)",
    "Minecraft Companion",
    "Локальный поиск сохранённого контакта",
):
    assert required in activity, f"Module UI missing: {required}"
# Android's call-screening role is opt-in. The service passes calls through and never records.
call_screening = (root / "launcher/app/src/main/java/com/mana/launcher/ManaCallScreeningService.kt").read_text()
assert 'android:name=".ManaCallScreeningService"' in android_manifest
assert 'android:permission="android.permission.BIND_SCREENING_SERVICE"' in android_manifest
assert "android.telecom.CallScreeningService" in android_manifest
assert "RoleManager.ROLE_CALL_SCREENING" in activity
assert "createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)" in activity
assert "setDisallowCall(false)" in call_screening and "setRejectCall(false)" in call_screening
assert "respondToCall(callDetails, safeResponse)" in call_screening
assert "не записывался" in call_screening
assert "handleCallScreeningIntent(intent)" in activity
assert "showSmartReceptionist()" in activity
assert "pendingOpenReceptionist" in activity
assert "ACTION_OPEN_RECEPTIONIST" in call_screening

qwen_store = gguf_store
qwen_template = (root / "launcher/app/src/main/java/com/mana/launcher/ManaQwen3ChatTemplate.kt").read_text()
qwen_template_test = (root / "launcher/app/src/test/java/com/mana/launcher/ManaQwen3ChatTemplateTest.kt").read_text()
assert "RECOMMENDED_MODEL_SHA256" in qwen_store
assert "ManaQwen3ChatTemplate.format(prompt)" in llama_provider
assert "/no_think" in qwen_template
assert "formatsManaPersonaAndOwnerRequestAsQwenChatMessages" in qwen_template_test
assert "Gemma" not in qwen_store
assert "Gemma" not in llama_provider
assert "Gemma" not in build_gradle

# Launcher and voice assistant are opt-in Android roles; the app never assigns them silently.
assert "requestAssistantRole()" in activity
assert "RoleManager.ROLE_ASSISTANT" in activity
assert "createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)" in activity
assert "requestHomeRole()" in activity
assert "RoleManager.ROLE_HOME" in activity
assert "createRequestRoleIntent(RoleManager.ROLE_HOME)" in activity
assert "Главный экран MANA" in activity
assert "Системный ассистент MANA" in activity

# MANA Shield is a read-only posture report, not an antivirus or an exploit scanner.
shield = (root / "launcher/app/src/main/java/com/mana/launcher/ManaShieldActivity.kt").read_text()
assert ".ManaShieldActivity" in android_manifest
for required in (
    "Build.VERSION.SECURITY_PATCH",
    "signingInfo",
    "FLAG_DEBUGGABLE",
    "FLAG_ALLOW_BACKUP",
    "KeyguardManager",
    "Settings.canDrawOverlays",
    "MANA Shield не является антивирусом",
):
    assert required in shield, f"MANA Shield audit missing: {required}"

# APK updates are validated locally before the standard Android Package Installer is opened.
updater = (root / "launcher/app/src/main/java/com/mana/launcher/ManaAppUpdateActivity.kt").read_text()
updater_test = (root / "launcher/app/src/test/java/com/mana/launcher/ManaAppUpdatePolicyTest.kt").read_text()
file_paths = (root / "launcher/app/src/main/res/xml/mana_file_paths.xml").read_text()
assert ".ManaAppUpdateActivity" in android_manifest
assert "android.permission.REQUEST_INSTALL_PACKAGES" in android_manifest
assert 'name="mana_updates"' in file_paths
assert "FileProvider.getUriForFile" in updater
assert "Intent.ACTION_VIEW" in updater
assert "PackageManager.GET_SIGNING_CERTIFICATES" in updater
assert "MessageDigest.getInstance(\"SHA-256\")" in updater
assert "ManaAppUpdatePolicy.validationError" in updater
assert "Staged APK SHA-256 changed after validation." in updater
assert "rejectsSignerMismatchAndMissingSigners" in updater_test
assert "acceptsOnlyNewerSamePackageSameSignerUpdate" in updater_test

# Minecraft companion is now exported from the installed MANA app as a standard .mcpack.
minecraft_activity = (root / "launcher/app/src/main/java/com/mana/launcher/ManaMinecraftCompanionActivity.kt").read_text()
assert ".ManaMinecraftCompanionActivity" in android_manifest
assert "ManaMinecraftCompanionActivity" in activity
assert "prepareManaMinecraftPack" in app_gradle
assert "MANA_Companion_BP.mcpack" in app_gradle
assert 'assets.open("mana_minecraft/MANA_Companion_BP.mcpack")' in minecraft_activity
assert "MediaStore.Downloads.EXTERNAL_CONTENT_URI" in minecraft_activity
assert "Intent.createChooser" in minecraft_activity
assert "world-side Script API prototype" in minecraft_activity
# The phone-to-world live bridge remains deliberately not advertised as complete.

# Read-only Game Intelligence monitors foreground applications and device resources.
game_activity = (root / "launcher/app/src/main/java/com/mana/launcher/ManaGameIntelligenceActivity.kt").read_text()
assert ".ManaGameIntelligenceActivity" in android_manifest
assert "ManaGameIntelligenceActivity" in activity
assert "ManaGameSessionMonitor" in game_activity
assert "Settings.ACTION_USAGE_ACCESS_SETTINGS" in game_activity
assert "ManaResourceGovernor.snapshot(this)" in game_activity
assert "getLaunchIntentForPackage(packageName)" in game_activity
assert "не читает игровой экран" in game_activity

# Vehicle diagnostics are restricted to safe read-only OBD-II Mode 01 PIDs.
vehicle_activity = (root / "launcher/app/src/main/java/com/mana/launcher/ManaVehicleDiagnosticsActivity.kt").read_text()
obd_protocol = (root / "launcher/app/src/main/java/com/mana/launcher/ManaObd2Protocol.kt").read_text()
obd_test = (root / "launcher/app/src/test/java/com/mana/launcher/ManaObd2ProtocolTest.kt").read_text()
assert ".ManaVehicleDiagnosticsActivity" in android_manifest
assert "ManaVehicleDiagnosticsActivity" in activity
assert "ManaVehicleDiagnosticsActivity" in recovery_hub
assert "BLUETOOTH_CONNECT" in android_manifest
assert "createRfcommSocketToServiceRecord(SPP_UUID)" in vehicle_activity
assert "ManaObd2Protocol.isAllowedCommand(command)" in vehicle_activity
assert "supportedPidsCommand" in vehicle_activity
for pid in ("010C", "010D", "0105", "0142"):
    assert pid in obd_protocol
assert 'assertFalse(ManaObd2Protocol.isAllowedCommand("04"))' in obd_test
assert 'assertFalse(ManaObd2Protocol.isAllowedCommand("03"))' in obd_test
assert "Mode 01" in vehicle_activity
assert "ECU write" in vehicle_activity

diagnostics = (root / "launcher/app/src/main/java/com/mana/launcher/ManaDiagnosticsActivity.kt").read_text()
assert "ManaDiagnosticsActivity" in activity and "ManaRecoveryHubActivity" in activity
assert "ManaEngineProcessOwner.isRunning()" in diagnostics
assert "ManaGgufModelStore(this).activeModel()" in diagnostics
assert "runLocalInferenceProbe()" in diagnostics
assert "provider.generate(\"Диагностическая проверка MANA." in diagnostics
assert "assetExists(\"mana_minecraft/MANA_Companion_BP.mcpack\")" in diagnostics

avatar_smoke = (root / "launcher/app/src/androidTest/java/com/mana/launcher/ManaAvatarPreviewActivitySmokeTest.kt").read_text()
assert "allWardrobeAssetsArePackagedWithFullBodyNodesAndExpressionClips" in avatar_smoke
assert "mana_avatar_genesis_evening_no_accessory.gltf" in avatar_smoke
assert "nodes" in avatar_smoke and "animations" in avatar_smoke

# Release lane intentionally emits the source archive and APK artifacts separately.
assert "MANA-Martynova-FULL-PACKAGE.zip" not in workflow

print("Validated universal MANA XZ Android 10+ setup; RMX5566 remains a separately qualified target profile.")
print("This does not prove physical-device compatibility or local generative inference.")

assert 'MANA_SOURCE_REF="${MANA_SOURCE_REF:-Final}"' in bootstrap
assert '/${MANA_SOURCE_REF}/platform/local_manifests/mana.xml' in bootstrap
manifest_project = manifest_root.find("project")
assert manifest_project is not None
pinned_revision = manifest_project.attrib.get("revision", "")
assert re.fullmatch(r"[0-9a-f]{40}", pinned_revision)
subprocess.run(["git", "cat-file", "-e", f"{pinned_revision}^{{commit}}"], cwd=root, check=True)
subprocess.run(["git", "merge-base", "--is-ancestor", pinned_revision, "HEAD"], cwd=root, check=True)
assert package_manifest["runtime"]["localInferenceRequired"] is False
assert package_manifest["delivery"]["romPathPreserved"] is True
assert package_manifest["runtime"]["requiresGoogleMobileServices"] is False
assert package_manifest["productIdentity"]["productName"] == "MANA"
module_ids = {module["id"] for module in module_manifest["modules"]}
for module_id in ("brain.core", "brain.local_inference", "brain.shogun", "brain.hydra", "brain.microworld", "connectors.google_services", "os.launcher", "os.settings", "os.control_center", "os.system_ui", "os.boot_branding", "os.adaptive_system_merge", "os.recovery_ota"):
    assert module_id in module_ids, f"Ω module registry missing: {module_id}"
assert default_settings["autonomy"]["level"] == "maximum"
assert default_settings["localInference"]["required"] is False
assert default_settings["integrations"]["requiresGoogleMobileServices"] is False
assert "game/minecraft-bedrock/**" in workflow

assert '.github/workflows/mana-android-build.yml' in workflow
# Emulator smoke tests are optional and intentionally excluded from the APK build gate.
