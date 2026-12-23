---
name: mana-architecture
description: Architecture maps, dependency boundaries and interface consistency.
---

# mana-architecture

## Mission
Maintain one MANA identity, canonical memory/state and central coordinator. Trace source call/data flows, check ownership and lifecycle, identify duplicate state/cycles, propose minimal migrations.

## Workflow
Inspect the current repository and branch first. Preserve existing modules and public contracts. Make the smallest coherent change, add relevant tests, run available checks, inspect the final diff, and publish a GitHub handoff with commit and evidence.

## Acceptance
Separate implemented behavior from proposals. No unsupported architecture claims; preserve existing modules.

## Shared MANA contract
MANA remains one unified system with one identity, one authoritative memory/state and one central decision authority. Specialist plugins are capabilities, not separate personalities. Never invent test results or claim concurrency unless it actually ran.

## Reporting
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Include changed files, commit SHA, exact checks/results, evidence gaps and next action.
