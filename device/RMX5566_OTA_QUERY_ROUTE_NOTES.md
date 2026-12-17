# RMX5566RU OTA route verification

## Device identity used for the query

- Product/model: RMX5566RU
- Device/codename: RE645F
- Current build reported by owner: RMX5566_16.0.5.1310(EX01)
- Current OTA version: RMX5566_11.F.03_2030_202610170441
- NV carrier identifier: 00110111
- Reported OS: Android 16 / Realme UI 7

## Why a second regional route is tested

The earlier Java OTA probe supplied the literal model RMX5566RU while selecting Region.EU. A public OPlus tracker documents that its EU route normally derives an EEA model suffix, while its RU route derives the RU model suffix and uses the RU carrier mapping. The device's reported product suffix and NV carrier therefore justify testing the explicit `ru` route separately; this does not prove that the phone is a Russia-region firmware variant or that this route will return a package.

The new workflow uses the exact full OTA version, explicit model RMX5566RU, route `ru`, and NV carrier `00110111`. It uses a zero placeholder GUID and a randomly generated request token from the third-party client. It does not read or send the owner's IMEI, serial number, Android ID, or account credentials.

## Data handling

The workflow records only response status, version metadata, component names/versions/sizes/MD5 values and whether a download link exists. It deliberately omits signed download URLs and does not download any firmware. No device partitions are read or written.

Third-party query implementation: JerryTse-OSS/OPlus-Tracker, pinned revision `5fb63e1859f0c957b503e4fc941d142d46808e5a`, LGPL-3.0. This is a query utility, not an OEM source release.

## Build boundary

A successful metadata query is not a full firmware package. Component/delta results must be reconciled against the exact currently installed build and all required partitions before extraction or image construction. No C85 5G / RMX5253, unrelated Realme, Xiaomi, or Android 15/Indonesia files are acceptable substitutes.

The workflow is discovery-only. It does not unlock the bootloader, disable AVB, flash, sideload, or alter the handset.


## Package identity inspection

The discovery workflow now performs metadata-only HTTP range inspection of the returned OTA ZIP using a pinned MIT-licensed inspector. It reads only the ZIP central directory and META-INF/com/android/metadata fields; it does not fetch package payload bytes or download the firmware. The report records whether payload.bin and image entries are present, plus pre/post build constraints where available. This is used to distinguish a complete package from an incremental package before any full download or extraction is considered.
