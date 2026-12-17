#!/usr/bin/env bash
# Build the one MANA APK into an Android 16 AOSP product and optionally run
# the platform-signed Binder integration test against that installed package.
set -euo pipefail

usage() {
  cat >&2 <<'USAGE'
Usage:
  run_mana_soong_integration.sh <AOSP_TOP> <PRODUCT_TARGET> <UNSIGNED_RELEASE_APK> [--run-device-tests]

Requirements:
  - Full Android 16 AOSP checkout with vendor/mana/genesis attached.
  - Product target whose PRODUCT_PACKAGES includes ManaLauncher only.
  - Android build host with the AOSP-supported JDK/toolchain and sufficient disk.
  - For --run-device-tests: a booted emulator/device running that product image and adb/atest.
USAGE
  exit 2
}

[[ $# -ge 3 && $# -le 4 ]] || usage
AOSP_TOP="$(cd "$1" && pwd)"
PRODUCT_TARGET="$2"
APK="$(cd "$(dirname "$3")" && pwd)/$(basename "$3")"
RUN_DEVICE_TESTS="${4:-}"
[[ -z "$RUN_DEVICE_TESTS" || "$RUN_DEVICE_TESTS" == "--run-device-tests" ]] || usage

[[ -f "$AOSP_TOP/build/envsetup.sh" && -f "$AOSP_TOP/build/make/core/envsetup.mk" ]] || {
  echo "ERROR: AOSP_TOP is not a full Android source checkout." >&2
  exit 1
}
MANA_TOP="$AOSP_TOP/vendor/mana/genesis"
[[ -d "$MANA_TOP" ]] || {
  echo "ERROR: MANA source is not attached at vendor/mana/genesis." >&2
  exit 1
}
[[ -f "$APK" ]] || { echo "ERROR: unsigned release APK not found: $APK" >&2; exit 1; }

cd "$AOSP_TOP"
# shellcheck disable=SC1091
source build/envsetup.sh
lunch "$PRODUCT_TARGET"

PLATFORM_SDK_VERSION="$(get_build_var PLATFORM_SDK_VERSION)"
[[ "$PLATFORM_SDK_VERSION" == "36" ]] || {
  echo "ERROR: expected Android 16 / API 36, got PLATFORM_SDK_VERSION=$PLATFORM_SDK_VERSION." >&2
  exit 1
}
PRODUCT_PACKAGES_LIST="$(get_build_var PRODUCT_PACKAGES)"
if ! printf '%s\n' "$PRODUCT_PACKAGES_LIST" | tr ' ' '\n' | grep -Fxq "ManaLauncher"; then
  echo "ERROR: lunch target $PRODUCT_TARGET does not include ManaLauncher in PRODUCT_PACKAGES." >&2
  echo "Include vendor/mana/genesis/system/mana/mana_product.mk in the selected product." >&2
  exit 1
fi
if printf '%s\n' "$PRODUCT_PACKAGES_LIST" | tr ' ' '\n' | grep -Eq '^(ManaBrainService|ManaSettings|ManaControlCenter|ManaAssistant)$'; then
  echo "ERROR: standalone MANA APKs must not be installed; all services and UI belong to ManaLauncher." >&2
  exit 1
fi

# Import the exact unsigned Gradle release artifact. The staging script verifies
# that Brain Binder, Engine Binder and MANA Voice are all inside this one APK.
"$MANA_TOP/tools/stage_mana_aosp_prebuilt.sh" "$AOSP_TOP" "$APK"

# Build the single application plus interface/test support; do not build a second Brain APK.
m nothing --no-skip-soong-tests
m -j"${MANA_BUILD_JOBS:-$(nproc)}" \
  mana-brain-interface \
  ManaLauncher \
  mana-brain-request-policy-tests \
  ManaBrainBinderIntegrationTests

PRODUCT_OUT="$AOSP_TOP/out/target/product/$TARGET_PRODUCT"
SIGNED_APK=""
if [[ -d "$PRODUCT_OUT" ]]; then
  SIGNED_APK="$(find "$PRODUCT_OUT" -type f -name ManaLauncher.apk -print -quit)"
fi
if [[ -z "$SIGNED_APK" ]]; then
  SIGNED_APK="$(find "$AOSP_TOP/out/soong/.intermediates" -type f -name ManaLauncher.apk -print -quit 2>/dev/null || true)"
fi
[[ -n "$SIGNED_APK" ]] || {
  echo "ERROR: Soong did not emit the integrated ManaLauncher.apk; refusing to skip signature verification." >&2
  exit 1
}
"$MANA_TOP/tools/verify_mana_platform_signature.sh" "$AOSP_TOP" "$SIGNED_APK" "${MANA_PLATFORM_CERT:-$AOSP_TOP/build/target/product/security/platform.x509.pem}"

atest --host mana-brain-request-policy-tests

if [[ "$RUN_DEVICE_TESTS" == "--run-device-tests" ]]; then
  command -v adb >/dev/null 2>&1 || {
    echo "ERROR: adb is required for device-side Binder tests." >&2
    exit 1
  }
  command -v atest >/dev/null 2>&1 || {
    echo "ERROR: atest is required for device-side Binder tests." >&2
    exit 1
  }
  adb get-state >/dev/null
  adb shell pm path com.mana.launcher >/dev/null || {
    echo "ERROR: the unified MANA APK is not installed in the running image." >&2
    exit 1
  }
  atest ManaBrainBinderIntegrationTests
fi

echo "MANA single-APK Soong integration build completed."
if [[ "$RUN_DEVICE_TESTS" == "--run-device-tests" ]]; then
  echo "MANA Brain -> Engine Bridge Binder instrumentation test completed."
else
  echo "Device-side Binder test was not requested; no runtime connection is claimed."
fi
