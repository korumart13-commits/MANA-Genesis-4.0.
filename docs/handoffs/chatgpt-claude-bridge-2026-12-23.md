# ChatGPT ↔ Claude handoff — 2026-12-23

## Objective
Coordinate ChatGPT and Claude Code on the same MANA Genesis 4.0 project without creating duplicate MANA identities or allowing concurrent edits to the same files.

## Shared source of truth
- Repository: https://github.com/korumart13-commits/MANA-Genesis-4.0.
- Claude Code plugin marketplace: `.claude-plugin/marketplace.json`.
- Claude development bridge: `plugins/mana-development-bridge/`.
- Shared exchange: Git branches, commits, PRs and `docs/handoffs/`.
- MANA remains one canonical identity, memory and authoritative state.

## Current integration state
- ChatGPT private plugin `mana-chatgpt-bridge` was created in ChatGPT Plugin Creator, version 1.0.0.
- Plugin ID: `plugins_6b2ba92a1118819180fbcd6b7663b8fc`.
- Plugin URL: https://chatgpt.com/plugins/plugins_6b2ba92a1118819180fbcd6b7663b8fc
- Creation is verified. User-side installation/enablement and live tool calls are NOT verified.
- Claude Code plugin suite is present in PR #98, branch `claude-code/mana-hierarchical-tool-suite`.
- Claude Code installation/runtime is NOT verified. Do not claim Claude is already connected or running.
- PR #98 remains draft and unmerged.

## Claude Code setup
1. Open Claude Code in a clone of this repository.
2. Add this repository as a plugin marketplace using Claude Code's `/plugin marketplace add` flow.
3. Install `mana-development-bridge` from marketplace `mana-tools`.
4. Reload Claude Code if requested.
5. Run `/mana-status` for a read-only audit.
6. Use `/mana-task` for one assigned implementation and `/mana-handoff` to publish results.

Exact commands may differ by Claude Code version. Follow its interactive prompts and review plugin files before enabling.

## Collaboration contract
- ChatGPT and Claude exchange work only through pushed GitHub artifacts; no direct private model-to-model channel is assumed.
- Never edit the same files concurrently. Assign disjoint file scopes.
- Work on feature branches and draft PRs; never push directly to main.
- Before code: state problem, inspected files, assumptions and acceptance criteria.
- For every task: add tests, run relevant checks, inspect diff, record exact results.
- Handoff must include branch, commit SHA, changed files, test output, limitations and next action.
- Status labels: READY / PARTIAL / PLANNED / FAILED / UNKNOWN.
- No secrets in commits, logs or handoffs.
- Device access, compute sharing and data transfer require explicit consent and must be revocable.
- No stealth, unauthorized access, permission bypass, bootloader bypass or unsafe firmware actions.

## First task for Claude
Perform the independent read-only repository audit already specified in `CLAUDE.md`, especially the APK-vs-ROM scope, current CI state, actual RMX5566RU blockers, model inference proof and missing integration tests. Publish the report under `ai-collaboration/inbox/` on a dedicated branch and open a draft PR. Do not change files assigned to ChatGPT's active PRs.

## ChatGPT continuation
ChatGPT should read this handoff and Claude's next pushed handoff/PR before assigning further work. Review evidence independently; do not treat Claude's claims as verified until logs/tests are inspectable.
