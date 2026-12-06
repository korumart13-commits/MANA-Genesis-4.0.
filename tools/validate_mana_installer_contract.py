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

vendor_model_name = "G" + "e" + "m" + "m" + "a"

for required in (
    '"УСТАНОВИТЬ MANA XZ"',
    '"ПРОДОЛЖИТЬ УСТАНОВКУ MANA XZ"',
    "private fun chooseModelFile()",
    "private fun importModel(uri: Uri)",
    'File(directory, "selected-model.$extension")',
    'selected-model.active',
    'extension == "gguf" || extension == "litertlm"',
    "copied > 0L",
    "MessageDigest.getInstance(\"SHA-256\")",
):
    assert required in activity, f"Installer UI/import contract missing: {required}"

for forbidden in (vendor_model_name, vendor_model_name.lower(), "ManaModelCatalog", "DownloadManager", "start" + vendor_model_name + "Download", "OFFICIAL_" + vendor_model_name.upper()):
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

for required in ('selected-model.active', 'selected-model.gguf', 'selected-model.litertlm'):
    assert required in owner, f"Selected local model restore contract missing: {required}"
assert "не содержит языковую модель внутри APK или установочного ZIP" in setup_doc
assert "не скачивает её при установке или первом запуске" in setup_doc
assert "после отдельного подтверждения владельца" in setup_doc
assert "Qwen2.5-1.5B-Instruct Q4_K_M" in setup_doc
assert "«Скачать ИИ»" in setup_doc
assert ".gguf" in setup_doc and ".litertlm" in setup_doc
assert vendor_model_name not in setup_doc and vendor_model_name.lower() not in setup_doc
assert "УСТАНОВИТЬ MANA XZ" in requirements
assert vendor_model_name not in requirements and vendor_model_name.lower() not in requirements

assert "INSTALL_MANA_XZ.apk" in workflow
assert "SHA256SUMS.txt" in workflow
assert "MANA-XZ-FULL-INSTALLER.zip" in workflow
assert "MANA-XZ-FULL-INSTALLER" in workflow
assert "Assemble MANA XZ installer without bundled local model" in workflow
assert "Локальная языковая модель не включена в APK или ZIP" in workflow
assert "Qwen2.5-1.5B-Instruct Q4_K_M" in workflow
assert "Загрузка не начинается без отдельного подтверждения владельца" in workflow
assert "нажми «Скачать ИИ»" in workflow
for forbidden in ("models/" + vendor_model_name, "2_588_147_712", "MANA-Martynova-FULL-PACKAGE"):
    assert forbidden not in workflow, f"Vendor-specific model packaging remains in workflow: {forbidden}"

print("Validated model-free one-button MANA XZ installer contract for realme C85 4G / RMX5566.")
print("This does not prove physical-device compatibility or successful local/cloud inference.")
