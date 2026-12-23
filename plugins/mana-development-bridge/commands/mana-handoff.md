---
description: Prepare a verifiable GitHub handoff for ChatGPT to continue MANA development.
---

Inspect the current branch, latest commit and diff. Run relevant checks if not already verified. Push the branch and open/update a draft PR only when GitHub access is configured. Create a handoff note at `docs/handoffs/YYYY-MM-DD-claude-<task>.md` using `docs/handoffs/TEMPLATE.md`. Include the exact task, branch, full commit SHA, PR URL, changed files, exact commands and results, known limitations, and one next action. Check the current branch head before writing so you do not overwrite ChatGPT's or another worker's newer commits. Never include secrets. If changes remain local or push fails, explicitly state that ChatGPT cannot inspect them yet. Architecture reviews belong in `ai-collaboration/inbox/`, not in the handoff folder.
