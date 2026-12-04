# MANA Engine Bridge — Agent protocol v1

The Agent is a capability-limited executor. Brain owns identity, goals, policy, and canonical memory.

## Pairing and transport
- HTTPS is required for non-loopback hosts. Cleartext HTTP is permitted only for an explicitly configured loopback development endpoint.
- Every request uses `Authorization: Bearer <token>`; never log tokens or full authorization headers.
- The user configures the real base URL. The app must not assume localhost refers to the Brain when the Brain runs on another device.
- Suggested endpoints (must be implemented by the actual Brain server before marking connected):
  - `GET /v1/agent/health`
  - `POST /v1/agent/pair`
  - `POST /v1/agent/tasks/claim`
  - `POST /v1/agent/tasks/{task_id}/result`
  - `POST /v1/agent/observations`
- Until these endpoints return a valid protocol response, show DISCONNECTED / UNSUPPORTED, not success.

## Task envelope
```json
{
  "protocol": "mana-agent/1",
  "task_id": "opaque-id",
  "issued_at": "RFC3339",
  "expires_at": "RFC3339",
  "goal": "human-readable bounded objective",
  "allowed_packages": ["com.example.app"],
  "allowed_actions": ["inspect_ui", "tap"],
  "requires_confirmation": true
}
```

## Result envelope
```json
{
  "protocol": "mana-agent/1",
  "task_id": "opaque-id",
  "status": "completed|blocked|failed|cancelled",
  "summary": "short factual result",
  "evidence": [],
  "needs_user_confirmation": false
}
```

## Policy
Reject expired tasks, unknown protocols, package/action scope mismatches, and actions requiring confirmation until the user confirms. Fail closed on network, parser, or permission errors. Idempotency key is the task_id. Never execute arbitrary shell commands or downloaded code.
