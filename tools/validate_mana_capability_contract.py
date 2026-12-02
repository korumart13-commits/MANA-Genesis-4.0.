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
# A read-only probe must not introduce shell, root, or hidden privilege execution.
for forbidden in ("Runtime.getRuntime().exec", "ProcessBuilder(", "su -c", "setenforce", "mount -o"):
    assert forbidden not in runtime and forbidden not in android, f"Forbidden command execution pattern: {forbidden}"

print(f"Validated {len(required_ids)} registered capabilities, Android grant probes, Binder exposure, and fail-closed dispatch.")
