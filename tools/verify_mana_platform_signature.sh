#!/usr/bin/env bash
# Verify the single integrated MANA APK against the exact AOSP platform certificate.
# The Brain Binder endpoint and all user-facing modules are inside this same APK.
# Usage: tools/verify_mana_platform_signature.sh <AOSP_TOP> <SIGNED_MANA_APK> [PLATFORM_CERT]
set -euo pipefail

usage() {
  echo "Usage: $0 <AOSP_TOP> <SIGNED_MANA_APK> [PLATFORM_CERT]" >&2
  exit 2
}
[[ $# -ge 2 && $# -le 3 ]] || usage

AOSP_TOP="$(cd "$1" && pwd)"
MANA_APK="$(cd "$(dirname "$2")" && pwd)/$(basename "$2")"
CERT_INPUT="${3:-$AOSP_TOP/build/target/product/security/platform.x509.pem}"
CERT="$(cd "$(dirname "$CERT_INPUT")" && pwd)/$(basename "$CERT_INPUT")"
APKSIGNER="${APKSIGNER:-apksigner}"
APKANALYZER="${APKANALYZER:-apkanalyzer}"

[[ -f "$MANA_APK" ]] || { echo "ERROR: signed MANA APK not found: $MANA_APK" >&2; exit 1; }
[[ -f "$CERT" ]] || { echo "ERROR: platform certificate not found: $CERT" >&2; exit 1; }
command -v "$APKSIGNER" >/dev/null 2>&1 || { echo "ERROR: apksigner is required." >&2; exit 1; }
command -v "$APKANALYZER" >/dev/null 2>&1 || { echo "ERROR: apkanalyzer is required." >&2; exit 1; }
command -v openssl >/dev/null 2>&1 || { echo "ERROR: openssl is required." >&2; exit 1; }

EXPECTED="$(openssl x509 -in "$CERT" -outform DER | sha256sum | awk '{print $1}')"
PACKAGE="$("$APKANALYZER" manifest application-id "$MANA_APK")"
[[ "$PACKAGE" == "com.mana.launcher" ]] || {
  echo "ERROR: expected the single MANA package com.mana.launcher, got $PACKAGE" >&2
  exit 1
}
MANIFEST="$("$APKANALYZER" manifest print "$MANA_APK")"
for required in ManaEngineBridgeService com.mana.system.brain.ManaBrainService ManaVoiceKeyboardService; do
  grep -q "$required" <<<"$MANIFEST" || {
    echo "ERROR: the integrated MANA APK is missing $required." >&2
    exit 1
  }
done
grep -q 'com.mana.permission.BIND_BRAIN' <<<"$MANIFEST" || {
  echo "ERROR: the integrated MANA APK is missing its signature Binder permission." >&2
  exit 1
}

SIGNER_OUTPUT="$("$APKSIGNER" verify --verbose --print-certs "$MANA_APK")"
ACTUAL="$(sed -n 's/.*Signer #1 certificate SHA-256 digest: *//p' <<<"$SIGNER_OUTPUT" | head -n 1 | tr '[:upper:]' '[:lower:]')"
[[ "$ACTUAL" =~ ^[0-9a-f]{64}$ ]] || {
  echo "ERROR: apksigner did not report a valid signer SHA-256 digest." >&2
  exit 1
}
[[ "$ACTUAL" == "$EXPECTED" ]] || {
  echo "ERROR: MANA APK signer does not match the supplied AOSP platform certificate." >&2
  echo "Expected: $EXPECTED" >&2
  echo "Actual:   $ACTUAL" >&2
  exit 1
}
echo "Single MANA APK signature and integrated service manifest verified."
echo "Package: $PACKAGE"
echo "Platform certificate SHA-256: $ACTUAL"
