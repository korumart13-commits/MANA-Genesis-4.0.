# MANA Immunity — standalone Android companion

This is a separate Android app project for MANA's local security layer. The full Android Studio project is stored as a source archive in this folder.

- Package: `com.mana.immunity`
- Target: Android 16 / API 36; min Android 10 / API 29
- Version: 0.1.0-alpha
- Build output: GitHub Actions artifact `mana-immunity-debug-apk`

The alpha includes local package metadata review, local URL heuristics, an Android Keystore AES-GCM vault, device security signals, package-change event logging, and a signature-protected AIDL bridge for MANA Brain.

**Limits:** This is not a full antivirus or a replacement for Android/Play Protect. It cannot inspect private data or memory of other apps, cannot replace system security, and does not claim reliable Pegasus detection. Passwords are never harvested from other apps or sent to MANA. MANA Brain must use the AIDL contract, share the trusted signing certificate, validate policy actions, and acknowledge processed commands.

See `MANA-Immunity-Source.zip.b64` for the complete source archive.