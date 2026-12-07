#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(git rev-parse --show-toplevel 2>/dev/null || pwd)"
cd "$ROOT"
API_LEVEL="${ANDROID_API_LEVEL:-36}"
DIAG_DIR="$ROOT/mana-emulator-diagnostics/api-$API_LEVEL"
mkdir -p "$DIAG_DIR"
trap 'adb logcat -d -v threadtime > "$DIAG_DIR/logcat.txt" 2>&1 || true; adb shell dumpsys meminfo > "$DIAG_DIR/meminfo.txt" 2>&1 || true; adb shell dumpsys activity activities > "$DIAG_DIR/activities.txt" 2>&1 || true' EXIT

APK="$ROOT/launcher/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$ROOT/launcher/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
test -s "$APK"
test -s "$TEST_APK"
adb wait-for-device

for attempt in $(seq 1 120); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    break
  fi
  sleep 5
done
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1"

# sys.boot_completed alone is not sufficient: Android 16 AOSP ATD previously
# killed system_server shortly after boot. Require both core Binder services
# to remain available before attempting APK installation.
healthy_checks=0
for attempt in $(seq 1 60); do
  package_state="$(adb shell service check package 2>&1 | tr -d '\r' || true)"
  activity_state="$(adb shell service check activity 2>&1 | tr -d '\r' || true)"
  if [[ "$package_state" == *"found"* && "$activity_state" == *"found"* ]]; then
    healthy_checks=$((healthy_checks + 1))
    echo "Android system services healthy: $healthy_checks/25"
    if [ "$healthy_checks" -ge 25 ]; then break; fi
  else
    healthy_checks=0
    echo "Android system services not ready: package='$package_state'; activity='$activity_state'"
  fi
  sleep 3
done
if [ "$healthy_checks" -lt 25 ]; then
  echo "FAIL: Android emulator did not keep Package Manager and Activity Manager healthy for 75 seconds." >&2
  echo "MANA APK installation was not attempted; this is an emulator boot/system-services failure." >&2
  adb logcat -d -v threadtime | grep -E 'WATCHDOG|system_server|DeadSystemException|ANR in|FATAL EXCEPTION' | tail -n 250 || true
  exit 1
fi

SDK="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
echo "Detected emulator SDK: $SDK"
test "$SDK" = "$API_LEVEL"
adb shell getprop ro.build.version.release | tr -d '\r' | tee "$DIAG_DIR/android-release.txt"

# Direct adb installation avoids the ddmlib/UTP API-level detection bug.
adb install -r "$APK" 2>&1 | tee "$DIAG_DIR/install-app.log"
adb install -r "$TEST_APK" 2>&1 | tee "$DIAG_DIR/install-test.log"

# A cold x86_64 Android 16 runner spends a large portion of its first launch
# verifying WorkManager/coroutines bytecode. AOT-compile both APKs before
# instrumentation so the smoke test measures MANA startup, not dex verification.
adb shell cmd package compile -m speed -f com.mana.launcher 2>&1 | tee "$DIAG_DIR/compile-app.log"
adb shell cmd package compile -m speed -f com.mana.launcher.test 2>&1 | tee "$DIAG_DIR/compile-test.log"
adb shell pm list instrumentation | tee "$DIAG_DIR/instrumentation-list.txt"
adb shell pm list instrumentation | grep -F 'com.mana.launcher.test/androidx.test.runner.AndroidJUnitRunner'

# Start with a clean log so any ANR belongs to this instrumentation attempt.
adb logcat -c
# Some Android 16 AOSP ATD images return a non-zero adb instrumentation process
# status even after the runner has printed a complete successful test summary.
# Capture that status explicitly; the test summary remains the source of truth.
set +e
adb shell am instrument -w -r com.mana.launcher.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tee "$DIAG_DIR/instrumentation.log"
instrumentation_exit=${PIPESTATUS[0]}
set -e

if ! grep -Eq '^OK \([0-9]+ tests?\)$' "$DIAG_DIR/instrumentation.log"; then
  echo "Instrumentation did not report a passing test suite; collecting ANR state." >&2
  adb shell dumpsys activity lastanr > "$DIAG_DIR/last-anr.txt" 2>&1 || true
  adb shell dumpsys activity processes > "$DIAG_DIR/activity-processes.txt" 2>&1 || true
  adb shell dumpsys cpuinfo > "$DIAG_DIR/cpuinfo-after-instrumentation.txt" 2>&1 || true
  adb shell ls -l /data/anr > "$DIAG_DIR/anr-directory.txt" 2>&1 || true
  adb shell cat /data/anr/anr_* > "$DIAG_DIR/anr-traces.txt" 2>&1 || true
  exit 1
fi
if [ "$instrumentation_exit" -ne 0 ]; then
  echo "NOTICE: adb instrumentation returned $instrumentation_exit, but the runner reported a successful test summary."
fi

adb shell monkey -p com.mana.launcher -c android.intent.category.LAUNCHER 1
for attempt in $(seq 1 30); do
  if adb shell pidof com.mana.launcher >/dev/null 2>&1; then
    break
  fi
  sleep 2
done
APP_PID="$(adb shell pidof com.mana.launcher 2>/dev/null | tr -d '\r' || true)"
if [ -z "$APP_PID" ]; then
  echo "FAIL: MANA launcher process did not remain alive after launch." >&2
  adb logcat -d -v threadtime | grep -E 'com[.]mana[.]launcher|FATAL EXCEPTION|Fatal signal' | tail -n 250 || true
  exit 1
fi
echo "MANA launcher process is alive: $APP_PID"

# Only fail on crashes attributed to the MANA app. A system-image component
# (for example Bluetooth) may crash independently on hosted AOSP ATD runners;
# treating every system-process crash as an app regression creates false reds.
CRASH_LOG="$(adb logcat -d -t 12000)"
APP_JAVA_CRASH="$(printf '%s\n' "$CRASH_LOG" | awk '
  /FATAL EXCEPTION/ { in_fatal=1; remaining=20; block=$0; next }
  in_fatal {
    block=block "\n" $0
    if ($0 ~ /Process: com[.]mana[.]launcher([, ]|$)/) {
      print block
      exit 0
    }
    remaining--
    if (remaining <= 0) { in_fatal=0; block="" }
  }
')"
APP_NATIVE_CRASH="$(printf '%s\n' "$CRASH_LOG" | grep -E 'Fatal signal [0-9]+.*pid [0-9]+ \(com[.]mana[.]launcher\)' || true)"
if [ -n "$APP_JAVA_CRASH" ] || [ -n "$APP_NATIVE_CRASH" ]; then
  echo "FAIL: a fatal crash was attributed to the MANA launcher process." >&2
  printf '%s\n%s\n' "$APP_JAVA_CRASH" "$APP_NATIVE_CRASH"
  exit 1
fi
adb shell dumpsys activity activities | grep -E 'com.mana.launcher|mResumedActivity|topResumedActivity'
echo "PASS: Android API $SDK, app/test APK installed, instrumentation passed, MANA launch process observed without an app-attributed crash."
