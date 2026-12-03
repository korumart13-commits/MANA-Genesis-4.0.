# MANA Genesis 4.0 — RMX5566RU target profile

Status: device profile compiled from the owner's prior Termux audit plus the owner's correction dated 2026-12-03. This is a build/compatibility target, not proof of a bootable ROM.

**Owner correction (2026-12-03):** the owner reports that the bootloader is unlocked. The archived 2026-11-27 audit reported it locked; that older observation is historical and must not be presented as the current state. Current read-only boot properties and AVB state have not yet been recollected after the owner's correction.

## Confirmed device data
- Product/model: realme RMX5566RU / RE645F — realme C85 4G variant (Qualcomm Snapdragon 685), not the C85 5G / Dimensity 6300 variant
- Device: RE645F
- SoC/platform: Qualcomm SM6225, board/platform bengal, hardware qcom
- Android: 16 / API 36
- Build fingerprint: realme/RMX5566RU/RE645F:16/BP2A.250605.015/V.2f025ac-8895bb-9a8318:user/release-keys
- Incremental: V.2f025ac-8895bb-9a8318
- Earlier reported firmware build: RMX5566_16.0.5.1310(EX01)
- Earlier reported security patch: 2026-10-01
- ROM/UI: OPlus V16.0.0 / realme UI V7.0
- OTA profile: RMX5566_11.F.03_2030_202610170441
- NV ID: 00110111
- ABI: arm64-v8a, armeabi-v7a, armeabi
- Kernel: Linux 5.15.197-android13-8-o-01074-gdfa4acfa411e, aarch64
- Active slot: _a
- A/B updates: enabled
- Dynamic partitions: enabled
- Boot device: 4744000.sdhci
- Verified Boot: green in the 2026-11-27 archive only; current state after the reported unlock is unverified
- Bootloader: owner-reported unlocked (2026-12-03); current read-only property confirmation pending
- Previously reported /data: approximately 218 GB total, 101 GB used, 117 GB free

## Build constraints
1. Treat this as an Android 16 / API 36 ARM64 integrated-OS target; the launcher and assistant are source modules inside the OS project.
2. Keep the stock boot chain, AVB, vendor image, modem, and partition layout untouched.
3. Do not produce or flash boot.img, vendor_boot.img, dtbo.img, vbmeta.img, recovery, super, or OTA firmware until exact device-specific sources, partition metadata, signing requirements, and a tested stock restore/recovery path are verified. An unlocked bootloader does not prove that an image is compatible or safely bootable.
4. Do not start a separate APK workflow. Integrate MANA Launcher and MANA Assistant as Android product modules in the eventual AOSP build. They are not a replacement for the operating system or kernel.
5. Preserve Android permission boundaries. An unlocked bootloader does not imply Android root, system privileges or Device Owner status. No privilege escalation or AVB bypass may be assumed.
6. MANA Engine Core, memory and deterministic tools must work without generative model weights. Local inference adapters and cloud providers are optional. LiteRT-LM/Gemma are not mandatory foundations. Any selected model must respect RAM, storage, thermal limits, provenance and licensing.
7. The active slot _a is an observation only; never hard-code it for installation or updates.

## Still unverified / unavailable from the prior audit
- Exact RAM configuration and memory available to applications
- Exact partition sizes and contents, including boot, init_boot, vendor_boot, dtbo, vbmeta, super, product, odm, and recovery
- Device-specific kernel source/config, device tree, vendor blobs, HAL manifests, VINTF compatibility matrix, proprietary firmware
- Current bootloader lock variables, AVB state and OEM restore path (owner reports unlocked; read-only recheck pending)
- AVB key/chain details and the device's exact OTA payload format

## Required build stages
- Stage 1: validate JVM system services and compile/test MANA Android product modules against a pinned Android 16 AOSP tree.
- Stage 2: integrate the modules into the verified RMX5566RU product configuration without modifying the stock phone.
- Stage 3: gather/verify OEM device sources and compatibility metadata before device-specific ROM work.
- Stage 4: only after source and recovery prerequisites are proven, evaluate a device-specific ROM build. No universal flash package is acceptable.


## Model-code clarification
The owner's runtime hardware audit reports RMX5566RU / RE645F, Qualcomm SM6225, `bengal`, `qcom`, and Adreno 610. Public device listings map this to the realme C85 (Snapdragon 685 / 4G variant). realme's official C85 specification lists Snapdragon 685; its separate official C85 5G specification lists MediaTek Dimensity 6300. Therefore, despite the earlier “C85 5G” name used in conversation, the recorded hardware is the C85 4G platform. The model code, runtime fingerprint and SoC take precedence over the marketing label. Do not select C85 5G / RMX5253 firmware or kernel sources for RMX5566RU.
