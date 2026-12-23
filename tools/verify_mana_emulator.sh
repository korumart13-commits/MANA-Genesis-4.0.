#!/usr/bin/env bash
set -euo pipefail

ROOT="${GITHUB_WORKSPACE:-$(pwd)}"
cd "$ROOT"

RESULTS="$ROOT/release/emulator-results"
APK="$ROOT/release/offline/MANA-Genesis-4.0.apk"
MODEL="$ROOT/release/offline/MANA-Local-Core-E2B.litertlm"
PACKAGE="com.mana.launcher"
STAGED_MODEL="files/mana-models/selected-model.litertlm"
ADB_MODEL="/data/local/tmp/mana-local-core-e2b.litertlm"
mkdir -p "$RESULTS"

trap 'adb logcat -d > "$RESULTS/logcat.txt" 2>/dev/null || true
      adb logcat -d -b crash > "$RESULTS/crash-buffer.txt" 2>/dev/null || true
      adb shell dumpsys activity exit-info com.mana.launcher > "$RESULTS/exit-info.txt" 2>/dev/null || true
      adb shell dumpsys meminfo com.mana.launcher > "$RESULTS/meminfo.txt" 2>/dev/null || true' EXIT

test -s "$APK"
test -s "$MODEL"
echo "Installing APK: $APK"
adb logcat -c
timeout 180s adb install -r "$APK"

# Verify that MANA Voice is registered as an input method inside the same APK.
IME_ID="$PACKAGE/.ManaVoiceKeyboardService"
IME_LIST="$(adb shell ime list -a)"
grep -F "$IME_ID" <<< "$IME_LIST"
adb shell ime enable "$IME_ID"
adb shell ime set "$IME_ID"
IME_STATE="$(adb shell dumpsys input_method)"
grep -F "$IME_ID" <<< "$IME_STATE"

# Android 11+ restricts the adb shell user from creating files below
# /sdcard/Android/data. Stage with adb in /data/local/tmp, then copy as
# the debuggable app UID into its private files directory.
echo "Staging MANA Local Core through the app's private data directory."
timeout 1800s adb push "$MODEL" "$ADB_MODEL"
adb shell run-as "$PACKAGE" mkdir -p files/mana-models
adb shell run-as "$PACKAGE" cp "$ADB_MODEL" "$STAGED_MODEL"
adb shell run-as "$PACKAGE" test -s "$STAGED_MODEL"
DEVICE_MODEL_SIZE="$(adb shell run-as "$PACKAGE" stat -c %s "$STAGED_MODEL" | tr -d '\r')"
HOST_MODEL_SIZE="$(stat -c '%s' "$MODEL")"
test "$DEVICE_MODEL_SIZE" = "$HOST_MODEL_SIZE"
adb shell rm -f "$ADB_MODEL"
echo "MANA Local Core staged inside app sandbox: $DEVICE_MODEL_SIZE bytes."

(cd "$ROOT/launcher" && timeout 45m gradle --no-daemon :app:connectedDebugAndroidTest --stacktrace)

adb shell am force-stop "$PACKAGE"
adb shell am start -W -n "$PACKAGE/.MainActivity"
sleep 15
adb shell pidof "$PACKAGE"

# Exercise 30 foreground/background/relaunch cycles without Android's flaky
# input/keyevent service. Move to the HOME activity through ActivityManager instead.
for cycle in $(seq 1 30); do
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
  sleep 2
  timeout 60s adb shell am start -W -n "$PACKAGE/.MainActivity"
  sleep 2
  adb shell pidof "$PACKAGE" >/dev/null
  SERVICES="$(adb shell dumpsys activity services "$PACKAGE")"
  grep -q "ManaEngineService" <<< "$SERVICES"
done

adb logcat -d > "$RESULTS/logcat.txt"
adb logcat -d -b crash > "$RESULTS/crash-buffer.txt"
adb shell dumpsys activity exit-info "$PACKAGE" > "$RESULTS/exit-info.txt"
adb shell dumpsys meminfo "$PACKAGE" > "$RESULTS/meminfo.txt"
if grep -E 'FATAL EXCEPTION|Fatal signal|SIGSEGV|ANR in com\.mana\.launcher' "$RESULTS/logcat.txt"; then
  echo "Crash/ANR signature detected; offline bundle is blocked." >&2
  exit 1
fi

echo "PASS: MANA APK installed, Local Core staged in app-private storage, instrumented inference tests completed, and 30 foreground/background/relaunch cycles completed."
