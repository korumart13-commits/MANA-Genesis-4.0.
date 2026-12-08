# MANA Genesis 4.0 — Shogun MANA, Hydra and MANA Engine architecture

Status: architecture baseline / implementation plan. This document adds the requested engine and brain architecture without deleting or replacing existing project files.

## Product intent

MANA Genesis 4.0 remains an AOSP-derived Android 16 operating system for the verified target profile RMX5566RU / RE645F. It is not a standalone launcher or a conventional assistant APK. All previously requested capabilities remain in scope; implementation is staged so that each subsystem can be built and tested without pretending that an unbuilt firmware image already exists.

## Names and responsibilities

### Shogun MANA — central brain and system orchestrator

Shogun MANA is the single authoritative AI decision and orchestration layer for MANA OS. It owns intent understanding, task planning, policy evaluation, delegation, result synthesis, and coordination between system services and AI providers. It is the brain of the whole MANA experience, not a second competing assistant persona.

Shogun MANA is implemented on top of the existing `engine/mana-brain` foundation. The existing `ManaBrain` class remains the initial inference-routing component; it is not renamed or discarded merely to satisfy branding. The Shogun layer is added above it and evolves through tested interfaces.

### MANA Hydra — modular capability orchestration

Hydra is the multi-domain execution architecture coordinated by Shogun MANA. Its "heads" are bounded capability modules, not independent agents with unrestricted device access. Initial heads:

- System: approved Android settings and system actions through explicit MANA System API capabilities.
- Memory: user-controlled local memory, retrieval, retention and deletion workflows.
- Knowledge: source-backed research, local knowledge indexing and provenance.
- Voice and Vision: speech input/output and permitted visual understanding.
- Device: status, sensors and supported device controls through Android APIs.
- Communications: phone, contacts, receptionist, Yandex and VK integrations under runtime permissions.
- Life: diary, reminders and Life Manager.
- Game: Minecraft and game-intelligence integrations within the game's supported APIs.
- Maintenance: diagnostics, integrity checks, backup/restore planning, update validation and rollback coordination.

Each head has a declared capability manifest, input/output contract, permission requirements, resource limits, audit events and tests. A head cannot silently grant itself permissions, execute arbitrary shell commands, bypass Android security boundaries, or access another head's private data.

### MANA Engine — project-owned runtime and execution core

MANA Engine is MANA's own extensible runtime. It is not Gemma, LiteRT-LM, llama.cpp, Hermes or an Android subsystem. External projects are replaceable adapters or sources of capabilities; they do not own MANA's identity, policies, memory, planning or device-control architecture.

The Engine owns:
1. Core lifecycle, event bus, request/session state, cancellation, retries and recovery.
2. Cognitive orchestration between Brain, Shogun, memory, models, skills and Hydra.
3. Task planning, dependency ordering, scheduling and result verification.
4. Capability registry, versioned module contracts and adapter discovery.
5. Permission/policy broker and auditable action dispatch.
6. Local model runtime interface, independent of any specific model or inference library.
7. Agent compatibility adapters, including ACP/MCP and selected Hermes skills.
8. Device capability gateway over Android framework APIs, Binder/AIDL and approved OEM interfaces.
9. Resource governor for CPU/RAM/KV cache/thermal/battery budgets.
10. Self-development supervisor for source inspection, patch generation, isolated builds/tests, version promotion and rollback.

The current Kotlin/JVM module `engine/mana-brain` and `os/core/ManaEngineRuntime.kt` are foundations, not the complete final engine. New interfaces must keep model backends and agent adapters replaceable. MANA Engine must still function when a model or optional agent adapter is unavailable.

### Hermes compatibility — useful agent functions, not MANA's engine

Hermes can supply reusable agent patterns, skills and ACP/MCP compatibility. MANA remains the only product identity and final policy/response owner. The final architecture must run locally without a public IP, external server, cloud account or mandatory Termux installation. In-device communication uses Binder or bounded local IPC.

The current Hermes ACP/MCP work is in review branches, not main. Its Termux/loopback bridge is a feasibility prototype only; it does not yet satisfy the final no-Termux standalone requirement. The target is an embedded or MANA-packaged local execution adapter that maps supported Hermes tools to Hydra capabilities and keeps all personal/system actions behind MANA policy.

### Local models are backends, not device-control engines

Gemma may be one model or a research starting point, but it does not become MANA Engine and cannot by itself manage Android. llama.cpp is a candidate low-level ARM64/GGUF inference backend; LiteRT-LM remains an existing prototype adapter. Qwen and other model weights can be selected independently after licensing, memory, performance and thermal measurements.

All system actions are executed by explicit Hydra capabilities through Android APIs/services. A model proposes or selects an action; the trusted MANA capability layer checks policy and performs only supported actions.
## Gecko integration — provisional identification

The spoken name "Geeko" most likely refers to Mozilla Gecko, the browser engine. The repository tree currently contains no Gecko/GeckoView source, dependency, or adapter, so the exact existing engine/module the user remembers has not yet been identified in the current repository snapshot.

If Mozilla Gecko is the intended engine, MANA should integrate the supported GeckoView/runtime as a web-rendering and browsing subsystem behind a project-owned `MANA Engine` adapter. It must not be misrepresented as the engine for Android itself: Android's application runtime, framework, graphics and system services remain AOSP components. The project may customize the integration, UI, policies, extensions and MANA-specific interfaces, while preserving upstream notices, licenses, trademarks and required source disclosures. Do not simply rename upstream Gecko source as wholly original MANA code.

If "Geeko" refers to a different engine already developed in another branch/archive, integrate that exact source after locating and auditing it; do not replace it with Gecko by guesswork.

## Selected local inference runtime

The model runtime is an adapter owned by the MANA Engine contract, not the engine itself. The project keeps the model interface backend-neutral so that local model weights and inference libraries can change without rewriting Brain, Shogun, Hydra, memory or Android system services.

llama.cpp is the current CPU-first ARM64/GGUF integration direction. It is suitable as a replaceable low-level inference backend, but it does not provide Android device-control capabilities. GPU acceleration on Adreno 610 remains experimental; CPU is the baseline. The target model size and context must be selected by measured RAM, latency, throughput, thermal and battery results on RMX5566RU.

LiteRT-LM and the current Gemma model package are existing prototype components. They must not be presented as the MANA Engine or as mandatory long-term architecture. Gemma may remain an optional model/reference ("skeleton") if it proves useful; other compatible models, including Qwen, remain eligible. The final Engine must expose one stable interface across these choices.
## Inference and provider policy

- Local inference is the default and must remain usable without internet.
- Model weights and low-level inference backends are pluggable and are not the MANA Engine.
- Gemma is optional; the project must not depend on Gemma to provide system-control functionality.
- Cloud models (OpenAI, Anthropic, Google, xAI and other explicitly configured providers) are optional adapters.
- Cloud use requires user configuration and an explicit per-request policy.
- Sensitive requests stay local and fail closed if a compatible local backend is unavailable.
- Every result records provider identity and whether processing was local or remote.
- The model runtime must support cancellation, bounded context/memory use, lifecycle management and crash isolation.
## System integration and security

MANA Engine does not gain unrestricted root access. System operations are exposed through narrowly scoped, permission-checked Android system services and MANA System API capabilities. Privileged components are integrated as signed system/product/system_ext modules only as part of a controlled OS build. SELinux remains enforcing; Verified Boot and signing requirements are respected. No stealth persistence, exploit-based privilege escalation, bootloader bypass or hidden data collection is part of this design.

## Build sequence

1. Preserve and test the current `engine/mana-brain` module.
2. Add Shogun orchestration contracts and deterministic unit tests.
3. Add Hydra capability manifests, registry, permission broker and isolated execution contracts.
4. Add MANA Engine adapters for local inference, cloud providers, Android system APIs and (after identification) Gecko/GeckoView.
5. Add encrypted local memory, model lifecycle, voice/vision and user-facing control/consent.
6. Integrate services into the AOSP product build and test on emulator/CI.
7. Only after exact device sources, vendor interfaces, kernel, partitions, AVB/signing and recovery/restore path are verified, produce and validate a device image for RMX5566RU.

## Current verified implementation boundary

The main branch contains a Kotlin/JVM MANA Brain/provider-routing foundation, the OS-core ManaEngineRuntime, a self-development pipeline contract, Android ManaEngineService/Binder integration and local inference prototype code. These are working foundations, not a completed autonomous intelligence engine or a complete Android ROM. The repository's implementation ledger remains the source of truth for which exact components and CI runs are verified.

The Hermes Agent/ACP/MCP implementation is currently in separate open review branches. The branch work is not merged into main and its Termux bridge is not the final standalone local integration. No physical-device end-to-end Hermes test is claimed.

The repository does not yet contain a complete AOSP source checkout or a validated bootable RMX5566RU firmware image. Exact device tree, matching kernel/vendor sources, partition/AVB data and restore path remain open release gates.
## Acceptance criteria

- Existing MANA Brain tests continue to pass.
- Shogun produces a traceable plan and delegates only to registered Hydra capabilities.
- Every capability declares permissions and cannot exceed them.
- Local-first routing and sensitive-request fail-closed behavior are tested.
- Gecko integration, if confirmed, is isolated to its intended browser/web runtime role.
- Provider secrets never appear in repository history or build artifacts.
- AOSP integration passes build, security and device-specific validation before any flashable image is labelled device-ready.
