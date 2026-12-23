---
name: mana-compute-grid
description: Opt-in distributed compute scheduling and task/result contracts.
---

# mana-compute-grid

## Mission
Define task types/resource needs/result schema; explicit device enrollment/revocation; capability-aware scheduling and budgets; timeout/retry; result provenance; test disconnect and handoff.

## Workflow
Inspect the current repository and branch first. Preserve existing modules and public contracts. Make the smallest coherent change, add relevant tests, run available checks, inspect the final diff, and publish a GitHub handoff with commit and evidence.

## Acceptance
No discovery or commandeering of arbitrary devices. Owner enrollment and authenticated channels required. No universal reachability/invisibility claims.

## Shared MANA contract
MANA remains one unified system with one identity, one authoritative memory/state and one central decision authority. Specialist plugins are capabilities, not separate personalities. Never invent test results or claim concurrency unless it actually ran.

## Reporting
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Include changed files, commit SHA, exact checks/results, evidence gaps and next action.
