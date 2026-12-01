# MANA Genesis — clean rebuild

This directory is a new, isolated Android application project. It does not import
or depend on the previous launcher, MainActivity, Brain, Binder, installer, or
model-setup code. The previous implementation remains untouched for reference.

## First engineering rule

The application must remain responsive if a model is missing, a setup flow is
cancelled, a service is unavailable, or a permission is denied. Startup must not
perform network I/O, model loading, blocking disk work, or synchronous Binder
calls on the main thread.

## Target

- Device: realme RMX5566 / RMX5566RU (RE645F), Android 16, arm64.
- Android app first; a flashable MANA OS firmware is a separate future track
  requiring verified device-specific kernel/vendor/device-tree and recovery.
- Local inference target: Gemma 4 E2B through LiteRT-LM. Model weights are a
  separate artifact; the app must discover/import/download them, verify exact
  size and SHA-256, and test a local response before reporting READY.
- No cloud provider is enabled by default. User-supplied credentials stay on
  device and each provider route requires explicit consent.

## Rebuild sequence

1. **Stable shell:** launch, navigation, lifecycle, error boundary, diagnostics.
2. **Core contracts:** typed module registry, state machine, permission gates,
   structured logs, crash-safe startup and cancellation.
3. **MANA Engine:** isolated service, Binder contract, health checks and timeout.
4. **Gemma:** model discovery/import, hash verification, LiteRT-LM load test,
   local-only inference smoke test.
5. **Brain and memory:** one Brain/router, encrypted local memory, migrations,
   export/restore and retention rules.
6. **Product modules:** avatar, voice, diary, Life Manager, Smart Receptionist,
   Contact Intelligence, Game Intelligence, Connect, Yandex/VK and settings.
7. **Recovery and updates:** signed manifests, staged updates, verified backups,
   rollback and explicit approval for consequential changes.
8. **Device validation:** unit tests, Android instrumentation tests and a
   real-device test matrix on the target RMX5566.

## Release gate

A feature is not READY because its screen exists or a library is packaged.
Each feature needs an implementation, a failure state, tests, and device
verification. Gemma is READY only after a real on-device local response.
The previous APK is not an update base for this application.
