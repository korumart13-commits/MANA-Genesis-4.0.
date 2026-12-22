# MANA Cloud Engineer

A durable, bounded engineering workflow for MANA Genesis 4.0. It supports both a single-agent patch proposal and a hierarchical multi-agent development run.

## Hierarchical development

The `develop_hierarchical` task runs a chief-engineer planner and up to five specialist agents concurrently:

- Android/Kotlin
- backend/services
- UI/accessibility
- tests/regression
- defensive security/reliability
- documentation
- architecture/integration

The planner assigns each selected source file to exactly one specialist. File ownership is disjoint, each specialist receives only its assigned files, and results are gathered in deterministic plan order. A combined patch is checked again by the repository's canonical validator and `git apply --check`.

If a specialist fails, the workflow returns the successful proposals and the failure details; it does not silently pretend the task completed. If the combined patch conflicts, it returns an integration-conflict status and no patch bundle. Specialists may leave an assigned file unchanged, but may not edit files owned by another specialist.

## Systems architect and invention mode\n\nThe `systems` specialist is available for tasks that go beyond conventional apps and operating systems. It designs new computational structures such as custom file formats, domain-specific languages, protocols, virtual environments, engines, data models, and hybrid software systems. A proposal must include:\n\n- a precise specification and the problem the construct solves;\n- a compatibility and hosting plan for Android;\n- a parser, interpreter, runtime, engine, or adapter that makes the construct executable;\n- versioning, validation, security boundaries, test fixtures, and migration/rollback;\n- a clear distinction between a novel design and an established technology being recombined.\n\nAn unfamiliar extension or renamed format is not sufficient. Claims that something has never existed require prior-art research and must remain qualified. Android cannot natively execute arbitrary unknown formats: MANA must provide the runtime or translate them into supported operations.\n\n## Policy profiles

- `balanced` — normal engineering workflow: concise explanations, practical alternatives, and no unnecessary refusals for ordinary development, debugging, authorized testing, and defensive security.
- `strict` — conservative change scope and risk handling.

These are project-level behavior preferences, not a jailbreak or a mechanism to disable provider safeguards, applicable law, or authorization requirements. The system must not implement malware, spyware, credential theft, covert access, unauthorized persistence, or security-control evasion. For blocked methods, it should explain the narrow issue and continue with a safe alternative where possible.

## Validation and safety

- Reads only explicitly selected existing source/documentation files from approved roots.
- Redacts common secret patterns before model submission.
- Enforces path, file-size, patch-size, response-schema, and file-ownership limits.
- Validates proposals with the repository's canonical patch validator and `git apply --check`.
- Never executes model-generated commands or code.
- Never applies patches, commits, pushes, deploys, installs APKs, or flashes firmware.
- Never claims tests/builds ran unless a separate verified CI/build result exists.
- Keeps proposals reviewable and reversible; no files are changed by the workflow itself.

## Tasks

- `propose_patch` — one model proposes a bounded patch for selected files.
- `develop_hierarchical` — planner + parallel specialists + integration validation.
- `validate_patch` — validates a supplied patch without applying it.

## Configuration

Set these environment variables in the cloud runner's secret settings:

- `OPENAI_API_KEY` — API key stored only in the provider's secret manager.
- `OPENAI_MODEL` — model identifier available to that API key.

ChatGPT subscriptions and API billing are separate. Never paste secrets into chat or commit them to Git.

## CI checks

The GitHub Actions workflow compiles the service, runs helper and orchestrator unit tests, and verifies that both workflow tasks import successfully. CI checks do not prove a phone build or device-level readiness.

## Persistent execution status

This repository contains the worker implementation and CI. A durable remote runner is not considered active until it has actually been provisioned, configured with secrets, launched, and its task status verified. Render provisioning previously returned HTTP 402, so no paid Render resource is assumed or automatically retried. Android local-executor integration is intentionally deferred to a later phase.
