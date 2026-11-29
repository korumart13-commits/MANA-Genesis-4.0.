#!/usr/bin/env bash
set -euo pipefail

mana_launcher_crash_detected() {
  local log_file="$1"
  grep -Fq 'Process: com.mana.launcher,' "$log_file" ||
    grep -Eq 'Fatal signal [0-9]+.*\(com\.mana\.launcher\)' "$log_file"
}

self_test() {
  local temp_dir
  temp_dir="$(mktemp -d)"

  cat > "$temp_dir/system-crashes.log" <<'EOF'
E AndroidRuntime: FATAL EXCEPTION: main
E AndroidRuntime: Process: com.android.systemui, PID: 101
F libc: Fatal signal 6 (SIGABRT) in tid 22 (bt_stack_manage), pid 23 (droid.bluetooth)
EOF
  if mana_launcher_crash_detected "$temp_dir/system-crashes.log"; then
    rm -rf "$temp_dir"
    echo "FAIL: a system-process crash was misclassified as a MANA crash." >&2
    return 1
  fi

  cat > "$temp_dir/launcher-java-crash.log" <<'EOF'
E AndroidRuntime: FATAL EXCEPTION: main
E AndroidRuntime: Process: com.mana.launcher, PID: 123
EOF
  if ! mana_launcher_crash_detected "$temp_dir/launcher-java-crash.log"; then
    rm -rf "$temp_dir"
    echo "FAIL: a MANA Java crash was not detected." >&2
    return 1
  fi

  cat > "$temp_dir/launcher-native-crash.log" <<'EOF'
F libc: Fatal signal 6 (SIGABRT), code -1 in tid 123 (main), pid 123 (com.mana.launcher)
EOF
  if ! mana_launcher_crash_detected "$temp_dir/launcher-native-crash.log"; then
    rm -rf "$temp_dir"
    echo "FAIL: a MANA native crash was not detected." >&2
    return 1
  fi

  rm -rf "$temp_dir"
  echo "PASS: crash filter rejects unrelated system crashes and detects MANA Java/native crashes."
}

if [[ "${1:-}" == "--self-test" ]]; then
  self_test
  exit 0
fi
if [[ "$#" -gt 0 ]]; then
  echo "Usage: $0 [--self-test]" >&2
  exit 2
fi

ROOT="${GITHUB_WORKSPACE:-$(git rev-parse --show-toplevel)}"
cd "$ROOT"

APK="$ROOT/launcher/app/build/outputs/apk/debug/app-debug.apk"
if [[ ! -s "$APK" ]]; then
  echo "MANA debug APK is missing or empty: $APK" >&2
  exit 1
fi

collect_diagnostics() {
  echo "===== Emulator diagnostics =====" >&2
  adb shell getprop sys.boot_completed >&2 || true
  adb shell service check package >&2 || true
  adb shell pm list packages >&2 || true
  adb shell dumpsys package com.mana.launcher >&2 || true
  adb logcat -b all -d -t 3000 2>/dev/null | tail -n 180 >&2 || true
  echo "===== End emulator diagnostics =====" >&2
}

wait_for_package_manager() {
  local attempt packages
  for attempt in {1..20}; do
    if packages="$(adb shell pm list packages 2>/dev/null)" &&
      grep -q '^package:' <<< "$packages"; then
      return 0
    fi
    sleep 2
  done
  return 1
}

self_test
adb wait-for-device

BOOT_COMPLETED=""
for attempt in {1..120}; do
  BOOT_COMPLETED="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  [[ "$BOOT_COMPLETED" == "1" ]] && break
  sleep 2
done
if [[ "$BOOT_COMPLETED" != "1" ]]; then
  echo "Android emulator did not report sys.boot_completed=1." >&2
  collect_diagnostics
  exit 1
fi

# Package Manager can become available after sys.boot_completed. Wait for its
# binder service before attempting an install.
if ! wait_for_package_manager; then
  echo "Android Package Manager did not become ready after boot." >&2
  collect_diagnostics
  exit 1
fi
sleep 5

installed=0
for attempt in 1 2 3; do
  # Non-streaming install avoids the package-service pipe failure observed on
  # API 29/33 emulator images; failures are still fatal after bounded retries.
  if adb install --no-streaming -r "$APK"; then
    installed=1
    break
  fi
  echo "MANA APK install attempt $attempt/3 failed; checking Package Manager before retry." >&2
  if [[ "$attempt" -lt 3 ]]; then
    adb wait-for-device || true
    wait_for_package_manager || true
    sleep 5
  fi
done
if [[ "$installed" -ne 1 ]]; then
  echo "MANA APK installation failed after three non-streaming attempts." >&2
  collect_diagnostics
  exit 1
fi

if ! adb shell pm path com.mana.launcher | grep -q '^package:'; then
  echo "Package Manager did not report the installed MANA package." >&2
  collect_diagnostics
  exit 1
fi

adb shell monkey -p com.mana.launcher -c android.intent.category.LAUNCHER 1

APP_PID=""
for attempt in {1..15}; do
  APP_PID="$(adb shell pidof com.mana.launcher 2>/dev/null | tr -d '\r' || true)"
  [[ -n "$APP_PID" ]] && break
  sleep 2
done
if [[ -z "$APP_PID" ]]; then
  echo "MANA launcher process did not remain alive after launch." >&2
  collect_diagnostics
  exit 1
fi

CRASH_LOG="$(mktemp)"
trap 'rm -f "$CRASH_LOG"' EXIT
adb logcat -b crash -d -t 4000 > "$CRASH_LOG" 2>/dev/null || true
adb logcat -d -t 12000 >> "$CRASH_LOG" 2>/dev/null || true
if mana_launcher_crash_detected "$CRASH_LOG"; then
  echo "A crash belonging to com.mana.launcher was detected." >&2
  grep -E 'Process: com\.mana\.launcher,|Fatal signal [0-9]+.*\(com\.mana\.launcher\)' "$CRASH_LOG" >&2 || true
  collect_diagnostics
  exit 1
fi

adb shell dumpsys activity activities | grep -E 'com\.mana\.launcher|mResumedActivity'
echo "PASS: emulator booted, Package Manager became ready, MANA APK installed and launched, process remained alive, and no MANA-specific crash was detected."
