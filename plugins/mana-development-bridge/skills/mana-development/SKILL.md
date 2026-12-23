---
name: mana-development
description: Use when working on the MANA Genesis repository, implementing modules, integrating existing projects, reviewing changes, or coordinating development with ChatGPT through GitHub.
---

# MANA Development Bridge

## Mission
Help implement MANA in the existing repository. Prefer working code and verified integration over plans or documentation-only claims. Reuse compatible existing components; do not restart the project or create a parallel product.

## Source of truth
1. Inspect the current repository and active branch before editing.
2. Read the root README and the relevant architecture/status documents that actually exist.
3. Treat current source code and tests as evidence; treat plans as requirements, not proof of implementation.
4. Preserve existing modules and user-facing experience unless the task explicitly changes them.
5. If an expected file is missing, report that exact fact; do not invent its contents.

## MANA identity and architecture
MANA is one unified digital system with one canonical identity, personality, memory and authoritative state. Android, Windows, Linux, servers and other devices are execution environments, not separate MANA personalities. ChatGPT and Claude Code are engineering interfaces/workers, not additional MANA instances. Avoid duplicate brains, competing identity stores, or disconnected user-facing apps.

Keep boundaries clear:
- MANA Identity: stable identity and character.
- MANA Brain: reasoning, planning and decision routing.
- Memory/Diary: durable, versioned autobiographical state and event history.
- Learning: measured capability improvement, not merely saving notes.
- Model Orchestrator: optional external/local models as resources; MANA remains the decision authority.
- Runtime/Engine: lifecycle, services, task execution and platform adapters.
- Device Fabric/Compute Grid: opt-in, authenticated, capability-aware device and compute integration.
- Network Layer ("Internet hair network"): a unified transport abstraction over supported networks; do not claim physical-network invisibility or universal connectivity.
- Recovery: checkpoints, integrity checks, rollback and tested restore paths.

The current repository README describes an Android app and launcher release track. Do not silently reinterpret that deliverable as a completed distributed platform or flashable OS/ROM. Keep future distributed-system goals architecturally represented without falsely marking them implemented.

## Development workflow
For each task:
1. State the exact objective and acceptance criteria.
2. Inspect relevant files, history, tests and build configuration.
3. Identify existing reusable code and dependencies before adding new ones.
4. Make the smallest coherent change; avoid broad rewrites.
5. Keep changes in the assigned branch. Do not push directly to main.
6. Add or update tests for behavior changed.
7. Run the narrowest relevant tests, then broader build/checks when practical.
8. Inspect the final diff for unrelated changes, regressions, secrets and generated artifacts.
9. Commit with a descriptive message and summarize files changed, checks run, results and remaining blockers.

## ChatGPT ↔ Claude Code handoff
Follow `docs/CHATGPT_CLAUDE_BRIDGE_RU.md` and use `docs/handoffs/TEMPLATE.md`.
- GitHub branches, commits, PRs and handoff notes are the shared asynchronous exchange. Do not claim a live private ChatGPT↔Claude channel exists.
- Fetch the current branch head before writing. Never overwrite another agent's newer commit.
- Use separate branches or disjoint file scopes for concurrent work; serialize overlapping edits.
- After a coherent unit of work, push the branch, open/update a draft PR, and write `docs/handoffs/YYYY-MM-DD-claude-<task>.md` with full commit SHA, changed files, exact tests/results, blockers and next action.
- Do not claim ChatGPT can see local, unpushed Claude Code work.
- Put architecture reviews and cross-agent review findings in `ai-collaboration/inbox/` as required by `CLAUDE.md`; use handoff notes only for completed work transfer.
- Receiving agents must inspect the diff and independently verify relevant claims.

## Status vocabulary
Use only these labels:
- READY: implemented and verified by a relevant check.
- PARTIAL: some implementation exists, with explicit missing pieces.
- PLANNED: specified but not implemented.
- FAILED: attempted and verification failed.
- UNKNOWN: evidence is insufficient.

A successful compile does not prove runtime behavior. A created service does not prove it starts. A model adapter does not prove the model loads. A documented migration does not prove state migration works. A plugin saved in an account does not prove it is installed and available in a client.

## Quality and safety
- Never claim a build, test, deployment, integration or device action succeeded without tool output proving it.
- Do not expose credentials, API keys, tokens, private keys or personal data in source, logs or handoff notes. Use environment variables or secret stores.
- Do not add hidden persistence, stealth, unauthorized device access, credential collection or covert control.
- Device participation, compute sharing and data transfer must be explicit, revocable and limited to granted capabilities.
- Do not bypass Android permissions, Verified Boot, app sandboxing or platform security controls.
- Preserve backups and rollback paths before consequential changes.
- Avoid operational cybersecurity work; focus on ordinary software engineering, architecture and non-operational security education.
- Check dependency licenses and platform compatibility before adopting third-party repositories.

## Response format
Be concise. Report:
- Status label.
- What changed.
- Exact files/commit/PR.
- Checks actually run and their outcomes.
- Remaining blockers and next action.
