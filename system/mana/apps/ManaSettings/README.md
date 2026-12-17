# MANA Settings

Status: Android 16 Java source implementation; CI compilation and device behavior must be verified before release.

## Purpose

This is the existing non-privileged `ManaSettings` Soong app. It is the navigation hub for device and MANA-app settings. It is not a second Android Settings provider, not a SystemUI replacement, and not part of MANA Brain.

## Screen groups

- Connections: Wi-Fi, Bluetooth, mobile network and location.
- Display and appearance: display, sound and date/time.
- Notifications and apps: this app's notification settings, installed-app management and the main MANA launcher's app-details page.
- Privacy and security: Android privacy, security and accessibility panels.
- Device maintenance: battery, storage and device information.
- App management: the MANA Settings app's own Android app-details page.

## Implementation contract

1. Use public `Settings.ACTION_*` intents and let Android render protected controls.
2. Do not write `Settings.System`, `Settings.Secure` or `Settings.Global` values directly.
3. Do not request runtime, signature, privileged, Device Owner or root permissions.
4. If a manufacturer ROM omits a dedicated settings activity, fall back to `Settings.ACTION_SETTINGS` and show a message.
5. The device summary contains only public `Build` fields; unavailable values are not guessed.
6. Keep this app separate from `ManaControlCenter`; the latter remains the shortcut/tile surface.

## Build and verification

The existing `.github/workflows/mana-android-ui.yml` compiles all Java UI modules against Android 36 and checks manifest permission boundaries. The extended source-contract checks also verify the settings routes and fallback behavior. A successful CI source compile does not prove that every OEM settings activity exists or that the app has been tested on RMX5566RU.
