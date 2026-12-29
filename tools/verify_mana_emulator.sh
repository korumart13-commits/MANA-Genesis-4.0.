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
# Android may print either the shortened or fully-qualified component name.
IME_LIST="$(adb shell ime list -a 2>&1 | tr -d '\r')"
echo "Android registered input methods:"
printf '%s\n' "$IME_LIST"
IME_SHORT="$PACKAGE/.ManaVoiceKeyboardService"
IME_FULL="$PACKAGE/com.mana.launcher.ManaVoiceKeyboardService"
if grep -Fq "$IME_SHORT" <<< "$IME_LIST"; then
  IME_ID="$IME_SHORT"
elif grep -Fq "$IME_FULL" <<< "$IME_LIST"; then
  IME_ID="$IME_FULL"
else
  echo "MANA Voice IME was not found in Android's registered input-method list." >&2
  echo "Package service query:"
  adb shell cmd package query-services --brief -a android.view.InputMethod --user 0 2>&1 || true
  echo "Installed MANA package service declarations:"
  adb shell dumpsys package "$PACKAGE" 2>&1 | grep -A8 -B4 -E 'ManaVoiceKeyboardService|android.view.InputMethod|BIND_INPUT_METHOD' || true
  echo "Installed APK paths:"
  adb shell pm path "$PACKAGE" 2>&1 || true
  exit 1
fi
echo "Resolved MANA Voice IME component: $IME_ID"
adb shell ime enable "$IME_ID"
adb shell ime set "$IME_ID"
IME_STATE="$(adb shell dumpsys input_method 2>&1 | tr -d '\r')"
printf '%s\n' "$IME_STATE" | grep -F "$IME_ID" || {
  echo "Android did not retain the requested MANA Voice IME selection." >&2
  exit 1
}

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

# Instrumentation runners may leave the target package in a transient install
# state. Reinstall the exact verified debug APK before exercising the app entry.
echo "Reinstalling the verified MANA target APK after instrumentation tests."
timeout 180s adb install -r "$APK"
PACKAGE_PATHS="$(adb shell pm path "$PACKAGE" 2>&1 | tr -d '\\r')"
printf '%s\\n' "$PACKAGE_PATHS"
grep -q '^package:' <<< "$PACKAGE_PATHS" || {
  echo "MANA target package is not installed after instrumentation tests." >&2
  adb shell dumpsys package "$PACKAGE" 2>&1 || true
  exit 1
}

launch_mana() {
  local output
  output="$(adb shell am start -W -a android.intent.action.MAIN \\
    -c android.intent.category.LAUNCHER -p "$PACKAGE" 2>&1 | tr -d '\\r')"
  printf '%s\\n' "$output"
  grep -q 'Status: ok' <<< "$output" || {
    echo "Android could not resolve and launch MANA's exported launcher activity." >&2
    adb shell cmd package resolve-activity --brief \\
      -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \\
      -p "$PACKAGE" 2>&1 || true
    adb shell dumpsys package "$PACKAGE" 2>&1 || true
    exit 1
  }
}

adb shell am force-stop "$PACKAGE"
launch_mana
sleep 15
adb shell pidof "$PACKAGE"

# Exercise 30 foreground/background/relaunch cycles without Android's flaky
# input/keyevent service. Move to the HOME activity through ActivityManager instead.
for cycle in $(seq 1 30); do
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
  sleep 2
  timeout 60s adb shell am start -W -a android.intent.action.MAIN \\
    -c android.intent.category.LAUNCHER -p "$PACKAGE"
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
