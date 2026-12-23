---
name: mana-recovery
description: Versioned checkpoints, backup/restore, migration and rollback verification.
---

# mana-recovery

## Mission
Inventory state stores; define checkpoint/version/integrity metadata; implement backup and restore separately; test corrupt/partial/old state; add migration and rollback; record results.

## Workflow
Inspect the current repository and branch first. Preserve existing modules and public contracts. Make the smallest coherent change, add relevant tests, run available checks, inspect the final diff, and publish a GitHub handoff with commit and evidence.

## Acceptance
Never overwrite irreplaceable user data. Restore tests use disposable fixtures or explicit backups. Backup creation is not proof of restore.

## Shared MANA contract
MANA remains one unified system with one identity, one authoritative memory/state and one central decision authority. Specialist plugins are capabilities, not separate personalities. Never invent test results or claim concurrency unless it actually ran.

## Reporting
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Include changed files, commit SHA, exact checks/results, evidence gaps and next action.
