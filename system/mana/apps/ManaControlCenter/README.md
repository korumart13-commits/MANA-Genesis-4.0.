# MANA Control Center

Status: Android 16 Java source implementation; CI compilation and source-contract checks are required before release. RMX5566RU runtime behavior remains to be verified on device.

## What it contains

- A dark navy dashboard following the shared MANA palette.
- Live read-only RAM data from `ActivityManager.MemoryInfo`.
- Battery percentage and charging status from Android's sticky battery broadcast.
- Internal data-volume total/used/available values from `StatFs`.
- Device manufacturer/model and Android release/API from public `Build` fields.
- Two-column quick-action cards for Wi-Fi, Bluetooth, mobile network, location, display, sound, notifications, battery, apps, security, privacy and accessibility.
- A user-addable Android Quick Settings tile which opens this dashboard.

## Security and behavior

- No new manifest permissions.
- Remains `privileged: false` and uses the default app certificate.
- Protected settings are opened through Android's own `Settings.ACTION_*` activities.
- Missing OEM settings activities fall back to the general Settings app.
- RAM data is observational only. The app does not kill processes, force-stop packages, clear caches, or write protected system settings.
- The Quick Settings tile is a shortcut, not a radio toggle. The owner adds it from Android's tile editor.

## Validation boundary

The GitHub workflow compiles the Java source against Android 36 and checks the public API/data-source and no-process-killing contract. This is not a full AOSP build, a replacement for Realme System UI, or an RMX5566RU on-device test.
