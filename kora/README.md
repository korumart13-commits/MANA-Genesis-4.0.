# KORA2.4 — first implementation slice

KORA2.4 reuses selected MANA Genesis 4.0 Android foundations but changes the integration model: official ChatGPT remains the cloud intelligence and KORA provides local capabilities through separate Android components.

## First-version scope

1. KORA Bridge — local, permission-gated interface between KORA components.
2. KORA Memory — encrypted persistent notes/context, exposed through the Bridge.
3. KORA Debugger — read-only Android diagnostics and exportable reports.
4. KORA Recovery — backup/restore of KORA-owned data only.

The first commit implements the Bridge app/provider foundation. Memory, Debugger and Recovery are next implementation slices and are not claimed complete.

## Important integration boundary

An ordinary Android app cannot inject tools into, patch, or silently control the official ChatGPT app. The bridge therefore exposes a documented Android IPC contract for KORA apps and supported integrations. Direct in-chat invocation from the official ChatGPT Android app remains blocked until OpenAI provides a supported mobile app/connector mechanism for this local endpoint. Share intents are a user-mediated fallback, not automatic two-way tool calling.

No API-key-based ChatGPT clone is included. No ChatGPT credentials, cookies, tokens, or private app data are accessed.

## Reused MANA foundations

- Android/Kotlin Gradle setup and Android 16/API 36 compatibility direction.
- Existing one-authoritative-runtime and encrypted-memory design principles.
- Existing MANA Binder/service separation and Android permission-aware diagnostics concepts.
- Existing recovery-first and fail-closed behavior.

## Build

From launcher/: gradle :kora-bridge:assembleDebug

The module is independent from the existing MANA launcher app. Do not merge it into the MANA product entry point.

## Status

- Bridge module scaffold: implemented in this branch.
- Android IPC access control: signature permission; KORA companion apps must share the signing certificate.
- Persistent encrypted memory API: planned for the next slice.
- Direct official ChatGPT mobile integration: blocked by lack of a supported local-tool invocation interface.
- Build/device verification: pending CI or Android SDK runner.
