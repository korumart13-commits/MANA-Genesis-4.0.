# ChatGPT–Claude MANA Bridge Implementation Plan

> **For agentic workers:** Implement the scoped tasks below on the existing Claude plugin branch; preserve the ChatGPT private plugin as a separate account artifact.

**Goal:** Give ChatGPT and Claude Code the same MANA engineering contract and a verifiable GitHub handoff path.

**Architecture:** ChatGPT uses a private skill plugin plus its existing authorized GitHub connector. Claude Code uses the repository marketplace plugin. GitHub branches, PRs and handoff notes are the shared asynchronous exchange; no direct model-to-model channel is claimed.

**Tech Stack:** Agent Plugins 1.0, Claude Code marketplace plugin, GitHub branches/PRs, Markdown handoff notes.

**Spec:** `CLAUDE.md`, `README.md`, MANA Development Hub contract.

## Global Constraints
- One MANA identity and canonical state; agents are engineering interfaces, not MANA copies.
- No direct writes to `main`; no merge without owner approval.
- Never claim unrun checks passed or imply a live ChatGPT↔Claude channel exists.
- No secrets in plugin packages, source, commits or handoffs.

## Review Focus
- Stale branch SHA or overlapping agent edits — fetch current SHA before writes.
- Unpushed Claude changes — handoff must state that ChatGPT cannot see them.
- Unverified tests — require exact command and result.
- Conflicting architecture assumptions — refer to current repository specs.
- Plugin saved but not connected — report account artifact creation separately from client installation.

---

### Task 1: Shared handoff contract

**Files:**
- Create: `docs/CHATGPT_CLAUDE_BRIDGE_RU.md`
- Create: `docs/handoffs/TEMPLATE.md`
- Modify: `plugins/mana-development-bridge/skills/mana-development/SKILL.md`
- Modify: `plugins/mana-development-bridge/commands/mana-handoff.md`

**Acceptance:** Both agents use one branch/commit/PR handoff structure and preserve the one-MANA identity. Validate Markdown files and inspect the resulting diff before commit.
