# MANA OS — non-OEM bring-up strategy for RMX5566RU

Status: engineering plan and source selection only. This is not a flashable ROM, OTA, recovery image, or validated device build.

## Decision

Proceed without waiting for a complete OEM firmware archive, but do not replace device-specific firmware with guessed binaries. Use a layered strategy:

1. **Android base:** Android 16 AOSP / LineageOS 23.2 source baseline.
2. **SoC common layer:** pinned SM6225/bengal 5.15 HAL and policy projects in `SM6225_COMMON_ANDROID16_SOURCE_MANIFEST.xml`.
3. **Device-specific layer:** derive only non-binary configuration from the user's saved RMX5566RU audit where the evidence is explicit. Keep uncertain values marked TODO/unknown.
4. **Vendor compatibility:** initially treat the currently installed stock vendor/firmware as the only known-good hardware implementation. Do not redistribute, synthesize, or substitute proprietary blobs from another model.
5. **MANA integration:** keep MANA Brain, ManaEngine, Binder interfaces, launcher, voice and apps as independently buildable Android components. Integrate them into an AOSP product only after platform signing, permissions, SELinux and VINTF are actually validated.

## Why this is the least risky non-OEM path

The device audit identifies RMX5566RU / RE645F, Qualcomm SM6225 / bengal, Android 16, kernel release `5.15.197-android13-8-o-01074-gdfa4acfa411e`, A/B, dynamic partitions, AVB 1.2, locked bootloader and green Verified Boot.

Public Android 16 SM6225 sources exist for display, media, audio, data/IPA and vendor SELinux policy. These are reusable SoC-level source components, not complete RMX5566 hardware support.

## Explicitly rejected substitutions

- C85 5G / RMX5253 / MediaTek firmware or device tree.
- Xiaomi/Redmi/Motorola proprietary camera, display, radio, fingerprint, touch, sensor, thermal or power blobs.
- Old SM6225 kernels with a different Linux version or module ABI.
- Guessed partition sizes, fstab entries, DTB/DTBO, boot header arguments, AVB keys or rollback indexes.
- Any package represented as a full ROM merely because it contains system-side files.

## Staged engineering outputs

### Stage 1 — source baseline (safe to automate)
- Pin Android 16 common SM6225 sources by immutable commit.
- Add source/license provenance inventory.
- Add a machine-readable compatibility ledger: confirmed / inferred / unknown / rejected.
- Validate XML syntax and pinned revision format in CI.
- Preserve the existing MANA application modules and shared Binder contract.

### Stage 2 — generic product integration (build-only)
- Create an AOSP/Lineage product skeleton that is explicitly named generic/non-flashable.
- Import MANA packages as ordinary system applications first; do not assume platform signature privileges.
- Build host-side tests and Android packages in CI.
- Run VINTF and SELinux static checks only against explicitly sourced manifests/policies.
- Do not generate boot/vendor/DTBO/vbmeta images or OTA payloads for RMX5566 at this stage.

### Stage 3 — device compatibility (requires evidence)
- Compare the saved device audit's VINTF, module metadata, device-tree metadata and partition hints with the candidate product.
- Resolve exact panel, touch, camera, sensors, audio routing, modem/RIL, Wi-Fi/Bluetooth, fingerprint, charging and thermal configuration.
- Prove kernel ABI, module list and DTBO compatibility.
- Verify dynamic partition group metadata, A/B slot behavior, AVB chain and rollback behavior from authoritative device data.

### Stage 4 — installable device build (blocked until Stage 3)
Only after all Stage 3 checks pass may a device-specific boot/recovery/OTA build be attempted. It must include reproducible builds, verified signing, a tested stock restore path and a recovery/rollback plan. No flashing is authorized by this document.

## Acceptance rules

- A successful generic Android build is not proof of RMX5566 boot compatibility.
- A successful CI test is not a physical-device test.
- Do not use Android Emulator/AVD for this project.
- Do not ask the user to run Termux commands; use existing saved audit files and CI.
- Do not call the result a complete MANA OS firmware until a device-specific package passes the full acceptance gate.
