# MANA Engine Bridge — Agent protocol v1

The Agent is a capability-limited executor. Brain owns identity, goals, policy, and canonical memory. Agent has no independent personality or canonical long-term memory.

## Pairing and transport

- The user configures the actual base URL and bearer token.
- HTTPS is required for non-loopback hosts. Cleartext HTTP is permitted only for an explicitly configured loopback development endpoint: localhost, 127.0.0.1, or ::1.
- Every request uses Authorization: Bearer token; never log tokens or full authorization headers.
- Redirects are not followed, to avoid forwarding credentials to a different host.
- The Agent verifies the health response's protocol and status before showing CONNECTED.
- A Brain host must implement the endpoints below. Their presence is not implied by this client scaffold.

## Required endpoints

### GET /v1/agent/health

Successful response:

    {"protocol":"mana-agent/1","status":"ok","brain_id":"mana-brain"}

### POST /v1/agent/tasks/claim

Request:

    {"protocol":"mana-agent/1","agent_version":"0.2.0"}

No task:

    {"protocol":"mana-agent/1","task":null}

Task response:

    {
      "protocol":"mana-agent/1",
      "task":{
        "task_id":"opaque-id",
        "issued_at":"RFC3339",
        "expires_at":"RFC3339",
        "goal":"bounded objective",
        "action":"status_report|inspect_ui|tap_text|go_back",
        "target_package":"com.example.app",
        "target_text":"Open library",
        "requires_confirmation":false
      }
    }

### POST /v1/agent/tasks/{task_id}/result

    {
      "protocol":"mana-agent/1",
      "task_id":"opaque-id",
      "status":"completed|blocked|failed|cancelled",
      "summary":"factual result",
      "evidence":[],
      "needs_user_confirmation":false
    }

### POST /v1/agent/observations

Only sent if the user enabled observation sharing or explicitly triggers manual sharing:

    {
      "protocol":"mana-agent/1",
      "kind":"screen_ocr",
      "observed_at":"RFC3339",
      "text":"recognized text, length-limited"
    }

## Task and action policy

- Reject expired tasks, unknown protocols, malformed task IDs, unknown actions, package/action scope mismatches, and actions requiring confirmation.
- status_report is read-only.
- inspect_ui reads only a fresh local OCR/accessibility snapshot. Sending it to Brain requires a separate user opt-in and a task with requires_confirmation=false.
- tap_text and go_back require all of: user-enabled Accessibility, an app package in the local allowlist, the separate automatic-actions switch, and requires_confirmation=false.
- The Agent blocks payment, purchase, send, transfer, publication, subscription and deletion labels, as well as package names associated with banking, wallets, passwords and authenticators.
- No arbitrary shell, downloaded code, coordinate injection, protected-window bypass, spyware, or anti-cheat evasion.
- Fail closed on network, parser, service, and permission errors. Task IDs are idempotency keys; the Brain should not reissue completed tasks.
- Android can defer periodic jobs. The 15-minute JobScheduler interval is a minimum interval, not a promise of exact execution time.

## Current integration boundary

The Android Agent client is implemented in this branch. The existing MANA Brain/Termux Bridge must expose these routes and use the same bearer token before the Agent can report CONNECTED or receive Brain-created tasks. Until then the Agent correctly remains disconnected.
