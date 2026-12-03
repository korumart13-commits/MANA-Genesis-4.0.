#!/usr/bin/env python3
"""Guard the model-optional MANA source/APK bundle workflow against stale Gemma packaging."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
bundle = (root / ".github/workflows/mana-complete-bundle.yml").read_text(encoding="utf-8")
launcher = (root / ".github/workflows/mana-launcher.yml").read_text(encoding="utf-8")

required_bundle = (
    "workflow_dispatch:",
    "workflow_run:",
    "MANA Launcher — Gradle source verification",
    "MANA-XZ-source-project",
    "MANA-Android-release-unsigned-for-AOSP-platform-signing",
    "MANA-Android-debug-prototype-NOT-ROM",
    "MANA-XZ-source.zip",
    "app-release-unsigned.apk",
    "MANA-Genesis-4.0-COMPLETE-MODEL-OPTIONAL",
    "MANA_Genesis_4.0_MODEL_OPTIONAL.zip",
    "BUILD_ORIGIN.txt",
    "SHA256SUMS.txt",
    "com.mana.launcher",
    '"$APKSIGNER" verify',
    "sha256sum --check",
    "необязательным адаптером",
    "НЕ является AOSP ROM",
)
missing = [item for item in required_bundle if item not in bundle]
if missing:
    raise SystemExit("Model-optional bundle workflow is incomplete: " + ", ".join(missing))

for forbidden in (
    "MANA-Martynova-FULL-PACKAGE-APK-AND-AI",
    "MANA-Martynova-FULL-PACKAGE.zip",
    "MANA-Martynova-AI-Gemma4-E2B.litertlm",
    "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
    "02_Local_AI_Gemma_LiteRT",
    "COMPLETE-SOURCE-APK-GEMMA-LITERT",
):
    if forbidden in bundle:
        raise SystemExit(f"Legacy model bundle reference must be removed: {forbidden}")

for artifact in (
    "name: MANA-XZ-source-project",
    "name: MANA-Android-release-unsigned-for-AOSP-platform-signing",
    "name: MANA-Android-debug-prototype-NOT-ROM",
):
    if artifact not in launcher:
        raise SystemExit(f"Launcher workflow artifact name is out of sync: {artifact}")

if "Gemma" in bundle or "LiteRT-LM" in bundle:
    raise SystemExit("The base source/APK bundle must not require a specific model/runtime.")

print("Validated model-optional MANA source/APK bundle workflow and current launcher artifact names.")
