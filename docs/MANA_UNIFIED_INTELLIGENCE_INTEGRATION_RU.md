# MANA unified intelligence integration — Kiora base

Date: 2026-12-18

## Decision

Add Kiora as a pinned source dependency candidate for the single MANA Android application. Kiora is an Apache-2.0 Kotlin/JVM agent framework with Android adapters and documented LiteRT-LM and MNN model adapters. Its core exposes an agent runtime, model port, tools, session persistence, optional A2A collaboration, speech, OCR and embeddings. This makes it a closer technical base for MANA's local-first agent runtime than an API-only agent shell.

Upstream: https://github.com/qhvssonic/kiora
Pinned upstream commit: 4ebff1de3acddac42b50705a60ee146e43dc83ea
License: Apache-2.0 (verify each optional model/native artifact separately).

## Integration target: one MANA app, one identity

Kiora is a runtime component, not a second user-facing app. Do not ship its demo UI or create a separate Kiora application. MANA remains the only product identity and launcher entry point.

- MANA Brain: sole personality, system prompt, conversation policy and intent interpretation.
- Kiora AgentRuntime: execution loop, typed tool dispatch, session state and model adapter boundary.
- MANA Memory: canonical persistent memory and summaries; Kiora session storage is execution history, not a competing personality memory.
- Shogun: task decomposition and routing between specialist cores.
- Hydra: specialist workers (research, device capability adapter, coding, files, voice/perception); all report to the same Brain and memory.
- Local inference: LiteRT-LM first where device/model compatibility is proven; MNN as an optional backend. Model weights are packaged only after size, license, RAM and thermal checks. Cloud providers remain optional.
- Voice: connect existing MANA Voice/STT/TTS modules through adapters; never fork a second assistant identity.
- Android capabilities: expose through typed host adapters and actual Android permissions. Do not assume shell execution is confined merely because a working directory is supplied.

## MANA modules to preserve and connect

Diary; Memory; Life Studio; Connect; Voice; Avatar; Installer; ChatHub; Game Intelligence; System UI; Settings; Control Center; Smart Receptionist; Contact Intelligence; Life Manager; Update; Recovery; Yandex/VK and Google connectors; Pegasus/Mana Keyboard; Engineering Lab; wearables/earbuds/vehicle integrations; later the generated-world game room.

These remain modules of the same application and shared identity. Modules not yet implemented must be marked pending, not represented as working.

## First integration sequence

1. Build and test the pinned Kiora core and Android demo independently; record exact Gradle/JDK/SDK requirements.
2. Map Kiora ModelPort, AgentTool, SessionStore and ToolAuthorizer to existing MANA Brain, tool registry and memory interfaces. Do not create a second Brain or memory store.
3. Add a MANA-owned model selector: local model first; optional cloud connectors only when configured.
4. Wire one vertical slice end-to-end: user task → MANA Brain → Shogun routing → Kiora runtime/tool → result verification → shared MANA memory → response.
5. Add specialist cores incrementally, reusing existing MANA source and preserving legacy files.
6. Connect voice and avatar to the same session and identity.
7. Produce a single signed/debug APK and validate install, cold start, foreground runtime, offline inference and memory persistence on RMX5566RU.

## Important upstream limitations

Kiora is an agent framework, not a human-equivalent mind. The upstream README describes some capabilities as experimental, requires separate model weights/native artifacts, and states local model setup is needed for offline tasks. Its local validation is not proof of compatibility with the MANA target phone. The shell adapter is not automatically sandboxed. The pinned source must be inspected and tested before any module is enabled.

PalmClaw remains a useful comparison for mobile sessions, skills, channels, memory and always-on runtime, but it expects a configured LLM API and is AGPL-3.0 by default. It is not selected as the core dependency at this stage.

## Autonomy definition

The agent loop should autonomously plan, call tools, inspect outcomes, retry/replan, persist progress and complete tasks without a per-step confirmation loop inside its isolated MANA workspace. Android system permissions and protected external effects remain governed by Android and explicit platform grants; do not claim silent post-install activation is available.

## Status

- Kiora pinned as source dependency: added in this commit.
- Runtime integrated into MANA: not yet.
- Local inference on RMX5566RU: not yet device-verified.
- Single APK with all modules: not yet built or verified.
