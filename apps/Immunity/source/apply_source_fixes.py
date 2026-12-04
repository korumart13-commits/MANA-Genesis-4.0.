#!/usr/bin/env python3
"""Apply a small deterministic source fix before CI checks/builds.

AGP 9+ disables AIDL generation by default. Immunity exposes an AIDL service,
so the app module must opt in explicitly.
"""
from pathlib import Path
import sys

root = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parents[3] / "Immunity"
gradle_file = root / "app" / "build.gradle.kts"
text = gradle_file.read_text()
needle = 'android {\n'
if "aidl = true" not in text:
    if needle not in text:
        raise SystemExit("Could not locate android block in app/build.gradle.kts")
    text = text.replace(needle, needle + "    buildFeatures {\n        aidl = true\n    }\n\n", 1)
    gradle_file.write_text(text)

test_file = root / "tests" / "source_sanity.py"
test_text = test_file.read_text()
assertion = '\napp_gradle = (ROOT / "app/build.gradle.kts").read_text()\nassert "buildFeatures" in app_gradle and "aidl = true" in app_gradle\n'
if "aidl = true" not in test_text:
    test_file.write_text(test_text + assertion)

if "aidl = true" not in gradle_file.read_text() or "aidl = true" not in test_file.read_text():
    raise SystemExit("AIDL source fix verification failed")
print("AIDL build feature: enabled and contract-checked")
