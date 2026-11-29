#!/usr/bin/env bash
set -euo pipefail

ROOT="${GITHUB_WORKSPACE:-$(pwd)}"
cd "$ROOT"

RESULTS="$ROOT/release/emulator-results"
APK="$ROOT/release/offline/MANA-Martynova-Genesis-4.0.apk"
MODEL="$ROOT/release/offline/MANA-Martynova-AI-Gemma4-E2B.litertlm"
mkdir -p "$RESULTS"

trap 'adb logcat -d > "$RESULTS/logcat.txt" 2>/dev/null || true
      adb logcat -d -b crash > "$RESULTS/crash-buffer.txt" 2>/dev/null || true
      adb shell dumpsys activity exit-info com.mana.launcher > "$RESULTS/exit-info.txt" 2>/dev/null || true
      adb shell dumpsys meminfo com.mana.launcher > "$RESULTS/meminfo.txt" 2>/dev/null || true' EXIT

test -s "$APK"
test -s "$MODEL"
echo "Installing APK: $APK"
adb logcat -c
adb install -r "$APK"
adb shell mkdir -p /sdcard/Android/data/com.mana.launcher/files/Download
adb push "$MODEL" /sdcard/Android/data/com.mana.launcher/files/Download/gemma-4-E2B-it.litertlm

(cd "$ROOT/launcher" && gradle --no-daemon :app:connectedDebugAndroidTest --stacktrace)

adb shell am force-stop com.mana.launcher
adb shell am start -W -n com.mana.launcher/.MainActivity
sleep 15
adb shell pidof com.mana.launcher

for cycle in $(seq 1 30); do
  adb shell input keyevent 3
  sleep 2
  adb shell am start -W -n com.mana.launcher/.MainActivity
  sleep 3
  adb shell pidof com.mana.launcher >/dev/null
  sleep 55
done

adb logcat -d > "$RESULTS/logcat.txt"
adb logcat -d -b crash > "$RESULTS/crash-buffer.txt"
adb shell dumpsys activity exit-info com.mana.launcher > "$RESULTS/exit-info.txt"
adb shell dumpsys meminfo com.mana.launcher > "$RESULTS/meminfo.txt"
if grep -E 'FATAL EXCEPTION|Fatal signal|SIGSEGV|ANR in com\.mana\.launcher' "$RESULTS/logcat.txt"; then
  echo "Crash/ANR signature detected; offline bundle is blocked." >&2
  exit 1
fi

echo "PASS: APK installed, instrumented tests completed, Gemma model staged, and 30 foreground/background cycles completed."
