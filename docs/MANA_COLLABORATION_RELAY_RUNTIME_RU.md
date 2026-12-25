# MANA Collaboration Relay — runtime

**Статус:** PARTIAL — orchestration runtime and deterministic tests are added; live API end-to-end remains blocked until the owner configures provider secrets and approves API spend.

## Runtime ownership

- MANA remains the only canonical identity, memory owner, and task coordinator.
- OpenAI is used as the lead implementation role; Anthropic as the independent review role.
- The relay is transport/orchestration only. It is not a second MANA instance and does not commit provider output.
- Provider adapters are the existing official-API adapters in `CloudProviderAdapters.kt`.

## Request contract

A task must include a stable task ID, a full 40-character base Git SHA, a bounded prompt, and explicit per-provider consent. Sensitive tasks are blocked from both cloud providers regardless of consent flags.

Each provider receives the same task and base SHA with a distinct role instruction. Providers execute independently; a failure or HTTP 429 from one does not cancel the other. The result records provider identity, status, optional HTTP status, and response text. Raw exception messages are intentionally not copied into task history.

Statuses: `READY`, `NOT_REQUESTED`, `BLOCKED_SENSITIVE`, `UNAVAILABLE`, `RATE_LIMITED`, `TIMEOUT`, `FAILED`.

## Safety and integration boundary

- API keys remain in the configured secret store; no key is embedded in this module.
- Cloud transmission requires explicit per-request consent.
- Personal/sensitive prompts are never transmitted by this relay.
- The relay does not read browser sessions, cookies, or web-app local storage.
- The relay does not auto-apply patches, execute generated code, or merge pull requests.
- Callers must validate the provider response, review changes, and attach evidence to a new Git branch/PR pinned to the same base SHA.

## Verification

The unit tests use fake providers and assert consent gating, sensitive-data blocking, role separation, independent provider outcomes, rate-limit classification, timeout handling, and SHA validation.

Live OpenAI/Anthropic calls are not claimed. They require owner-managed API credentials and explicit billing approval; ChatGPT/Claude web subscriptions are not API credentials.
