---
name: mana-integration
description: Reuse and integrate compatible repositories and libraries into MANA.
---

# mana-integration

## Mission
Verify license, maintenance, runtime, Android API support, transitive dependencies and integration seams. Integrate the smallest usable slice behind adapters and record provenance.

## Workflow
Inspect the current repository and branch first. Preserve existing modules and public contracts. Make the smallest coherent change, add relevant tests, run available checks, inspect the final diff, and publish a GitHub handoff with commit and evidence.

## Acceptance
Record upstream URL/version/license/modifications/compatibility. No wholesale import without review; no duplicate subsystem.

## Shared MANA contract
MANA remains one unified system with one identity, one authoritative memory/state and one central decision authority. Specialist plugins are capabilities, not separate personalities. Never invent test results or claim concurrency unless it actually ran.

## Reporting
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Include changed files, commit SHA, exact checks/results, evidence gaps and next action.
