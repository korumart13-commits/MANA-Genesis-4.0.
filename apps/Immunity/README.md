# MANA Immunity — standalone Android companion

Standalone Android security companion for the MANA system.

- Android application ID: `com.mana.immunity`
- Minimum Android version: 10 (API 29)
- Compile / target SDK: Android 16 (API 36)
- Build toolchain: JDK 21, AGP 9.5.0, Gradle 9.6.0
- Source snapshot version: 0.1.0-alpha

## Build pipeline

The compact source archive is stored as numbered Base64 pieces in `source/`. GitHub Actions reconstructs and validates it, applies the explicit AGP AIDL build feature, runs source contract checks, builds the Immunity debug APK, and runs Android Lint. It then builds the existing MANA launcher with Gradle 8.13 and the same runner's Android debug keystore. Both APKs and their SHA-256 checksums are uploaded as the `mana-immunity-and-launcher-debug-apks` workflow artifact.

## MANA integration

The MANA launcher now contains a client for the Immunity AIDL service. When the MANA foreground engine starts, it attempts to bind to the explicitly named Immunity service and report a connection event. Missing Immunity or a denied signature permission does not prevent MANA from starting.

The cross-app Binder endpoint is guarded by the signature-level permission `com.mana.immunity.permission.BRAIN_ACCESS`. Android only grants it when MANA and Immunity are signed with the same trusted certificate. The CI debug APKs share the same ephemeral runner debug keystore and are intended only for development/testing. A production release requires both packages to be signed with the same owner-controlled private release key; no private key is stored in this repository.

The current client can read the Immunity security summary, report MANA events, request a security review, read the bounded action mailbox, and acknowledge actions. It does not silently execute destructive or high-impact commands.

## Security scope and limitations

Immunity is not a full antivirus or replacement for Android system security / Play Protect. It uses public Android APIs to inspect package metadata, signing-certificate fingerprints, selected permission/device security signals, and URL heuristics. It cannot inspect private files or process memory belonging to other apps, cannot uninstall apps without user/system authority, and does not claim reliable Pegasus-class spyware detection.

A debug build is not Play-signed and physical-device runtime validation on a Realme RMX5566 is still required.
