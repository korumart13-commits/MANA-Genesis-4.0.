# KORA2.4 — first implementation slice

KORA2.4 reuses selected MANA Genesis 4.0 Android foundations but changes the integration model: official ChatGPT remains the cloud intelligence and KORA provides local capabilities through separate Android applications.

## First-version components

1. KORA Bridge — signature-protected IPC/status endpoint for trusted KORA apps.
2. KORA Memory — encrypted persistent notes/context using Android Keystore AES-256-GCM; provides remember/search/count methods.
3. KORA Debugger — read-only Android device report using public APIs, with user-initiated share/export.
4. KORA Recovery — deferred until portable, authenticated backup encryption and restore tests are implemented.

## Important integration boundary

An ordinary Android app cannot inject tools into, patch, or silently control the official ChatGPT app. The bridge exposes an Android IPC contract for KORA apps and supported integrations. Direct in-chat invocation from the official ChatGPT Android app remains blocked until OpenAI provides a supported mobile app/connector mechanism for this local endpoint. Share intents are a user-mediated fallback, not automatic two-way tool calling.

No API-key-based ChatGPT clone is included. No ChatGPT credentials, cookies, tokens, or private app data are accessed.

## Reused MANA foundations

- Android/Kotlin Gradle setup and Android 16/API 36 compatibility direction.
- Existing one-authoritative-runtime and encrypted-memory design principles.
- Existing MANA Binder/service separation and Android permission-aware diagnostics concepts.
- Existing recovery-first and fail-closed behavior.

## Build

From launcher/: gradle :kora-bridge:assembleDebug :kora-memory:assembleDebug :kora-debugger:assembleDebug

Each KORA module is an independent Android application. Existing MANA launcher/brain modules remain separate.

## Status

- Bridge app/provider scaffold: implemented; CI pending.
- Memory app/provider with Keystore AES-GCM: implemented; CI pending.
- Debugger app with read-only public-API report: implemented; CI pending.
- Recovery: deferred; portable backup/restore needs a tested user-controlled backup encryption key.
- Direct official ChatGPT mobile integration: blocked by lack of a supported local-tool invocation interface.
- Device verification: not yet performed.
