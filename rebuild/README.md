# MANA Genesis — clean rebuild

This directory is the isolated clean rebuild of MANA. The previous implementation is a reference for product requirements, visual direction and feature ideas only. Its application code, model runtime, Brain, installer and service architecture are not copied into this project.

## Product decision: independent MANA intelligence

MANA will not depend on Gemma, LiteRT-LM, or another pre-trained third-party language model as its required intelligence foundation. The target is an independently designed MANA intelligence stack, including its own model architecture, tokenizer, training pipeline, inference runtime, memory and orchestration.

This is a research and engineering programme, not a claim that a capable foundation model already exists. The first milestones are a deterministic software core and a small trainable experimental model. Natural-language capability must be measured and improved through documented datasets, training runs and evaluations. No screen, placeholder or rule-based response may be labelled as a trained general-purpose AI.

## Target device and boundary

- Primary device: realme RMX5566 / RMX5566RU (RE645F), Android 16, arm64.
- Android application first. A flashable firmware/ROM is a separate future track requiring verified device-specific sources, signing and recovery.
- On-device execution must be resource-aware, interruptible and honest about model capability. Training a large foundation model on this phone is not assumed to be feasible; model research/training may require external compute, while inference and supported learning features should run locally where practical.
- Network access is optional. No external AI provider or model is silently enabled. Any optional connector requires explicit user consent and user-supplied credentials stored securely on-device.

## Architecture

See [MANA independent intelligence architecture](docs/MANA_INDEPENDENT_INTELLIGENCE_ARCHITECTURE_RU.md) for the module boundaries, model lifecycle, training plan, Android integration and acceptance gates.

Core subsystems:
- MANA Intelligence Core: request routing, task state and capability policy.
- MANA Model Lab: model specification, tokenizer, datasets, training, checkpoints and evaluation.
- MANA Runtime: independent tensor execution and inference scheduling; no dependency on LiteRT-LM.
- MANA Language: tokenization, text encoding/decoding and generation.
- MANA Reasoning and Planner: explicit reasoning/task workflows with bounded tools and user approval gates.
- MANA Memory: encrypted local storage, retrieval, retention, export and restore.
- MANA Perception: separately developed speech and image pipelines.
- MANA Android Host: lifecycle-safe UI, services, Binder boundary, permissions, diagnostics and recovery.
- Product modules: avatar, voice, diary, Life Manager, Smart Receptionist, Contact Intelligence, ChatHub, Game Intelligence, Connect, Yandex/VK and settings.

## Rebuild sequence

1. Stable Android shell: launch, navigation, lifecycle, diagnostics, non-blocking startup and cancellation.
2. Core contracts: module registry, typed state machines, permission gates, structured logs and failure isolation.
3. Independent runtime prototype: tensor types, operators, model graph format, CPU backend, deterministic tests and memory limits.
4. MANA Model Lab: tokenizer specification, small model architecture, reproducible training pipeline, dataset provenance, checkpoints and evaluation suite.
5. First local model: train a deliberately small experimental model; measure quality, latency, RAM and battery on target hardware. Do not claim general intelligence.
6. Brain and memory: orchestration, encrypted memory, migrations, export/restore and retention rules.
7. Product modules: implement each module against stable contracts with tests and explicit unavailable states.
8. Recovery and updates: signed manifests, staged updates, verified backups, rollback and approval for consequential changes.
9. Device validation: unit, integration and instrumentation tests plus real-device validation on RMX5566.

## Non-negotiable release gates

- No blocking network, model loading, large disk I/O or synchronous Binder calls on the Android main thread.
- Cancellation, missing files, denied permissions, service failure and low memory must not freeze the app.
- A model is READY only after a real local inference test and recorded evaluation result.
- Every feature needs an implementation, a failure state, tests and device verification.
- Training data must have documented origin and usage rights. No private user data is used for training without explicit consent.
- No self-modification, external sharing, installation or consequential action without the configured approval policy.
- The previous APK is not an update base for this clean rebuild.
