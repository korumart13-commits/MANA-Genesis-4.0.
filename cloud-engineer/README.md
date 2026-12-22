# MANA Cloud Engineer (Render Workflows)

A durable cloud task runner for bounded MANA source-change proposals.

## What it does

- Runs independently of the phone and ChatGPT app session after a task is started.
- Reads only explicitly selected, existing MANA source/documentation files.
- Redacts common secret patterns before sending selected source to the configured model.
- Uses the OpenAI Responses API to propose a unified diff.
- Runs the repository's existing fail-closed patch validator and `git apply --check`.
- Returns a reviewable patch, changed paths, test plan and risk notes as durable workflow output.

## What it deliberately does not do

- Does not write to `main`, push commits, open PRs, publish releases, deploy production, install APKs or flash firmware.
- Does not execute model-generated shell commands or arbitrary code.
- Does not claim that tests passed; the current workflow validates patch policy and applicability only.
- Does not bypass OpenAI safety controls. If a requested implementation is unavailable, the agent must find a safe alternative or report the exact blocker.

## Configuration

Set these secrets/environment variables in the Render Workflow service:

- `OPENAI_API_KEY`: an OpenAI API key stored only in Render's environment settings.
- `OPENAI_MODEL`: an API model name available to that API key.

ChatGPT subscriptions and OpenAI API billing are separate. No key is bundled in this repository. Do not paste secrets into GitHub or this chat.

## Local validation

Install Python 3.11+ and the Render SDK, then run:

```bash
python -m pip install -r requirements.txt
render workflows dev -- python main.py
```

In another terminal, list registered tasks:

```bash
render workflows tasks list --local
```

## Deploy

The repository branch must be pushed first. Create a Render Workflow with:
- Runtime: Python
- Root directory: `cloud-engineer`
- Build command: `pip install -r requirements.txt`
- Start command: `python main.py`
- Region: Frankfurt

Do not start a task until the API key and model are configured. Workflow task compute is billed by actual CPU/RAM use; state retention and outbound bandwidth may also be billed. The default Flex plan is usage-based, not free.
