# MANA Firmware Center

This Android library is embedded inside the single `com.mana.launcher` ManaOS application. Its UI and network implementation are derived from the MIT-licensed `suddenBook/OPlus_firmware_download` project, pinned at commit `48eb81f44ee8272e36e21a32e7e64ff9c2acedd6`. The original MIT copyright notice is retained in `licenses/OPlus_firmware_download_MIT.txt`.

## What it does

- Reads local OTA-relevant properties from the phone: exact product code, current OTA build, realme UI/ColorOS generation, region mark and NV identifier.
- Queries the official OPPO/realme OTA endpoint using the encrypted protocol for the detected RUI/region.
- Uses public catalog fallbacks where available; the optional private mirror remains disabled unless an owner separately configures secrets.
- Presents the detected package version, file size, patch and checksums.
- Saves the ZIP through Android's Storage Access Framework and uses a foreground service with resumable range downloads and integrity checks.

The device profile test pins the known RMX5566RU / RE645F Android 16 values: RUI 7, OTA build `RMX5566_11.F.03_2030_202610170441`, NV `00110111`, and `EX01` resolved to the global endpoint.

## Explicit safety boundary

This module discovers and downloads firmware; it does **not** flash, write boot/vendor/system partitions, change the bootloader, or bypass AVB. It never uses an IMEI or account secret to query a release. A downloaded package is not proof that the exact target build is installable. The user must verify package applicability and complete installation only through the OEM-supported local update/recovery route. If the OEM flow rejects or does not recognize the package, MANA must stop and preserve diagnostics rather than attempt a raw partition write.

The current target device has a locked bootloader. No matching RMX5566RU vendor/device-tree/AVB-signed ROM build has been validated, so the Firmware Center does not expose a fabricated "flash now" action.
