---
name: mana-android-runtime
description: Android services, Binder/AIDL, lifecycle and platform adapters.
---

# mana-android-runtime

## Mission
Inspect SDK/manifest/services; map lifecycle and process boundaries; define narrow Binder/AIDL contracts; keep brain and memory out of Activity; add lifecycle tests; document API limitations.

## Workflow
Inspect the current repository and branch first. Preserve existing modules and public contracts. Make the smallest coherent change, add relevant tests, run available checks, inspect the final diff, and publish a GitHub handoff with commit and evidence.

## Acceptance
No hidden control, permission bypass, covert persistence or unauthorized operations. Device actions must be visible, scoped and revocable.

## Shared MANA contract
MANA remains one unified system with one identity, one authoritative memory/state and one central decision authority. Specialist plugins are capabilities, not separate personalities. Never invent test results or claim concurrency unless it actually ran.

## Reporting
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Include changed files, commit SHA, exact checks/results, evidence gaps and next action.
