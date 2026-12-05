#!/usr/bin/env python3
"""Static contract guard for the model-free one-button realme C85 4G MANA installer.

This validates source/documentation wiring only; it is not a device or model-runtime test.
"""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
activity = (root / "launcher/app/src/main/java/com/mana/launcher/MainActivity.kt").read_text()
coordinator = (root / "launcher/app/src/main/java/com/mana/launcher/ManaOneTapSetupCoordinator.kt").read_text()
owner = (root / "launcher/app/src/main/java/com/mana/launcher/ManaEngineProcessOwner.kt").read_text()
setup_doc = (root / "launcher/LOCAL_MODEL_SETUP.md").read_text()
requirements = (root / "docs/MANA_GENESIS_4_0_NON_NEGOTIABLE_REQUIREMENTS_AND_GAPS.md").read_text()
workflow = (root / ".github/workflows/mana-launcher.yml").read_text()

for required in (
    '"УСТАНОВИТЬ MANA XZ"',
    '"ПРОДОЛЖИТЬ УСТАНОВКУ MANA XZ"',
    "private fun chooseModelFile()",
    "private fun importModel(uri: Uri)",
    'File(directory, "selected-model.litertlm")',
    "copied > 0L",
    "MessageDigest.getInstance(\"SHA-256\")",
):
    assert required in activity, f"Installer UI/import contract missing: {required}"

for forbidden in ("Gemma", "gemma", "ManaModelCatalog", "DownloadManager", "startGemmaDownload", "OFFICIAL_GEMMA"):
    assert forbidden not in activity, f"Vendor-specific or automatic model flow remains in MainActivity: {forbidden}"
assert not (root / "launcher/app/src/main/java/com/mana/launcher/ManaModelCatalog.kt").exists()

for required in (
    'Build.MANUFACTURER.equals("realme", ignoreCase = true)',
    'Build.MODEL.contains("RMX5566", ignoreCase = true)',
    "Build.VERSION.SDK_INT == 36",
    'it.equals("arm64-v8a", ignoreCase = true)',
):
    assert required in coordinator, f"Target profile guard missing: {required}"
for forbidden in ("Build.FINGERPRINT.startsWith", "Build.DEVICE.equals", "Build.PRODUCT.equals"):
    assert forbidden not in coordinator, f"Overly narrow OEM profile check found: {forbidden}"

assert 'File(app.filesDir, "mana-models/selected-model.litertlm")' in owner
assert "не поставляется с предустановленной языковой моделью" in setup_doc
assert "не загружает её автоматически" in setup_doc
assert "Gemma" not in setup_doc and "gemma" not in setup_doc
assert "УСТАНОВИТЬ MANA XZ" in requirements
assert "Gemma" not in requirements and "gemma" not in requirements

assert "INSTALL_MANA_XZ.apk" in workflow
assert "SHA256SUMS.txt" in workflow
assert "MANA-XZ-FULL-INSTALLER.zip" in workflow
assert "MANA-XZ-FULL-INSTALLER" in workflow
assert "Assemble MANA XZ installer without bundled local model" in workflow
for forbidden in ("Gemma", "gemma", "litert-community/gemma", "models/Gemma", "2_588_147_712"):
    assert forbidden not in workflow, f"Vendor-specific model packaging remains in workflow: {forbidden}"

print("Validated model-free one-button MANA XZ installer contract for realme C85 4G / RMX5566.")
print("This does not prove physical-device compatibility or successful local/cloud inference.")
