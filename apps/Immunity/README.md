# MANA Immunity — CI branch

Standalone Android companion project for the MANA security layer.

- Android application ID: `com.mana.immunity`
- Minimum Android version: 10 (API 29)
- Compile / target SDK: Android 16 (API 36)
- Build toolchain: JDK 21, AGP 9.5.0, Gradle 9.6.0
- Source snapshot version: 0.1.0-alpha

The compact source archive is stored as numbered Base64 pieces in `source/`. The GitHub Actions workflow reconstructs it, validates the archive, runs the source contract checks, builds the debug APK, runs Android Lint, and publishes the APK plus SHA-256 as the `mana-immunity-debug-apk` workflow artifact.

This is a debug build, not a Play-signed release. Installing it on a physical Realme RMX5566 and testing runtime behavior still requires device access. It does not replace Android system security or Play Protect and does not claim reliable Pegasus-class spyware detection.

See the full source documentation inside the reconstructed `Immunity/README.md` and `Immunity/docs/SECURITY_MODEL.md`.
