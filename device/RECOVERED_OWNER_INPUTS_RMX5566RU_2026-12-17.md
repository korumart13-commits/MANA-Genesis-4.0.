# Recovered RMX5566RU owner-provided inputs

Audit date: 2026-12-17
Target: realme RMX5566RU / RE645F, Qualcomm SM6225 / bengal, Android 16.

This inventory was reconstructed from the user's existing ChatGPT Library uploads and prior Termux audit archives. It avoids asking the owner to repeat device properties or rerun already completed diagnostics.

## 1. Recovered Termux audit archives

### v2 — 2026-11-27 02:21 (+03:00)
File: `mana_rmx5566_audit_20261127_022142.zip`
Size: 121,728 bytes
SHA-256: `c0406a52808fef8328c49b179b4b20a9f9222f42a76c0a85d20538141c99dff8`
Integrity: ZIP test passed.
Contents include:
- Exact build properties and runtime kernel release.
- Vendor and ODM VINTF manifests, compatibility matrices and service declarations.
- Mount/filesystem metadata.
- No partition contents or proprietary binary blobs.

### v3 — 2026-11-27 04:37 (+03:00)
File: `mana_rmx5566_audit_20261127_043744.zip`
Size: 123,981 bytes
SHA-256: `fb1456909cbf6e83259a597b21549c8b0f79e74df09ad0cf4a15b0f2a10a19b7`
Integrity: ZIP test passed.
Contents include:
- Exact Android/build/fingerprint and kernel metadata.
- 99 XML VINTF/compatibility files; all 99 parsed successfully as XML.
- 309 unique vendor kernel-module paths listed under `/vendor_dlkm/lib/modules`.
- Mount and filesystem metadata.
- No module binaries, shared libraries, firmware payloads or partition images.
- Kernel config, kernel headers, partition metadata and device-tree metadata were not readable by the read-only Termux audit.

### Confirmed target identity from the audit
- Model: `RMX5566`; product: `RMX5566RU`; device: `RE645F`.
- SoC: `SM6225`; board: `bengal`; hardware: `qcom`; ABI: `arm64-v8a`.
- Android 16 / API 36; build `RMX5566_16.0.5.1310(EX01)`.
- Kernel: `5.15.197-android13-8-o-01074-gdfa4acfa411e`.
- Vendor API 33; VNDK 33; vendor security patch 2026-10-01.
- A/B and dynamic partitions enabled; AVB 1.2; verified boot green; bootloader locked; FBE encryption enabled.

The v3 archive is the preferred source for VINTF and kernel-module inventory. Do not treat its module path list as actual `.ko` binary files.

## 2. Recovered Windows-side diagnostic files

File: `MANA_OS_3_0_RE645F_DeviceConfig.tar`
Size: 40,960 bytes
SHA-256: `4644cdf0126c6108e4f375f67e7b0522abc9c98956a036ea34c3bbf8ddc94fdd`

Also present as `MANA_OS_3_0_RE645F_DeviceConfig.zip` (13,686 bytes; SHA-256 `9a5259fe4abae11cbac4f1a11792e2d38b4af2657594255f05c79525ed0d0e8e`).

Contains Windows helper files:
- `RUN_WINDOWS.cmd`
- `tools/collect_device_info.ps1`

These are diagnostic scripts, not Windows driver packs or OEM vendor binaries. The same archive also contains a preliminary RE645F device-tree scaffold; it explicitly contains no proprietary blobs, kernel binaries, HAL binaries or partition images.

## 3. Recovered MANA source packages — not OEM firmware

- `MANA_RMX5566_source.zip` — 463,393 bytes; SHA-256 `6934ebab223c6a9cc22e7d11d1b5e024f28f71e541b1b254baf9d80faa70e8be`. Contains MANA source and a non-buildable device-tree skeleton. Its README explicitly says no kernel, vendor blobs, partition table or signing keys are included.
- `MANA_Genesis_4.0_REALME_OTA_SOURCE_PACKAGE.zip` — 744,271 bytes; SHA-256 `f328e755e0d930c1ac24b337582cdca12ed2be1a0cd895cc1437957326df1720`. MANA source/engineering package, not the Realme stock OTA.
- `MANA_Genesis_4.0_DEVICE_UPDATE_PACKAGE.zip` — 743,417 bytes; SHA-256 `71f5951e6377480893094314629416f29a630e003681381b7f6ec60c60ccefd4`. MANA device-update engineering package, not OEM firmware.
- `MANA_Genesis_4.0_Firmware_Source_Scaffold.zip` — 8,472 bytes; SHA-256 `3f755e35cbf766332c6d4851a143dfac62e6f9e617ff195b4995b04a8c8ffbd5`. Explicit placeholders for firmware, kernel, vendor and device tree; empty by design.

## 4. OEM firmware archive status — correction

The prior assistant statement that an exact 11.70 GB RMX5566 factory package had already been found is not supported by the recovered history or uploaded files. The earlier Termux session recorded approximately 116 GB free storage, but no verified firmware filename, source URL, completed download, checksum or extraction result for an 11.70 GB package. That earlier assistant claim is withdrawn; do not use it as evidence.

A later exact-model OEM OTA query did return metadata for RMX5566RU update `RMX5566_16.0.5.1320(EX01)`, OTA `RMX5566_11.F.04_2040_202611042014`, with a component named `my_manifest`, reported size 7,284,202,875 bytes and MD5 `5c17710e34b7cbfbe6e4ec1197365fd7`. This is update metadata only. The package bytes have not been obtained; a previous CDN metadata probe returned HTTP 403. Do not call it a full OTA until package contents and pre/post build constraints are verified.

## 5. Next engineering use

1. Preserve and parse the recovered v3 VINTF XML and the 309-path vendor module inventory as device-specific evidence.
2. Use the exact HAL/service names and versions to build the device compatibility matrix.
3. Continue OEM OTA retrieval from the exact RMX5566RU update route, using a fresh signed URL and immediate package retrieval; retain source, size, hashes and package metadata.
4. Only after the OEM archive bytes are available, extract exact boot/vendor/odm/dtbo/super/firmware contents and compare against this audit.
5. Keep all emulator/AVD/Cuttlefish work disabled for this project. Do not flash or modify device partitions without explicit owner approval.

This file records what was actually recovered. It does not claim that proprietary vendor binaries or a flashable MANA OS ROM are present.
