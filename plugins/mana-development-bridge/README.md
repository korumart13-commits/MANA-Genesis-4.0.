# MANA Development Bridge for Claude

This plugin gives Claude the MANA project contract, scoped development commands and a GitHub handoff workflow. It coordinates with the private ChatGPT **MANA Development Bridge** plugin through the same repository. It does not create a live private channel between ChatGPT and Claude; GitHub branches, commits, pull requests and handoff notes are the shared asynchronous exchange.

The cross-agent contract is documented in [docs/CHATGPT_CLAUDE_BRIDGE_RU.md](../../docs/CHATGPT_CLAUDE_BRIDGE_RU.md), with a reusable handoff template at [docs/handoffs/TEMPLATE.md](../../docs/handoffs/TEMPLATE.md).

## Use in Claude chat, Desktop or Cowork

Upload the standalone plugin ZIP through **Customize → Plugins → Add → Upload plugin**, then enable MANA Development Bridge. The bundled skill is available in chat and Cowork. Connect GitHub separately in Claude if repository access is needed.

## Install from a GitHub marketplace in Claude Code

This PR is still a draft, so pin the marketplace to its review branch until it is merged:

```text
/plugin marketplace add korumart13-commits/MANA-Genesis-4.0.#claude-code/mana-hierarchical-tool-suite
/plugin install mana-development-bridge@mana-tools
```

Equivalent terminal commands:

```bash
claude plugin marketplace add korumart13-commits/MANA-Genesis-4.0.#claude-code/mana-hierarchical-tool-suite
claude plugin install mana-development-bridge@mana-tools
```

After installation, verify `/plugin`, the `mana-development` skill and `/mana-status`, `/mana-task`, `/mana-handoff`. Review the plugin source before enabling it.
