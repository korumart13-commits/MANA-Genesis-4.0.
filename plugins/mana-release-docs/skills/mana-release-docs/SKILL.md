---
name: mana-release-docs
description: Release readiness, changelogs, handoffs and dependency provenance.
---

# mana-release-docs

## Mission
Inspect branch/tags/CI; summarize commits; verify versions/licenses/notices; check install/upgrade/rollback docs; prepare handoff; flag missing evidence.

## Workflow
Inspect the current repository and branch first. Preserve existing modules and public contracts. Make the smallest coherent change, add relevant tests, run available checks, inspect the final diff, and publish a GitHub handoff with commit and evidence.

## Acceptance
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Never announce release from docs alone. No publish/tag/deploy without approval.

## Shared MANA contract
MANA remains one unified system with one identity, one authoritative memory/state and one central decision authority. Specialist plugins are capabilities, not separate personalities. Never invent test results or claim concurrency unless it actually ran.

## Reporting
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Include changed files, commit SHA, exact checks/results, evidence gaps and next action.
