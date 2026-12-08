# ADR-001: Model inference backends behind the owned MANA Engine

Status: accepted architecture direction; Android target-device performance and final backend selection pending.  
Date: 2026-12-09

## Decision

MANA Engine is a project-owned runtime and execution architecture. It must not be equated with any single model, model family, inference library or third-party agent.

Separate the responsibilities:

- **MANA Engine** owns lifecycle, scheduling, planning, memory routing, capability discovery, policy enforcement, agent orchestration, device-service adapters, resource governance and self-development.
- **MANA Brain / Shogun** own MANA's single identity, intent understanding, planning decisions and final response.
- **Hydra** executes registered, permission-bounded capabilities.
- **Local inference adapters** execute model weights and return model output. They do not gain device-control authority.
- **Hermes compatibility** exposes reusable agent/skill protocols through MANA adapters; Hermes does not replace MANA's identity, policy, memory or runtime.

The local inference backend is therefore replaceable. The currently selected CPU-first engineering direction is llama.cpp for compatible GGUF models on Android ARM64, subject to target-device validation. The existing LiteRT-LM adapter and Gemma model package are prototypes, not mandatory MANA Engine dependencies. Gemma may be one supported model or research starting point ("skeleton"), but it is not the engine and cannot itself implement complete phone control. Qwen and other licensed, technically compatible models remain eligible.

## Why keep the Engine independent

The model is responsible for inference: interpreting a prompt and producing output. The trusted MANA Engine must decide how to assemble context, which model/runtime to invoke, whether a request may use cloud processing, what capability is available, how to execute it, how to verify the result, and how to recover from failure.

Replacing a model or inference library must not require rewriting:
- MANA identity and persistent memory;
- Shogun task planning and orchestration;
- Hydra capability registry and permission broker;
- Android Binder/AIDL service contracts;
- system services, apps and device integrations;
- self-development workflow, versioning and rollback.

## RMX5566RU local inference policy

The current verified target profile is Qualcomm SM6225 / bengal with Adreno 610, Android 16 and arm64-v8a. The exact application-visible memory budget and sustained thermal envelope remain subject to fresh device measurement.

1. CPU / ARM64 is the required baseline.
2. llama.cpp is a candidate low-level model backend for GGUF weights; keep its JNI/library boundary behind the MANA-owned model interface.
3. Adreno 610 GPU acceleration remains experimental until a real target-device benchmark proves it stable and beneficial.
4. Do not assume Qualcomm QNN/Hexagon NPU availability without exact runtime and hardware evidence.
5. Start with appropriately quantized small models; choose final model size/context only after measuring peak PSS/RSS, tokens per second, first-token latency, thermal throttling, battery draw and long-session stability.
6. Gemma is optional. The model loader must support multiple models and must not hard-code Gemma as the only local option.
7. LiteRT-LM remains only as an existing adapter/prototype while parity and target-device tests are evaluated; no part of MANA's planner, tool control or OS integration may depend on LiteRT-LM.

## Agent execution and Hermes

Hermes Agent is a possible source of reusable agent behaviour, tools and ACP/MCP interoperability. The final MANA integration must be local and must not require a public IP, remote server, cloud account or mandatory Termux installation.

The current Hermes ACP/MCP bridge in separate review branches launches Hermes in a Termux UID and uses authenticated loopback transport. It is an engineering prototype, not proof of a standalone in-process Android runtime. The final route is to package or port the required execution capabilities behind MANA Engine's agent adapter and map system actions to Hydra. Preserve useful Hermes tool/skill behaviour where licensing and Android feasibility allow; do not make a Termux installation a prerequisite for the final MANA installer.

## Backend-neutral interface

The MANA Engine model interface must support:
- model discovery and compatibility metadata;
- local model import/download with size, hash, provenance and license checks;
- bounded context and memory budgets;
- token streaming and UTF-8-safe callbacks;
- request cancellation and timeout;
- model unload/reload and crash isolation;
- modality declarations (text, image, audio, embeddings) only when explicitly supported and tested;
- backend health, performance telemetry and automatic fallback among locally available adapters;
- local-only enforcement for sensitive requests.

Cloud adapters remain optional and require explicit owner configuration and request policy. A sensitive request must not silently fall back to a cloud provider.

## Migration plan

1. Preserve existing MANA Brain and OS-core tests; identify their stable public contracts.
2. Keep the MANA Engine core independent from the local model adapter.
3. Route the current LiteRT-LM prototype and the llama.cpp implementation through the same backend-neutral model contract.
4. Add model metadata, context/resource policy, streaming, cancellation, lifecycle control and crash isolation.
5. Compare available model/backends on the exact RMX5566RU using identical prompt sets and record measured RAM, speed, heat and battery results.
6. Make one backend/model the default only after target-device evidence; keep alternatives optional and removable.
7. Integrate Hermes-compatible agent execution behind the same MANA-owned capability and policy layer, without mandatory external IP/Termux in the final package.

## Acceptance criteria

- The MANA Engine and its tests build independently of Gemma, LiteRT-LM, llama.cpp and Hermes.
- Switching model/backend does not change Hydra contracts, memory schema, Brain identity or Android service interfaces.
- Local CPU inference works on the exact RMX5566RU before it is declared device-ready.
- Streaming, cancellation, resource limits and model unload/reload work without leaks.
- Device-control capabilities are invoked only through registered Hydra/Android service adapters.
- No cloud use occurs unless explicitly enabled for the request.
- Performance claims are based on recorded target-device measurements, not SoC marketing specifications.

## Upstream references

- llama.cpp Android integration guide: https://github.com/ggml-org/llama.cpp/blob/master/docs/android.md
- llama.cpp build guide: https://github.com/ggml-org/llama.cpp/blob/master/docs/build.md
- Android NDK and supported application ABI are governed by the selected Android build configuration and must be validated in CI and on the target device.
