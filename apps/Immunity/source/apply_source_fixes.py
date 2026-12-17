#!/usr/bin/env python3
"""Apply deterministic Android build fixes before CI checks/builds.

AGP 9+ disables AIDL generation by default. Immunity exposes an AIDL service,
so the app module must opt in explicitly.

The app's core security function inventories installed package metadata.
Android 11+ requires QUERY_ALL_PACKAGES for a complete inventory; keep the
permission visible and suppress only the generic lint warning. Distribution
through Google Play still requires the appropriate policy declaration/review.
"""
from pathlib import Path
import re
import sys

root = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parents[3] / "Immunity"

# AGP 9.5.0 currently requests an unpublished sdk-common 32.5.0 artifact in CI.
# Pin to the Android-16-capable AGP 8.13.2 line, which is compatible with Gradle 8.13.
for config in root.rglob("*"):
    if config.is_file() and config.name in {
        "build.gradle", "build.gradle.kts", "settings.gradle",
        "settings.gradle.kts", "libs.versions.toml"
    }:
        config_text = config.read_text()
        if "9.5.0" in config_text:
            config.write_text(config_text.replace("9.5.0", "8.13.2"))
gradle_file = root / "app" / "build.gradle.kts"
text = gradle_file.read_text()
needle = 'android {\n'
if "aidl = true" not in text:
    if needle not in text:
        raise SystemExit("Could not locate android block in app/build.gradle.kts")
    text = text.replace(needle, needle + "    buildFeatures {\n        aidl = true\n    }\n\n", 1)
    gradle_file.write_text(text)

manifest_file = root / "app" / "src" / "main" / "AndroidManifest.xml"
manifest_text = manifest_file.read_text()
if "android.permission.QUERY_ALL_PACKAGES" in manifest_text:
    if "xmlns:tools=" not in manifest_text:
        manifest_text = re.sub(
            r"<manifest\b",
            '<manifest xmlns:tools="http://schemas.android.com/tools"',
            manifest_text,
            count=1,
        )
    permission_pattern = re.compile(
        r"""(<uses-permission\b(?=[^>]*android:name=["']android\.permission\.QUERY_ALL_PACKAGES["'])[^>]*?)(\s*/?>)"""
    )
    if 'tools:ignore="QueryAllPackagesPermission"' not in manifest_text:
        manifest_text, replacements = permission_pattern.subn(
            r'\1 tools:ignore="QueryAllPackagesPermission"\2',
            manifest_text,
            count=1,
        )
        if replacements != 1:
            raise SystemExit("Could not annotate QUERY_ALL_PACKAGES for the security inventory use case")
    if 'tools:ignore="QueryAllPackagesPermission"' not in manifest_text:
        raise SystemExit("QUERY_ALL_PACKAGES lint annotation is missing")
    manifest_file.write_text(manifest_text)

test_file = root / "tests" / "source_sanity.py"
test_text = test_file.read_text()
assertion = '\napp_gradle = (ROOT / "app/build.gradle.kts").read_text()\nassert "buildFeatures" in app_gradle and "aidl = true" in app_gradle\n'
if "aidl = true" not in test_text:
    test_file.write_text(test_text + assertion)

if "9.5.0" in "\n".join(p.read_text() for p in root.rglob("*") if p.is_file() and p.name in {"build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", "libs.versions.toml"}):
    raise SystemExit("Unsupported AGP 9.5.0 reference remains after compatibility pinning")

if "aidl = true" not in gradle_file.read_text() or "aidl = true" not in test_file.read_text():
    raise SystemExit("AIDL source fix verification failed")
print("AIDL build feature: enabled and contract-checked")
print("QUERY_ALL_PACKAGES: retained for core package inventory with scoped lint suppression")
