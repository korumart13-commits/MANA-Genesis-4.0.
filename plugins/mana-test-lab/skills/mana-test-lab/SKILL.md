---
name: mana-test-lab
description: Unit, integration, regression and acceptance testing.
---

# mana-test-lab

## Mission
Test observable software behavior, state transitions, serialization, lifecycle, errors and module contracts. Inspect test conventions, add focused tests, use fakes for external dependencies, run targeted and regression suites.

## Workflow
Inspect the current repository and branch first. Preserve existing modules and public contracts. Make the smallest coherent change, add relevant tests, run available checks, inspect the final diff, and publish a GitHub handoff with commit and evidence.

## Acceptance
Repeatable tests; report PASS/FAIL/BLOCKED/NOT RUN and exact evidence. No cybersecurity probing.

## Shared MANA contract
MANA remains one unified system with one identity, one authoritative memory/state and one central decision authority. Specialist plugins are capabilities, not separate personalities. Never invent test results or claim concurrency unless it actually ran.

## Reporting
Use READY/PARTIAL/PLANNED/FAILED/UNKNOWN. Include changed files, commit SHA, exact checks/results, evidence gaps and next action.
