# MANA Development Bridge for Claude Code

This plugin gives Claude Code the MANA project contract, scoped development commands and a GitHub handoff workflow. It coordinates with the private ChatGPT **MANA Development Bridge** plugin through the same repository. It does not create a live private channel between Claude and ChatGPT; GitHub branches, commits, pull requests and handoff notes are the shared asynchronous exchange.

The cross-agent contract is documented in [docs/CHATGPT_CLAUDE_BRIDGE_RU.md](../../docs/CHATGPT_CLAUDE_BRIDGE_RU.md), with a reusable handoff template at [docs/handoffs/TEMPLATE.md](../../docs/handoffs/TEMPLATE.md).

## Install from this repository

In Claude Code, add this repository as a plugin marketplace, then install `mana-development-bridge` from the `mana-tools` marketplace. The marketplace manifest is at `.claude-plugin/marketplace.json`.

Typical Claude Code flow:
1. Open Claude Code in a clone of this repository.
2. Add the GitHub repository and review branch as a marketplace source using Claude Code's `/plugin marketplace add` command. For this draft PR, pin the marketplace source to `#claude-code/mana-hierarchical-tool-suite` until the PR is merged.
3. Install `mana-development-bridge` using `/plugin install`.
4. Restart/reload Claude Code if requested.
5. Try `/mana-status`, then use `/mana-task` for a scoped implementation task and `/mana-handoff` to publish a reviewable handoff.

Exact command syntax and authentication prompts may vary by Claude Code version. Review the plugin files before enabling it.
