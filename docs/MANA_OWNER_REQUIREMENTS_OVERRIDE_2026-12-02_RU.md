# MANA Genesis 4.0 — owner requirements override (2 December 2026)

This document records the owner's latest explicit direction and supersedes conflicting legacy requirements on this feature branch.

## Product direction

- Deliver one installable Android application with one MANA identity and one first-run setup flow.
- Preserve and extend the existing MANA Brain, Shogun, Hydra, MANA Engine, memory, diary, avatar, voice, learning, maintenance and device-integration work. Do not replace the project with a bridge-only app, launcher mock or unrelated assistant.
- Do not use Gemma, Gemini, LiteRT-LM or a pre-packaged third-party model as the mandatory MANA brain/runtime.
- Treat MANA Engine, orchestration, memory, planning, tool contracts, permission broker, lifecycle, diagnostics and recovery as project-owned code. Reuse compatible industry techniques and open-source components only behind adapters, with pinned versions, license review, provenance and tests.
- Optional cloud providers may be connected only when the owner configures credentials and explicitly allows the particular request. A cloud provider is not MANA's identity.
- A local neural language model is a separate optional inference component. A software runtime alone is not a trained language model; do not claim generative offline reasoning until an actual compatible model is installed and tested. MANA's deterministic tools, memory, workflows and diagnostics must still work without it.

## One-app installation and Android access

The deliverable is one APK and one app-level setup wizard. The owner installs it normally, opens it, and presses one primary action: **УСТАНОВИТЬ MANA**. MANA then:
1. detects Android version, ABI, device capabilities and resource limits using documented APIs;
2. prepares app-private encrypted storage, memory, journal and task checkpoints;
3. registers only implemented capabilities;
4. checks each required Android permission, app-op, role or special-access setting;
5. opens the corresponding official Android settings/dialog only when owner action is needed;
6. verifies the resulting grant and records the actual state;
7. enables each feature only when its required API and permission are present;
8. reports READY, READY_WITH_LIMITATIONS or OWNER_ACTION_REQUIRED.

ADB debugging, Accessibility, notification access, usage access, overlay, assistant role, Device Owner and platform-signed services are distinct mechanisms. MANA may detect or guide the owner through supported setup, but an ordinary APK cannot silently enable them, grant itself Device Owner, obtain platform signing, root the phone or bypass Android's permission model. ADB is an optional owner-enabled diagnostic/control channel, not a universal permission bypass. The app must never claim access that Android has not actually granted.

## Capability and execution contract

- Every action is a registered capability with a stable identifier, declared access mechanism, required grants, risk level, availability state and audit event.
- No arbitrary shell execution, hidden persistence, privilege escalation, silent collection or unrestricted cross-app access.
- Read-only actions can run when their documented access is present.
- Local changes and external side effects are separated. Installation, messaging, purchases, account changes, data export, firmware operations and irreversible actions require operation-specific owner confirmation.
- Permissions and consent are checked again immediately before dispatch, not only during first-run setup.
- A denied or unsupported capability returns a truthful blocked status; the rest of MANA continues.
- Self-development creates reviewed patches, tests them in isolation and stages signed updates with rollback. It never silently edits protected OS components or installs its own unreviewed code.

## Platform strategy

Use documented Android APIs and patterns from Android Enterprise, AppFunctions, App Intents-style declarations, foreground services, WorkManager, Keystore, Binder/AIDL, PackageInstaller and role-based integrations where appropriate. These are design references, not permission bypasses. Device Owner and platform-signed system services are separate deployment modes requiring proper provisioning or an AOSP product build.

## Release truth

The branch is not an installable release merely because source files or a CI workflow exist. Record separate evidence for source, host tests, CI, debug APK, signed APK, emulator test and physical-device test. No ROM/OTA claim without exact RMX5566RU sources, verified signing and recovery.
