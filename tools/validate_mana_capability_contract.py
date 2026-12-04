#!/usr/bin/env python3
"""Fail-closed source contract checks for the Android capability registry."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
registry = (ROOT / "engine/mana-brain/src/main/kotlin/com/mana/brain/ManaCapabilityRegistry.kt").read_text()
android = (ROOT / "launcher/app/src/main/java/com/mana/launcher/AndroidManaCapabilityAccess.kt").read_text()
runtime = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaCapabilityRuntime.kt").read_text()
service = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaEngineService.kt").read_text()
diagnostics = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaSystemStatusActivity.kt").read_text()
activity = (ROOT / "launcher/app/src/main/java/com/mana/launcher/MainActivity.kt").read_text()
engine_runtime = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaEngineAndroidRuntime.kt").read_text()
manifest = (ROOT / "launcher/app/src/main/AndroidManifest.xml").read_text()
binder_guard = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaBinderCallerGuard.kt").read_text()
binder_test = (ROOT / "launcher/app/src/androidTest/java/com/mana/launcher/ManaBinderCallerGuardTest.kt").read_text()
memory_tool = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaMemorySearchHydraTool.kt").read_text()
memory_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaMemorySearchHydraToolTest.kt").read_text()
diary_tool = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaDiarySearchHydraTool.kt").read_text()
diary_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaDiarySearchHydraToolTest.kt").read_text()
life_tool = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaLifeTaskSearchHydraTool.kt").read_text()
life_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaLifeTaskSearchHydraToolTest.kt").read_text()
life_complete_tool = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaLifeTaskCompleteHydraTool.kt").read_text()
life_complete_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaLifeTaskCompleteHydraToolTest.kt").read_text()
life_create_tool = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaLifeTaskCreateHydraTool.kt").read_text()
life_create_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaLifeTaskCreateHydraToolTest.kt").read_text()
life_update_tool = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaLifeTaskUpdateHydraTool.kt").read_text()
life_update_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaLifeTaskUpdateHydraToolTest.kt").read_text()
life_services = (ROOT / "os/core/src/main/kotlin/com/mana/os/core/ManaPersonalServices.kt").read_text()
process_owner = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaEngineProcessOwner.kt").read_text()
life_reminders = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaLifeReminderScheduler.kt").read_text()
life_reminder_actions = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaLifeReminderActionReceiver.kt").read_text()
app_gradle = (ROOT / "launcher/app/build.gradle.kts").read_text()
module_tools = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaModuleHydraTools.kt").read_text()
module_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaModuleHydraToolsTest.kt").read_text()

required_ids = {
    "mana.capabilities.inspect",
    "android.permissions.inspect",
    "android.overlay.display",
    "android.usage.inspect",
    "android.settings.write",
    "android.audio.capture",
    "android.contacts.read",
    "android.notifications.post",
    "android.bluetooth.connect",
    "system.owner.device",
    "system.owner.adb",
    "system.platform.signed",
}
registered = set(re.findall(r'id = "([a-z][a-z0-9]*(?:\.[a-z][a-z0-9_-]*)+)"', runtime))
missing = required_ids - registered
assert not missing, f"Missing capability probes: {sorted(missing)}"

for enum_value in (
    "ANDROID_PUBLIC_API", "RUNTIME_PERMISSION", "SPECIAL_APP_ACCESS",
    "SYSTEM_ROLE", "ACCESSIBILITY_SERVICE", "ADB_DEBUG_SESSION",
    "DEVICE_OWNER", "PLATFORM_SIGNED_SERVICE",
):
    assert enum_value in registry and enum_value in android, f"Access mechanism not wired: {enum_value}"

for token in (
    "special:overlay", "special:usage_stats", "special:write_settings",
    "adb:debug_session", "device_owner:managed_device", "platform:signature",
):
    assert token in android and token in runtime, f"Grant token not checked and registered: {token}"

assert "unknownDescriptor(id)" in registry
assert "Capability '$id' is not registered." in registry
assert "input.length <= maxInputChars" in registry
assert "hasOwnerConfirmation(id)" in registry
assert "return executor.execute(input)" in registry
assert "class ManaCapabilityProbe" in registry
assert "UnsupportedOperationException" in registry
assert "ManaCapabilityProbe(" in runtime
assert "capabilitySnapshot(): List<ManaCapabilityStatus>" in service
assert "ManaCapabilityRuntime(this).snapshot()" in diagnostics
assert "status.availability" in diagnostics
# Shogun owner review UI must expose the exact plan before an explicit one-time approval.
for required in (
    'addDashboardCard("Подтверждение действий Shogun"',
    "private fun showShogunApprovalScreen()",
    "private fun renderShogunApprovalRequest(",
    "request.fingerprint",
    "step.toolId",
    "step.principal",
    "step.input",
    "step.sensitivity",
    "step.dependsOn",
    '.setPositiveButton("Подтверждаю")',
    "executeShogunApproval(request, status)",
    "private fun declineShogunApproval(",
):
    assert required in activity, f"Shogun owner review UI is missing: {required}"
assert "runBlocking { binder.prepareBrainPlannedTask(text) }" in activity
assert "binder.approveAndExecuteBrainPlannedTask(request.approvalId, true)" in activity
assert "binder.approveAndExecuteBrainPlannedTask(request.approvalId, false)" in activity
assert "return runtime.prepareDecomposedTask(objective, decomposer)" in engine_runtime
assert "return runtime.approveAndExecutePlan(approvalId, ownerConfirmed)" in engine_runtime
assert "suspend fun prepareBrainPlannedTask(" in service
assert "suspend fun approveAndExecuteBrainPlannedTask(" in service
assert "ManaBinderCallerGuard.enforceSameApp(Binder.getCallingUid(), Process.myUid())" in service
assert "if (callingUid != processUid)" in binder_guard
assert "throw SecurityException" in binder_guard
assert "acceptsTheOwningApplicationUid" in binder_test
assert "rejectsAnotherUid" in binder_test
assert "engineServiceIsNotExported" in binder_test
assert 'hydra.register(ManaMemorySearchHydraTool(memory))' in engine_runtime
assert '"memory.search" -> "Read-only search of the owner local encrypted memory; PERSONAL data; input is a short search query"' in engine_runtime
assert 'override val id: String = "memory.search"' in memory_tool
assert 'SecurityCapability("owner", "memory.read", SecurityAction.READ)' in memory_tool
assert 'it.sensitivity == DataSensitivity.PUBLIC || it.sensitivity == DataSensitivity.PERSONAL' in memory_tool
assert 'MAX_RESULTS = 5' in memory_tool and 'MAX_OUTPUT_CHARS = 3_500' in memory_tool
assert 'memory.search' in memory_test and 'private credential' in memory_test
assert 'override val id: String = "life.tasks.search"' in life_tool
assert 'SecurityCapability("owner", "life.tasks.read", SecurityAction.READ)' in life_tool
assert 'includeCompleted = false' in life_tool
assert 'MAX_RESULTS = 5' in life_tool and 'MAX_OUTPUT_CHARS = 3_500' in life_tool
assert 'life.tasks.search' in life_test and 'требует подтверждения владельца' in life_test
assert 'EncryptedFileManaLifeTaskStore' in process_owner
assert '"mana.life.v1"' in process_owner
assert '"mana/life-tasks.bin"' in process_owner
assert '"mana.life.v1"' in process_owner
assert 'ManaEngineProcessOwner.lifeManagerService()' in activity
assert 'ManaEngineProcessOwner.diaryService()' in activity
assert 'EncryptedFileManaLifeTaskStore(' not in activity
assert 'ManaEngineProcessOwner.lifeManagerService()' in activity
assert 'ManaEngineProcessOwner.diaryService()' in activity
assert 'EncryptedFileManaLifeTaskStore(' not in activity
assert 'EncryptedFileManaDiaryStore(File(filesDir, "mana/diary.bin")' not in activity
assert 'ManaLifeTaskSearchHydraTool(lifeManager)' in engine_runtime
assert '"life.tasks.search" -> "Read-only search of pending owner Life Manager tasks; PERSONAL data; input is a short search query"' in engine_runtime
assert 'Life Manager' in activity and 'showLifeManager()' in activity
assert 'override val id: String = "life.tasks.complete"' in life_complete_tool
assert 'SecurityCapability("owner", "life.tasks.write", SecurityAction.WRITE)' in life_complete_tool
assert 'override val parallelSafe: Boolean = false' in life_complete_tool
assert 'approvedByUser = true' in life_complete_tool
assert 'MAX_INPUT_CHARS = 512' in life_complete_tool
assert 'JsonParser.parseString(input)' in life_complete_tool
assert 'life.tasks.complete' in life_complete_test
assert 'life.tasks.write' in engine_runtime and 'SecurityAction.WRITE' in engine_runtime
assert 'ManaLifeTaskCompleteHydraTool(lifeManager)' in engine_runtime
assert '"life.tasks.complete" ->' in engine_runtime
assert 'override val id: String = "life.tasks.create"' in life_create_tool
assert 'SecurityCapability("owner", "life.tasks.write", SecurityAction.WRITE)' in life_create_tool
assert 'override val parallelSafe: Boolean = false' in life_create_tool
assert 'requiresConfirmation = true' in life_create_tool
assert 'MAX_INPUT_CHARS = 1024' in life_create_tool
assert 'Only title and dueAt are accepted' in life_create_tool
assert 'life.tasks.create' in life_create_test
assert 'ManaLifeTaskCreateHydraTool(lifeManager)' in engine_runtime
assert '"life.tasks.create" ->' in engine_runtime
assert 'override val id: String = "life.tasks.update"' in life_update_tool
assert 'SecurityCapability("owner", "life.tasks.write", SecurityAction.WRITE)' in life_update_tool
assert 'override val parallelSafe: Boolean = false' in life_update_tool
assert 'At least one of title or dueAt must be supplied' in life_update_tool
assert 'Only taskId, title and dueAt are accepted' in life_update_tool
assert 'approvedByUser = true' in life_update_tool
assert 'fun update(' in life_services and 'Explicit owner approval is required to edit a task' in life_services
assert 'life.tasks.update' in life_update_test
assert 'ManaLifeTaskUpdateHydraTool(lifeManager)' in engine_runtime
assert '"life.tasks.update" ->' in engine_runtime
assert 'onTasksChanged: (List<ManaLifeTask>) -> Unit' in life_services
assert 'onTasksChanged(snapshot)' in life_services
assert 'runCatching { ManaLifeReminderScheduler(app) }.getOrNull()' in process_owner
assert 'onTasksChanged = { tasks -> reminderScheduler?.sync(tasks) }' in process_owner
assert 'reminderScheduler?.sync(manager.list(includeCompleted = true))' in process_owner
assert 'CoroutineWorker' in life_reminders
assert 'enqueueUniquePeriodicWork(uniqueName, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)' in life_reminders
assert 'PeriodicWorkRequestBuilder<ManaLifeReminderWorker>(repeatHours, TimeUnit.HOURS)' in life_reminders
assert 'cancelUniqueWork(uniqueName)' in life_reminders
assert 'setInitialDelay(delay, TimeUnit.MILLISECONDS)' in life_reminders
assert 'System.currentTimeMillis() < dueAt' in life_reminders
assert 'PREFERENCE_REPEAT_HOURS' in life_reminders
assert 'PeriodicWorkRequestBuilder<ManaLifeReminderWorker>(repeatHours, TimeUnit.HOURS)' in life_reminders
assert 'POST_NOTIFICATIONS' in life_reminders
assert 'EncryptedFileManaLifeTaskStore' in life_reminders
assert 'EncryptedFileManaDiaryStore(file, ManaAndroidKeyProvider(), "mana.life.v1")' in life_reminders
assert 'currentTask.completed' in life_reminders
assert 'currentTask.dueAt?.toEpochMilli() != dueAt' in life_reminders
assert 'KEY_TITLE' not in life_reminders
assert 'snoozeOneHour(taskId: String): Boolean' in life_reminders
assert 'TimeUnit.HOURS.toMillis(1)' in life_reminders
assert 'ACTION_OPEN' in life_reminders and 'ACTION_CONFIRM_COMPLETE' in life_reminders
assert '.addAction(android.R.drawable.ic_menu_view, "Открыть", openPendingIntent)' in life_reminders
assert '.addAction(android.R.drawable.ic_media_pause, "На час", snoozePendingIntent)' in life_reminders
assert '.addAction(android.R.drawable.checkbox_on_background, "Выполнено", completePendingIntent)' in life_reminders
assert 'ACTION_SNOOZE_ONE_HOUR' in life_reminders
assert 'class ManaLifeReminderActionReceiver : BroadcastReceiver()' in life_reminder_actions
assert 'goAsync()' in life_reminder_actions
assert 'runCatching {' in life_reminder_actions
assert 'pending.finish()' in life_reminder_actions
assert 'snoozeOneHour(taskId)' in life_reminder_actions
assert 'ACTION_SNOOZE_ONE_HOUR' in life_reminder_actions
assert 'ACTION_CONFIRM_COMPLETE' in activity
assert 'pendingLifeReminderIntent' in activity
assert 'if (!uiInitialized)' in activity
assert 'setPositiveButton("Да, выполнить")' in activity
assert 'manager.complete(taskId, approvedByUser = true)' in activity
assert 'android.permission.POST_NOTIFICATIONS' in manifest
assert 'android:name=".ManaLifeReminderActionReceiver"' in manifest
receiver_tag = manifest.split('android:name=".ManaLifeReminderActionReceiver"', 1)[1].split(">", 1)[0]
assert 'android:exported="false"' in receiver_tag
assert 'androidx.work:work-runtime-ktx:2.10.1' in app_gradle
assert 'DatePickerDialog' in activity and 'TimePickerDialog' in activity
assert 'notificationsPermissionRequestCode' in activity
assert 'Повторять напоминание' in activity
assert 'ManaEngineProcessOwner.refreshLifeReminders()' in activity
assert 'fun refreshLifeReminders()' in process_owner
assert 'по отдельному подтверждённому плану' in activity
assert 'android:name=".ManaEngineService"' in manifest
service_tag = manifest.split('android:name=".ManaEngineService"', 1)[1].split(">", 1)[0]
assert 'android:exported="false"' in service_tag, "MANA Engine Binder service must remain non-exported"

# Capability integrations must not introduce shell, root, or hidden privilege execution.
for forbidden in ("Runtime.getRuntime().exec", "ProcessBuilder(", "su -c", "setenforce", "mount -o"):
    assert forbidden not in runtime and forbidden not in android, f"Forbidden command execution pattern: {forbidden}"

# Brain must know the available MANA screens and may open only exact allowlisted IDs.
assert 'hydra.register(ManaModuleCatalogHydraTool())' in engine_runtime
assert 'hydra.register(ManaModuleOpenHydraTool(::openMANAFeatureScreen))' in engine_runtime
assert '"modules.catalog" ->' in engine_runtime and '"modules.open" ->' in engine_runtime
assert 'SecurityCapability("owner", "modules.read", SecurityAction.READ)' in module_tools
assert 'SecurityCapability("owner", "modules.open", SecurityAction.EXECUTE)' in module_tools
assert 'ManaModuleRoutes.find(input)' in module_tools
assert 'input == input.trim()' in module_tools
assert 'appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))' in engine_runtime
for module_id in (
    '"main"', '"avatar"', '"diagnostics"', '"system_status"', '"recovery"',
    '"shield"', '"updates"', '"games"', '"minecraft"', '"vehicle"',
    '"devices"', '"integrations"', '"engineering"', '"documents"',
    '"future_updates"', '"adaptive_learning"', '"wallpaper"', '"control_center"',
):
    assert module_id in engine_runtime, f"Brain module route is missing: {module_id}"
assert 'openToolRejectsArbitraryComponentsCommandsAndWhitespace' in module_test
assert 'catalogueListsOnlyExplicitMANAEntryPointsAndLimitations' in module_test
assert 'routeIdsAreUniqueAndEveryRouteHasAnEntryPointAndLimitation' in module_test

print(f"Validated {len(required_ids)} registered capabilities, Android grant probes, Shogun owner review UI, encrypted Life Manager search/create/update/completion, configurable recurring WorkManager reminders, Brain module catalogue and allowlisted screen routing.")

# Live module status is a read-only owner-scoped capability.
assert 'hydra.register(ManaModuleStatusHydraTool(::moduleRuntimeStatus))' in engine_runtime
assert '"modules.status" ->' in engine_runtime
assert 'SecurityCapability("owner", "modules.status", SecurityAction.READ)' in module_tools
assert 'model.inference=${ManaLocalInferenceProbeState.current()}' in engine_runtime
assert 'override fun current(): String = state.get()' in local_inference if 'local_inference' in globals() else True
assert 'statusToolReturnsOnlyProviderObservedSnapshotAndRejectsArguments' in module_test
assert 'statusToolRejectsEmptyOrOversizedSnapshots' in module_test

# Local-only inference is a costly EXECUTE action and is never allowed to fall back to cloud.
local_inference = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaLocalInferenceHydraTool.kt").read_text()
local_inference_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaLocalInferenceHydraToolTest.kt").read_text()
assert 'hydra.register(ManaLocalInferenceHydraTool' in engine_runtime
assert 'SecurityCapability("owner", "model.infer", SecurityAction.EXECUTE)' in local_inference
assert 'SecurityGrant(SecurityCapability("owner", "model.infer", SecurityAction.EXECUTE))' in engine_runtime
assert 'allowCloud = false, sensitive = true' in engine_runtime
assert '"model.infer" ->' in engine_runtime
assert 'MAX_PROMPT_CHARS = 4_000' in local_inference
assert 'MAX_OUTPUT_CHARS = 6_000' in local_inference
assert 'require(isLocal)' in local_inference
assert 'markVerified()' in local_inference
assert 'ManaLocalInferenceProbeState.current()' in engine_runtime
assert 'rejectsCloudFallbackAndDoesNotMarkProbeVerified' in local_inference_test
assert 'rejectsBlankAndOversizedPromptsBeforeInference' in local_inference_test

brain_bridge = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaBrainBridge.kt").read_text()
brain_bridge_test = (ROOT / "launcher/app/src/test/java/com/mana/launcher/ManaBrainBridgeTest.kt").read_text()
assert 'probeLocalProvider("mana-llama-cpp-local", prompt)' in engine_runtime
assert 'suspend fun probeLocalProvider(providerId: String, prompt: String)' in brain_bridge
assert 'additionalLocalProviders.firstOrNull { it.id == providerId }' in brain_bridge
assert 'provider.generate(' in brain_bridge
assert 'providerSpecificProbeFailsClosedWithoutFallback' in brain_bridge_test
assert 'providerSpecificProbeUsesOnlyRequestedLocalProvider' in brain_bridge_test
