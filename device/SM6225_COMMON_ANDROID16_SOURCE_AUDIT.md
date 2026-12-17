# SM6225 / bengal Android 16 common-source audit

This file records reusable public Qualcomm platform sources found during the RMX5566RU firmware search. They target the SM6225/bengal 5.15 platform family and LineageOS 23.2 / Android 16. They are useful common HAL and policy inputs, but they do **not** identify or replace the realme C85 4G's exact device tree, proprietary vendor image, kernel source or boot-chain metadata.

## Pinned source references

| Component | Repository | Pinned revision | Intended role |
|---|---|---|---|
| Display composer / allocator HAL | [android_hardware_qcom-caf_sm6225_display](https://github.com/uzbforce/android_hardware_qcom-caf_sm6225_display) | 2bc7ebace01996c1725593fd10e64962154d0518 | Common SM6225 display HAL |
| Vendor SELinux policy | [android_device_qcom_sepolicy_vndr_sm6225](https://github.com/uzbforce/android_device_qcom_sepolicy_vndr_sm6225) | 5429896afe3169e55f7c5a33e5a15447f5f6ee44 | Common SM6225 vendor policy |
| Media / codec HAL | [android_hardware_qcom-caf_sm6225_media](https://github.com/uzbforce/android_hardware_qcom-caf_sm6225_media) | 03414335fa7fa9783a51a9e6ac38f6cbd9029205 | Common SM6225 media HAL |
| Primary audio HAL | [android_hardware_qcom-caf_sm6225_audio_primary-hal](https://github.com/uzbforce/android_hardware_qcom-caf_sm6225_audio_primary-hal) | 6f77f956487bddc892b0a054fe00de05638f724d | Common SM6225 audio HAL |
| Audio Graph Manager | [android_hardware_qcom-caf_sm6225_audio_agm](https://github.com/uzbforce/android_hardware_qcom-caf_sm6225_audio_agm) | 0e2e45e0891bd8f0059e9c6af02868e66da26e4d | Common SM6225 audio graph manager |
| Data / IPA config manager | [android_hardware_qcom-caf_sm6225_data-ipa-cfg-mgr](https://github.com/uzbforce/android_hardware_qcom-caf_sm6225_data-ipa-cfg-mgr) | 9252e280accd6a2799fa7e01969abd11104fe8c8 | Common SM6225 data/IPA integration |

The manifest device/SM6225_COMMON_ANDROID16_SOURCE_MANIFEST.xml pins exact commits rather than floating branches, so future updates cannot silently change the source being audited.

## What this solves

- Gives the MANA AOSP work a pinned starting point for generic SM6225 display, media, audio, data and vendor-policy source.
- Avoids rewriting common Qualcomm HAL components from scratch.
- Makes the external source revisions reproducible and reviewable.

## What this does not solve

- No RMX5566/RE645F device tree was found.
- These repositories do not contain the exact C85 panel, camera, touch, sensors, radio, NFC, fingerprint, charger, thermal and Oplus-specific device configuration as a complete matched set.
- These are not proprietary vendor libraries from the user's current firmware.
- No exact OEM 5.15.197 kernel source, matching defconfig/DTS/DTBO or vendor module ABI has been verified.
- No VINTF, SELinux, AVB, boot or hardware test has been passed for RMX5566RU.

Some repositories include NOTICE files while others do not expose a repository-root license file. Before redistributing any source or binaries, the individual file headers and upstream licensing must be audited. The manifest is a source reference list, not a license grant.

## Next required source

The proprietary vendor / odm libraries and firmware must come from an exact RMX5566RU stock package matching the user's build lineage, or an OEM-published matching blob release. Do not copy Xiaomi, Redmi, C85 5G / RMX5253, Realme 12 or other SM6225 device blobs into this target. Same SoC does not mean same camera, display, radio, sensor or boot configuration.

The exact-build OTA query is tracked by workflow MANA exact RMX5566 OEM OTA query. It uses the owner's recorded model, OTA version, RUI 7, NV ID and EU region, and intentionally does not download or flash firmware. Only after a matching full package is identified should a separate offline extraction and compatibility audit be attempted.
