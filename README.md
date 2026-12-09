# MANA Genesis 4.0 — Android app, launcher and autonomous AI core

The final product goal is a complete MANA OS for realme RMX5566RU / RE645F (Android 16, API 36, Qualcomm SM6225/bengal, arm64-v8a), with one unified MANA Intelligence and a project-owned MANA Engine. The Android launcher/application and JVM services are development and integration layers of that OS, not the final substitute for it. The authoritative system-wide requirements and staged ROM plan are in [MANA_OS_MASTER_CONTRACT_RU.md](docs/MANA_OS_MASTER_CONTRACT_RU.md).

## Current release scope (revised 2026-11-29)

The near-term engineering work is to consolidate the existing Android modules and JVM core behind the owned MANA Engine API while progressing the device-specific AOSP integration in parallel. Local models are replaceable inference backends only; Gemma is optional research/test material and is not the MANA Engine. Hermes-derived ACP/MCP and agent capabilities must be integrated as local adapters, without a mandatory public IP or remote server in the final product.

Any inference backend must be independently testable and replaceable. A successful APK build, native library presence, model download or source-contract check does not prove autonomous local operation. Local readiness requires a real local-only response, offline operation, memory persistence and recovery tests on the target device.

First-run setup explains required Android permissions, opens official system permission flows, and verifies the actual result. The app must not silently reboot, bypass permissions, claim to replace protected System UI/lock screen, or flash partitions. Visual direction uses the approved dark-navy MANA identity and the 27 November avatar/launcher design.

MANA's autonomous work is resource-aware and Android-managed: WorkManager/foreground services, checkpoints, bounded retries, visible notifications, and cancellation. Android may defer or stop background work. Consequential actions, external data sharing, app/model installation and updates remain user-approved. The app audits only information exposed by Android APIs and marks inaccessible values as unknown. See [the revised app scope and self-audit specification](docs/MANA_OS_REVISED_SCOPE_AND_SELF_AUDIT_RU.md).

## System integration and firmware track

- Build the MANA system layer into a pinned Android 16 AOSP tree and integrate the unified modules as product/system components.
- Verify exact RMX5566RU device tree, vendor interface, kernel source, VINTF, partition metadata and signing/recovery path.
- Preserve the native realme/OPlus hardware foundation, Google Play Services and required Realme services.
- Do not describe an APK, source ZIP or unsigned archive as a complete OS or flashable OTA.

## Mana K — unified AI contract

The single source of truth for MANA identity, brain routing, LiteRT-LM/Gemma integration, encrypted memory, emotion journal, continual learning, Guardian safety, Evolution updates, and crash/stability gates is [MANA_K_CORE.md](MANA_K_CORE.md). The earlier ManaK.md is retained only as historical context. All AI-related modules must implement this shared contract; do not create duplicate brains or personalities.

## Core architecture

The requested Shogun MANA brain, MANA Hydra capability orchestration and MANA Engine integration plan are documented in [docs/SHOGUN_MANA_HYDRA_MANA_ENGINE_ARCHITECTURE.md](docs/SHOGUN_MANA_HYDRA_MANA_ENGINE_ARCHITECTURE.md). Existing MANA Brain code is preserved as the initial inference-routing foundation.

Multi-model dialogue federation (OpenAI, Anthropic, Google, xAI and local inference) is specified in [docs/MANA_MULTI_GPT_DIALOGUE_ARCHITECTURE.md](docs/MANA_MULTI_GPT_DIALOGUE_ARCHITECTURE.md). This is an architecture specification; provider adapters and live multi-model dialogue still require implementation and testing.

## Project status

The full implementation status, CI evidence, ROM blockers and next engineering stages are tracked in [docs/PROJECT_EXECUTION_STATUS_2026-11-27.md](docs/PROJECT_EXECUTION_STATUS_2026-11-27.md).

This repository contains the MANA product requirements, Android application/runtime source, MANA Brain JVM foundation, platform Binder service contracts, AOSP packaging scripts, device profile and flashing/recovery research. The launcher workflow was corrected after run 1011 failed on an incorrect Gemma download filename; run 1012 is rebuilding with an official Hugging Face file URL and compiled-manifest checks for dialer removal. See [the CI remediation and RMX5566RU firmware gate report](docs/CI_REMEDIATION_AND_RMX5566RU_GATE_2026-11-27.md). The repository does **not** contain a complete AOSP source checkout or a validated bootable RMX5566RU ROM/kernel build.

The device profile is in [device/RMX5566RU_TARGET_PROFILE.md](device/RMX5566RU_TARGET_PROFILE.md). The OS architecture and stages are in [os/README.md](os/README.md) and [os/BUILD_SEQUENCE.md](os/BUILD_SEQUENCE.md). Kernel source findings are in [kernel/DEVICE_KERNEL_SOURCE_AUDIT.md](kernel/DEVICE_KERNEL_SOURCE_AUDIT.md).

## Safety and accuracy

The target device reports Linux 5.15.197, Qualcomm SM6225/bengal, a locked bootloader and green Verified Boot. Do not flash experimental boot, vendor_boot, dtbo, vbmeta, recovery, super or OTA images. Do not use another phone's SM6225 kernel as a drop-in kernel.

A source project, a successful Gradle APK build, a full AOSP/Soong product build, and a bootable image are separate milestones. The current pipeline distinguishes source archives, debug prototypes and unsigned release APKs. None of those is a flashable ROM. The target remains blocked on exact device tree, OEM kernel/vendor sources, VINTF, partition/AVB metadata and a verified stock restore path.


## Unified MANA self-audit and firmware-preparation product

The bootstrapper is part of this same MANA repository and is not a separate product. Its device profile, audit scripts and tests live under `bootstrapper/`; the Android-facing integration lives in the existing `launcher/app` module. The OTA capability probe is integrated at `launcher/app/src/main/java/com/mana/launcher/ManaOtaCapabilityProbe.kt` (merged from PR #19). The intended user experience is one MANA application installed normally, with the audit, firmware-readiness and future update workflow presented inside MANA.

### Unified workflow target

1. On first launch, MANA identifies the device using Android public APIs and gathers only information the OS exposes; unknown or restricted values remain explicitly unknown.
2. MANA runs the existing device audit and compares the result with `device/RMX5566RU_TARGET_PROFILE.md` and firmware gates.
3. MANA checks update capabilities, signature/hash validation and available trusted sources. The OTA capability probe is read-only; it does not grant itself Device Owner or elevated privileges.
4. MANA can prepare source changes and run tests/builds through the repository's CI/build workers when configured. The Android app itself is not an AOSP build host and must not claim it can manufacture proprietary vendor files.
5. A future RMX5566RU image is eligible for installation only after exact-device compatibility, trusted signing, OTA support and a verified stock-recovery path are all proven. Otherwise the app reports BLOCKED with the missing gates.

### Important product boundary

There is one MANA project and one intended MANA app experience; no separate Bootstrapper app is required. The current `bootstrapper/bootstrap.sh` is a developer/CI audit utility, not a user-facing installation requirement. The Android app integration is in progress and must be built and tested before an installable APK can be claimed. A normal APK cannot silently replace protected Android partitions, unlock the bootloader, bypass Verified Boot, or reboot/flash without explicit user confirmation. These limits do not change the long-term goal of evolving this same repository into the RMX5566RU MANA firmware.
