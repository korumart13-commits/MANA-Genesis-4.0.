#!/usr/bin/env python3
"""Contract checks for the MANA <-> Immunity signature-protected Binder link."""
from pathlib import Path
import xml.etree.ElementTree as ET
import sys

ROOT = Path(__file__).resolve().parents[1]
IMMUNITY_ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else ROOT / "apps/Immunity"
manifest_path = ROOT / "launcher/app/src/main/AndroidManifest.xml"
manifest_text = manifest_path.read_text()
manifest = ET.parse(manifest_path).getroot()
android = "{http://schemas.android.com/apk/res/android}"
permissions = {node.attrib.get(android + "name") for node in manifest.findall("uses-permission")}
assert "com.mana.immunity.permission.BRAIN_ACCESS" in permissions

queries = manifest.find("queries")
assert queries is not None
assert any(node.tag == "package" and node.attrib.get(android + "name") == "com.mana.immunity" for node in queries)

aidl = (ROOT / "system/mana/interfaces/src/com/mana/immunity/bridge/IImmunityBridge.aidl").read_text()
for method in ("getSecurityStatusJson", "reportManaEvent", "requestBrainReview", "getPendingBrainActions", "acknowledgeBrainAction"):
    assert method in aidl

client = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaImmunityBridgeClient.kt").read_text()
for token in (
    'IMMUNITY_PACKAGE = "com.mana.immunity"',
    'IMMUNITY_SERVICE = "com.mana.immunity.bridge.ImmunityBridgeService"',
    "Context.BIND_AUTO_CREATE",
    "IImmunityBridge.Stub.asInterface",
    "BRAIN_ACCESS_PERMISSION",
):
    assert token in client, f"Missing MANA bridge client contract: {token}"

service = (ROOT / "launcher/app/src/main/java/com/mana/launcher/ManaEngineService.kt").read_text()
assert "ManaImmunityBridgeClient(this)" in service
assert "immunityBridgeClient?.close()" in service

gradle = (ROOT / "launcher/app/build.gradle.kts").read_text()
assert "aidl = true" in gradle
assert "../../system/mana/interfaces/src" in gradle

# The Immunity permission is signature-protected; debug APKs may communicate only
# when the two apps are built on the same runner with the same debug keystore.
immunity_manifest = ET.parse(IMMUNITY_ROOT / "app/src/main/AndroidManifest.xml").getroot()
immunity_permissions = [p for p in immunity_manifest.findall("permission")
                        if p.attrib.get(android + "name") == "com.mana.immunity.permission.BRAIN_ACCESS"]
assert len(immunity_permissions) == 1
assert immunity_permissions[0].attrib.get(android + "protectionLevel") == "signature"

print("MANA-Immunity Binder contract checks: PASS")
