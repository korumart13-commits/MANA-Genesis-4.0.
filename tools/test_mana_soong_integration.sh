#!/usr/bin/env bash
set -euo pipefail

RUN_SCRIPT="tools/run_mana_soong_integration.sh"
STAGE_SCRIPT="tools/stage_mana_aosp_prebuilt.sh"
VERIFY_SCRIPT="tools/verify_mana_platform_signature.sh"
APP_MANIFEST="launcher/app/src/main/AndroidManifest.xml"
BRAIN_SOURCE="system/mana/services/ManaBrainService/src/com/mana/system/brain/ManaBrainService.java"
BRAIN_TEST="system/mana/tests/ManaBrainBinderIntegration/src/com/mana/system/brain/tests/ManaBrainBinderIntegrationTest.java"
BRAIN_TEST_MANIFEST="system/mana/tests/ManaBrainBinderIntegration/AndroidManifest.xml"

bash -n "$RUN_SCRIPT"
grep -F 'PLATFORM_SDK_VERSION="$(get_build_var PLATFORM_SDK_VERSION)"' "$RUN_SCRIPT"
grep -F 'PLATFORM_SDK_VERSION" == "36"' "$RUN_SCRIPT"
grep -F 'get_build_var PRODUCT_PACKAGES' "$RUN_SCRIPT"
grep -F 'grep -Fxq "ManaLauncher"' "$RUN_SCRIPT"
grep -F 'ManaBrainService|ManaSettings|ManaControlCenter|ManaAssistant' "$RUN_SCRIPT"
grep -F 'mana-brain-interface' "$RUN_SCRIPT"
grep -F 'ManaLauncher' "$RUN_SCRIPT"
grep -F 'ManaBrainBinderIntegrationTests' "$RUN_SCRIPT"
grep -F 'verify_mana_platform_signature.sh' "$RUN_SCRIPT"
grep -F '"$AOSP_TOP" "$SIGNED_APK"' "$RUN_SCRIPT"
grep -F 'pm path com.mana.launcher' "$RUN_SCRIPT"
! grep -F 'BRAIN_SIGNED_APK' "$RUN_SCRIPT"
! grep -F 'ManaBrainService.apk' "$RUN_SCRIPT"
! grep -F 'pm path com.mana.system.brain' "$RUN_SCRIPT"

grep -F 'android_app_import {' "$STAGE_SCRIPT"
grep -F 'certificate: "platform"' "$STAGE_SCRIPT"
grep -F 'ManaEngineBridgeService' "$STAGE_SCRIPT"
grep -F 'com.mana.system.brain.ManaBrainService' "$STAGE_SCRIPT"
grep -F 'ManaVoiceKeyboardService' "$STAGE_SCRIPT"

grep -F 'single integrated MANA APK' "$VERIFY_SCRIPT"
grep -F 'com.mana.system.brain.ManaBrainService' "$VERIFY_SCRIPT"
grep -F 'ManaVoiceKeyboardService' "$VERIFY_SCRIPT"
! grep -F 'SIGNED_BRAIN_APK' "$VERIFY_SCRIPT"

grep -F 'ManaLauncher' system/mana/mana_product.mk
! grep -F 'ManaBrainService' system/mana/mana_product.mk
! grep -F 'ManaSettings' system/mana/mana_product.mk
! grep -F 'ManaControlCenter' system/mana/mana_product.mk
grep -F 'com.mana.system.brain.ManaBrainService' "$APP_MANIFEST"
grep -F 'android:process=":brain"' "$APP_MANIFEST"
grep -F 'android:permission="com.mana.permission.BIND_BRAIN"' "$APP_MANIFEST"
grep -F 'ManaVoiceKeyboardService' "$APP_MANIFEST"

grep -F 'com.mana.launcher' "$BRAIN_TEST"
grep -F 'new ComponentName("com.mana.launcher"' "$BRAIN_TEST"
grep -F 'android:targetPackage="com.mana.launcher"' "$BRAIN_TEST_MANIFEST"
! grep -F 'com.mana.system.brain", ' "$BRAIN_TEST"

grep -F 'MAX_BACKEND_REBIND_ATTEMPTS = 5' "$BRAIN_SOURCE"
grep -F 'BACKEND_CONNECT_TIMEOUT_MS = 15_000L' "$BRAIN_SOURCE"
grep -F 'ManaBrainTerminalCallbackGate terminalGate' "$BRAIN_SOURCE"
grep -F 'ENGINE_PERMISSION_DENIED' "$BRAIN_SOURCE"
echo "MANA single-APK Soong and Binder integration contract checks passed."
