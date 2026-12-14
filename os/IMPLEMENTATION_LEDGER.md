# MANA Genesis 4.0 — implementation ledger

Last reviewed: 2026-11-25  
Target profile: owner-reported realme C85 5G; exact runtime identity RMX5566RU / RE645F, Qualcomm SM6225/bengal/qcom, Android 16, arm64-v8a. Public C85 variant naming conflicts; runtime hardware is authoritative.

This is the authoritative completion ledger. A module catalog entry, UI placeholder, documentation page, or successful compile is not proof of a complete feature. Status is based on the source and CI evidence available in this repository.

## Status vocabulary

- **Implemented + tested** — executable source exists and automated tests pass.
- **Prototype / partial** — executable source exists but is not fully integrated, lacks device validation, or implements only part of the requirement.
- **Designed only** — architecture or catalog entry exists without executable feature behavior.
- **Blocked** — missing OEM/device artifacts, user credentials, platform role, API approval, or hardware test.

## Current source and CI snapshot

| Area | Current status | What is actually present / what remains |
|---|---|---|
| OS module catalog | Implemented + tested | 32 MANA/platform module descriptors and dependency graph. Catalog coverage does not implement the modules by itself. |
| Core boot lifecycle | Implemented + tested (JVM) | Dependency ordering, lifecycle, rollback and health snapshot in host JVM. Not Android init, kernel boot or a ROM. |
| MANA Microworld | Implemented + tested (JVM) | Persistent spaces, objects, evidence journal, experiment lifecycle, pause/resume, bounded state and AES-GCM atomic file store. Android Keystore adapter and device storage/restore validation remain. |
| Shogun / Hydra orchestration | Implemented + tested (JVM) | Typed task coordinator and capability-gated tool registry; default-deny authorization, audit events, per-call checks and stop-on-denial. Not Android Binder/SELinux enforcement and no arbitrary code execution. |
| Unified MANA Engine runtime | Core JVM tests pass; Android integration source added, launcher CI pending | Connects system supervisor, reasoning port, encrypted memory, Microworld and Shogun; lifecycle/health reporting, bounded memory context, explicit personal-memory opt-in, separate consent for personal memory in cloud prompts, and sensitive-request cloud denial. Android composition root now wires BrainBridge, Android Keystore-backed Microworld storage and chat entry point; still an app-process prototype, not a privileged OS daemon. Target-device validation remains. |
| MANA Brain routing | Implemented + tested | Local provider wins first; cloud requires explicit request permission; sensitive requests fail closed; provider selection is explicit. |
| Android local inference | Prototype; Android source compile verified | LiteRT-LM Android Engine/Conversation adapter is connected to the launcher Brain bridge. Real inference, performance, thermal behavior and long sessions on RMX5566RU remain unverified. |
| Local model catalog | Prototype with integrity checks | Pinned official Gemma 4 E2B LiteRT-LM artifact (2,588,147,712 bytes), owner acceptance of Apache 2.0, Wi-Fi-only DownloadManager transfer, free-space checks, exact size and SHA-256 verification. Device compatibility and actual target-device inference still require validation. |
| Cloud AI | Prototype; provider tests pass | OpenAI Responses, Anthropic Messages, Gemini generateContent and xAI Responses adapters. Android gateway encrypts credentials with Android Keystore and requires explicit per-request consent; local inference remains preferred. Provider account credentials and live calls are not supplied by this repository. |
| Yandex AI Studio / VK | Prototype; adapter tests and Android settings UI source compile verified | Official Yandex AI Studio provider and read-only VK users/profile + wall connectors have owner-facing settings, encrypted credential storage and opt-in controls. Live owner-authorized account tests and complete workflows remain. |
| Encrypted MANA Memory | Implemented + tested (core), Android integration prototype | AES-GCM local persistence, categories, search, retention candidates and owner-controlled forgetting; Android local prompt retrieval uses text matching, not vector embeddings. |
| Adaptive Intelligence | Prototype; opt-in scheduler and encrypted knowledge store source implemented | Owner-entered topics, Yandex Search API v2, daily WorkManager scheduling on unmetered Wi-Fi/battery-not-low, source URL/snippet provenance, encrypted cache, review and owner-approved deletion. It does not crawl arbitrary websites or train model weights. |
| MANA Diary | Implemented + tested (core), Android UI prototype | AES-GCM storage, update/search/export and owner-controlled deletion. Device lifecycle and recovery tests pending. |
| MANA Life Manager | Implemented + tested (core), Android UI prototype | Encrypted task storage and confirmation rules. Full calendar/reminder integration is not complete. |
| Contact Intelligence | Prototype | Explicit Android Contacts permission and local phone-number lookup. No contact data is uploaded. |
| Smart Receptionist | Prototype / partial; optional default-dialer path added | Playful policy, 10-second preference, unknown-number handling, summary preference, immediate Android CallScreeningService, plus an optional ACTION_DIAL + InCallService path. If the owner explicitly grants ROLE_DIALER and enables auto-answer, InCallService schedules answer after 10 seconds. This is not enabled by default and is not yet device-tested; no two-way AI call conversation, audio recording or live-call transcription/summary is implemented. |
| Avatar and voice | Implemented 3D prototype; Android source compile and glTF structure validation pass | Original 49-node full-body glTF character, 12 meshes, 12 PBR materials, six outfit/accessory variants and Idle/Speaking/Happy/Playful clips. SceneView/Filament preview and owner-enabled transparent floating overlay are integrated; outfit/accessory controls and TTS/expression state drive animation selection. A production weighted skin/viseme rig, on-device GPU validation, battery/thermal profiling and real-device animation tests remain. See `launcher/AVATAR_MODEL.md`. |
| Floating overlay | Implemented prototype; source compile verified | Compose/SceneView Filament overlay requires the user's “display over other apps” permission; it runs with a foreground notification, stop action, drag/snap/tap, and reads the selected local glTF outfit. Exact behavior on realme firmware is not yet device-tested. |
| Voice input/output | Prototype; optional system assistant entry point added | Russian speech recognition, Android TTS, an optional VoiceInteractionService/SessionService and owner role-request path exist. Actual assistant role selection, target-device behavior, voice quality, offline availability and animation sync still require device testing. |
| Game Intelligence | Prototype / partial | Installed game discovery/launch and foreground game detection after Usage Access permission; action framework is allowlisted and owner-gated. No universal screen-reading or hidden input injection. |
| Minecraft Bedrock | Working world-side prototype; Android transport partial | Installable Behavior Pack uses official Script API; companion spawn/follow/stay/explore/hide/status commands, bounded read-only exploration and owner-tagged Script Event command path exist. Pack CI validates/packages `.mcpack`. No authenticated Android-to-world transport, full navigation, block manipulation or complete autonomous bot yet. |
| Future Updates | Core state machine + encrypted Android inbox prototype | Dedicated screen captures typed or voice-to-text ideas into encrypted storage, supports owner-reviewed stage progression and explicit approval. Stage changes are manual records; it does not self-compile the OS, sign a ROM, or install updates independently. |
| Security policy | Implemented + tested as JVM model | Default-deny capabilities and audit events. Not Android permission enforcement, SELinux, Binder identity validation or filesystem sandboxing. |
| Storage safety | Prototype; Android SAF review, quarantine and owner-approved deletion implemented | Scans only an owner-selected folder, skips protected file types, copies candidates into MANA_Review, verifies SHA-256, supports restore, and can delete the original only after a second explicit confirmation plus matching SHA-256 checks of both original and quarantine copy. No silent deletion or broad filesystem access. Core planner remains a JVM policy model. |
| Settings / Control Center / System UI | Partial; Soong app CI passes | Product source now includes non-privileged ManaSettings and ManaControlCenter apps with shortcuts into Android protected settings panels; both are included in mana_product.mk and the four-app Android UI CI validation passed. A user-addable MANA Quick Settings tile is also present. These are not a replacement for privileged AOSP SystemUI, lock screen or platform-signed controls. |
| Yandex / VK apps and services | Prototype | Yandex AI Studio Text Generation API and read-only VK users.get/wall.get adapters exist with Android Keystore-encrypted credentials, owner-facing setup, explicit test-request confirmation and provider selection. No VK write operations exist. Owner account credentials, live quota/API tests and broader OAuth workflows remain. |
| Device ecosystem | Prototype / partial | ManaDevicesActivity lists already-paired Bluetooth devices after explicit Nearby devices permission and links to Android Bluetooth/Wi-Fi settings. It does not yet read watch/earbud health or sensors, send car commands, manage Wi-Fi devices, or provide multi-device local-node control. |
| Recovery / updater | Designed only | No verified device recovery image, signed OTA, rollback test or stock restore package. |
| AOSP / kernel / ROM | Blocked | No complete AOSP product build for exact RMX5566RU/RE645F. An official C85 5G (different MediaTek variant) source candidate was audited and rejected: it is MediaTek 5.15.180, while RMX5566RU diagnostics identify the standard C85 4G with Qualcomm SM6225/bengal/qcom and kernel 5.15.197. Exact matching Qualcomm source, DTS/DTBO, vendor modules, VINTF, AVB signing and recovery path remain unverified. No bootable MANA OS image exists. See [device kernel source audit](DEVICE_KERNEL_SOURCE_AUDIT_2026-11-25.md). |

| MANA Engine goal execution planner | Implemented in feature branch; CI pending | Model-independent typed execution plans with registered-capability validation, dependency ordering, bounded action budget, per-action Hydra authorization, owner-approval gate and per-step result reporting. This is the first execution-core increment, not a complete autonomous engine. |

| MANA Engine resource governor | Implemented in feature branch; CI pending | Host-supplied memory, thermal, battery, CPU and accelerator telemetry drives a bounded model/context/output/thread budget; stale telemetry, critical heat, low-battery background tasks and memory overflow fail closed. Wired into the MANA Engine runtime. |

| MANA llama.cpp resource-budget integration | Implemented in feature branch; CI pending | Model manifest supplies KV-cache estimate; adapter consults live resource governor before each local inference, caps context/output, adjusts CPU threads, falls back from unavailable accelerators, denies inference during critical thermal/memory conditions and reloads the model when effective context/thread settings change. |

| MANA local model task planner | Implemented in feature branch; CI pending | Default goal path prompts the configured model locally, requests schema-bounded JSON, rejects remote/non-local responses, validates registered capabilities and action count, and injects caller identity/data sensitivity from trusted runtime state rather than model output. |

| Local model backend neutrality | Implemented in feature branch; CI pending | Provider routing now identifies all connectors in the local namespace rather than hard-coding `local.llama_cpp`; cloud-disabled and sensitive requests can use any enabled, owner-authorized local model adapter, with fallback between local backends. |

| Android live resource telemetry | Implemented in feature branch; CI pending | Reads ActivityManager memory, BatteryManager battery/charging, PowerManager thermal state and available CPU cores. Unknown/older thermal telemetry is treated conservatively; no GPU/NPU is claimed without a tested adapter. Exposed through MANA runtime and diagnostics UI. |
| Unified GGUF + LiteRT local runtime | Implemented in feature branch; CI pending | CompositeLocalInferenceRuntime selects `.gguf` → MANA llama.cpp JNI or `.litertlm` → existing LiteRT-LM; switches only after unloading the previous backend and restores the owner-selected model after service restart. |
| GGUF model import | Implemented in feature branch; CI pending | Owner-initiated SAF import verifies GGUF magic, size/reserve and SHA-256; persists the active model choice and metadata locally. LiteRT-LM import remains pinned to the published Gemma artifact hash. |
| ARM64 native packaging | Implemented in feature branch; CI pending | Android app Gradle config invokes the pinned CMake build for `arm64-v8a`, packages `libmana_llama_jni.so`, and uses the JNI runtime in the same process as the MANA Engine. |
## Required completion gates

### 1. Exact device and operating system
- [ ] Obtain and verify exact OEM kernel source, defconfig, DTS/DTBO, vendor modules and toolchain for RMX5566RU/RE645F.
- [ ] Complete matching VINTF/HAL/vendor compatibility and partition metadata.
- [ ] Build the full Android 16 AOSP product reproducibly.
- [ ] Integrate MANA Launcher, Brain service, SystemUI, Settings, Control Center, permissions and boot branding into one product.
- [ ] Implement SELinux domains, Binder caller checks, AVB signing, A/B OTA and tested rollback/recovery.
- [ ] Test install/restore on a spare or safely recoverable device before touching the owner's daily phone.

### 2. Intelligence and model lifecycle
- [ ] Verify LiteRT-LM model compatibility, actual inference, memory use, latency, thermal load and battery on the target phone.
- [ ] Add license acceptance, model provenance/signature verification, storage/RAM compatibility checks and safe model rollback.
- [ ] Move Brain from launcher-only adapter to a stable OS service/Binder contract.
- [ ] Complete provider selection/settings UI for all cloud adapters; use Android Keystore, no embedded keys, no cloud without per-request permission.
- [ ] Add encrypted vector retrieval, evaluation and user-approved learning sources.

### 3. Avatar and voice
- [ ] Finish and validate a proper skinned character rig with facial blendshapes/visemes, clothing variants and stable identity.
- [ ] Test idle, speaking, happy and playful animations in the floating overlay and full-screen preview.
- [ ] Verify Russian TTS voice, offline speech recognition, interruption and animation synchronization on-device.
- [ ] Profile GPU frame time, memory, battery and thermal behavior on RMX5566RU.

### 4. Personal and game modules
- [ ] Device-test the optional ROLE_DIALER/InCallService path and 10-second auto-answer on RMX5566RU; it must remain disabled unless the owner explicitly changes the default phone app and enables the setting.
- [ ] Complete calendar/reminder adapters, contact workflows and owner-visible data controls.
- [ ] Complete Yandex and VK OAuth/settings flows and official API integration.
- [ ] Pair Android Game Intelligence to Minecraft through an authenticated owner-controlled local bridge and test world.
- [ ] Complete watch, earbuds, car and multi-device pairing with least privilege and disconnect handling.

### 5. Security and release
- [ ] Run dependency/SBOM scanning, static analysis, fuzzing and penetration testing.
- [ ] Publish privacy policy, data-safety declarations, permission explanations and security documentation.
- [ ] Run full AOSP build, device instrumentation, OTA/rollback, recovery and performance tests.
- [ ] Never flash firmware until all device and recovery gates are verified.

## Completion rule

A requirement is marked complete only after its implementation is integrated into the MANA OS product, automated tests pass, and device-dependent behavior is verified on the target hardware. A source file, model preview, adapter test, Gradle compile, Minecraft pack artifact or module descriptor alone does not satisfy that rule.

## MANA Engine goal execution core — feature branch

- Added `ManaEngineExecutionCore` and typed planning/action/report contracts under `os/core`.
- The planner receives only registered Hydra capability IDs; unregistered tool requests are rejected before execution.
- Plans are limited to 64 actions, dependencies are topologically ordered, missing/cyclic dependencies are rejected, and failed/denied prerequisites skip dependent actions.
- Every action is still authorized by `ManaSecurityService` through Hydra. High-impact steps can require a fresh owner approval; the default approval port denies.
- Added tests for dependency order, unknown tools/dependencies, denied owner approval, Hydra grants, denied dependency handling, cycles, owner identity, sensitivity, high-impact action defaults and runtime integration.
- The planner contract is model-independent and asynchronous: a local model or Hermes-compatible planner can propose a typed plan without blocking the host thread, but neither gains execution authority.
- `ManaEngineRuntime.executeGoal` now routes a ready Engine through this planner and Hydra executor. A host-supplied principal is preserved; plans cannot impersonate another principal or downgrade request sensitivity.
- Hydra tool metadata can require owner approval. EXECUTE, DELETE, SHARE and NETWORK actions require fresh approval by default; host tools can also mark other high-impact actions.
- Android UI/Binder wiring to an actual model-backed planner is still pending. CI must complete before calling this latest increment verified.

## MANA Engine resource governor — feature branch

- Added a device-neutral resource governor with explicit model weight residency, per-token cache estimates, context/output limits, CPU thread budgets, accelerator declarations, thermal severity, battery mode and snapshot freshness.
- The Android/OEM adapter must supply a fresh snapshot and advertise only tested accelerators; the core never assumes GPU/NPU availability from a chipset name. Unsupported or thermally unavailable accelerators fall back to CPU.
- Critical thermal states and insufficient memory deny inference; background inference is paused under low battery or severe thermal load. Interactive work can continue with a reduced budget where policy permits.
- ManaEngineRuntime.evaluateResources exposes the configured governor only after Engine startup. ManaLlamaCppConnector can also consume a model-specific resource profile, re-evaluate the live budget per request, load the GGUF runtime with the chosen context/thread budget, cap output tokens, and reload the model if the budget changes.
- Tests cover budget sizing, memory pressure, loaded-model accounting, stale telemetry, battery, thermal limits, CPU fallback, overflow, runtime wiring and enforcement in the llama.cpp adapter.
- This is resource budgeting, not overclocking or an assertion that an unverified NPU/GPU runtime exists.

## MANA local model task planner — feature branch

- Added a Gson-backed strict JSON planner adapter to the project-owned MANA Engine.
- The default ManaEngineRuntime.executeGoal(request) path now uses this planner with allowCloud=false; it rejects a result that is not explicitly marked local.
- The model can propose only typed action IDs, registered tool IDs, bounded input strings and dependencies. It cannot provide caller identity, change request sensitivity, declare arbitrary shell/code execution, or invent capabilities.
- The adapter checks schema version, exact root fields, action field names, action count, tool registration, JSON types, dependency limits and prompt/response sizes before returning a plan.
- The plan is still independently revalidated and executed by MANA Engine through Shogun/Hydra; model output never directly invokes a tool.
- Dedicated tests cover local-only routing, trusted identity/sensitivity, unknown capabilities, malformed/expanded schemas, prompt limits and action limits.

## Local model backend neutrality — feature branch

- The provider router now classifies local model adapters by the reserved local connector namespace instead of hard-coding llama.cpp as the only local option.
- Sensitive and cloud-disabled requests can use any enabled local model adapter that is authorized and explicitly supports the requested sensitivity.
- When a local provider fails, the reasoning adapter can fall back to another authorized local model. It never uses a cloud provider for a request with allowCloud=false.
- This keeps model weights such as Gemma, Qwen or another compatible model as interchangeable local options; none of them is the MANA Engine.

## Android local inference integration — feature branch

- The Android composition root supplies live memory, battery, charging, CPU-core and thermal telemetry through ManaAndroidResourceSnapshotProvider. Unknown thermal telemetry is conservatively classified; only CPU is advertised until an accelerator backend is actually tested.
- MANA's local inference API now supports a composite backend: GGUF is loaded through the project-owned ManaLlamaCppConnector and JNI llama.cpp runtime; existing `.litertlm` weights remain an optional LiteRT-LM backend. Only one model backend remains loaded at a time.
- Owner-initiated model import accepts GGUF after magic/header verification and records SHA-256 metadata locally. `.litertlm` imports continue to require the exact verified Gemma artifact hash. The active model choice is restored when the engine service restarts.
- GGUF native model loading is performed before the runtime reports ready. ResourceGovernor applies a memory/context/output/thread budget before inference and re-evaluates it on each request.
- JNI cancellation uses per-request IDs so a late cancellation cannot cancel a later request. The native decoder bounds output to the context remaining after prompt tokenization.
- The Android status screen now shows live memory, CPU, battery, thermal state and explicitly marks unverified GPU/NPU accelerators as unavailable.
- Android CMake packaging and the updated JNI request/cancellation ABI are under CI. No target-phone runtime measurement or final RMX5566RU OTA is claimed until tests and on-device validation complete.


## MANA autonomous evolution supervisor — stacked feature branch

- Added a project-owned evolution lifecycle that separates model-generated proposals from device-specific patch/build/slot operations.
- The pipeline can create a patch, build it, verify it, stage it into an inactive slot, activate it, and perform a post-activation health check.
- Low-risk Engine changes may auto-activate only after a non-empty successful verification report. App-code and system-image changes require an explicit approval adapter.
- Failed verification never reaches staging. Failed activation or post-activation health checks trigger rollback, and rollback failure is reported distinctly rather than presented as success.
- The core does not execute generated shell text or assume Android OTA privileges. A platform adapter must implement real isolated builds, A/B staging, signature verification, health checks and rollback.
- Five JVM tests cover low-risk evolution, system-image approval, failed verification, health-check rollback and rollback failure.
- This is the lifecycle/control-plane foundation; it is not yet a working self-modifying ROM builder or a verified RMX5566RU OTA installer.


## MANA capability catalog — stacked feature branch

- Added a typed capability description contract for Hydra tools: domain, summary, risk class, platform requirements and offline availability.
- Added a catalog projection sourced only from tools actually registered in Hydra. Undescribed tools are omitted rather than guessed, and output is sorted deterministically.
- Metadata is descriptive only: registering or cataloguing a capability does not grant Android permissions, Binder access, or a MANA security grant.
- Added JVM tests for explicit metadata, omission of undescribed tools, deterministic ordering and empty catalog behavior.
- Android adapters still need to register concrete capabilities with accurate Android permission/service requirements; no device access is claimed by this core-only increment.


## Local-first operating principle — MANA Engine

- MANA's own local inference is the default route even when optional cloud connectors are configured and authorized.
- Cloud providers are considered only when the caller explicitly selects a provider, or when no eligible local model is available and the request explicitly permits cloud use.
- Sensitive requests remain local-only. The local task planner continues to reject any response marked as remote.
- The router can operate with only registered local connectors; internet connectivity, API keys, IP addresses and external agent services are not prerequisites for the local reasoning path.
- Added tests proving local wins over a cheaper cloud provider by default, cloud is used only when explicitly selected, and the router can be constrained to local candidates.
- Optional connectors remain extensions for specific integrations, not the MANA Engine, not the default brain, and not a dependency for booting or operating the local core.


## Offline local-model inventory and startup failover

- Added a deterministic model inventory for the app-private `files/mana-models` directory. It accepts GGUF and LiteRT-LM files, prioritizes the owner's selected model, then a publisher-verified catalog artifact, then sorted local fallbacks.
- Rejects empty files, unsupported extensions, path traversal and unverified files outside the private model directory.
- Engine startup now tries installed local candidates in order. If a model fails to initialize, it attempts the next installed local model without requiring network access or cloud credentials.
- On successful load, the active marker stores only the model filename in private storage.
- Added JVM tests for selection order, deterministic fallback, empty files, unsupported formats and path validation.
- This inventory does not download models automatically or imply that a model is present; a usable model must first be installed/imported locally.


## Encrypted local-data recovery checkpoint

- The encrypted diary-format store maintains an adjacent previous snapshot, refreshed atomically only after the current file authenticates successfully.
- Reads fall back to the last authenticated snapshot when the current encrypted file is truncated, modified or fails AES-GCM/schema validation. The damaged primary is not overwritten during recovery.
- A corrupt primary never replaces a known-good previous snapshot during a subsequent write; once a new valid primary is written, the backup can be refreshed on the next successful update.
- Memory, diary and other domains sharing this encrypted file format inherit the same recovery behavior.
- Added a corruption test that tampers with the newest encrypted snapshot and verifies recovery of the previous authenticated state.
- This is single-generation local recovery, not a substitute for an off-device backup or a guarantee against loss of both copies.


## Persistent MANA Engine service recovery — feature branch

- Added an Android WorkManager recovery worker for service initialization failures. Retry state is persisted in app-private preferences and survives ordinary process death/reboot scheduling.
- Retries use the existing bounded exponential-backoff policy (five attempts, capped delay, jitter); a stable READY health window resets the budget. Exhaustion leaves MANA in a safe degraded state instead of looping forever.
- The recovery worker posts an actionable notification rather than starting a foreground service from the background (restricted on Android 12+). Tapping opens the visible app, which uses its normal foreground-service startup path; it does not create a second Engine or execute model-generated commands.
- The service schedules recovery after initialization exceptions and after failing its startup health window. Android force-stop, OEM battery policy and foreground-service eligibility can still defer or block recovery.
- This is app-process resilience, not privileged system-daemon supervision or a verified device-level watchdog. Reboot/Android 16 behavior and WorkManager execution still require instrumentation and target-device tests.


## Offline model capability inventory correction

- First-boot inventory now detects all readable, non-empty local `.gguf` and `.litertlm` files in the private model directory rather than checking for one hard-coded LiteRT-LM filename.
- It records format availability and confirms the selected-model marker only when it matches an installed local model.
- Inventory remains offline and observational; it does not download, execute or silently select unverified files.
