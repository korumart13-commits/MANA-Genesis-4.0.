# MANA ↔ Hermes adapter contract (H2)

**Состояние на 7 декабря 2026 года:** generic H2 adapter и отдельный ACP/MCP runtime bridge реализованы как разные слои. H2 — внутренняя версия-независимая граница для typed agent/tool execution. ACP — реальный wire protocol для Hermes процесса в Termux. Не считать H2 моделью всех событий ACP: Hermes ACP tool-call updates в основном описывают выполняемую работу и не являются универсальным каналом перехвата каждого builtin tool.

## Ownership

- MANA Brain owns identity, canonical memory, goals, policy and the intended final user-facing synthesis.
- Hermes runs as an agent execution runtime in a separate Termux UID through RUN_COMMAND; it is not embedded as Python inside the APK.
- MANA-owned capabilities exposed through MCP are dispatched by MANA and authorized through the canonical MANA Engine/Hydra registry.
- Hermes builtin tools (terminal, code execution, browser, web research, files, skills, subagents, automations and external MCP servers) remain Hermes-owned. They execute in the Termux environment and follow its sandbox and Hermes permission mechanisms; ACP does not let MANA universally intercept each of those operations.
- Android runtime/special permissions and protected APIs remain enforced by Android. No root, SELinux bypass or sandbox escape is provided.

## Contracts implemented

- Internal H2 request/session IDs, role/content messages and typed stream events.
- Tool proposal shape validation: IDs, JSON object arguments, capability identifiers and payload sizes.
- Capability authorization before H2 adapter tool execution; optional explicit per-request tool-call budget, with no default artificial tool-call ceiling.
- Duplicate call-ID checks and failure isolation; coroutine cancellation propagates.
- Result envelopes and a separate event stream; untrusted tool output is not treated as policy or system instruction.
- ACP JSON-RPC stdio transport/client for initialize, session/new, session/prompt and session/cancel; notification mapping for session/update; permission request handling; request correlation and timeouts.
- Inbound ACP JSON-RPC 2.0 envelope validation, including request/response shape, params/result/error object checks and response-ID validation.
- MANA MCP Streamable HTTP endpoint bound to 127.0.0.1 with ephemeral bearer token, Host/Origin checks, bounded headers/body, tools/list and tools/call. It is stateless request/response HTTP; SSE and long-lived MCP sessions are not implemented.
- Termux companion launcher starts the installed hermes-acp/hermes acp process with a fixed Python shim. A single-use authenticated loopback channel carries ACP stdio; on channel shutdown the shim terminates Hermes. MANA clears stale connector state after transport failure.
- ACP assistant message chunks are captured per active session (64 KiB transport bound); other sessions and thought chunks are excluded. MANA Brain then synthesizes the final user-facing answer through the local Engine with cloud disabled, sensitive mode enabled and action execution disabled. If synthesis is unavailable or fails, the Hermes draft is clearly labelled as unfinalized.
- Encrypted persistent MANA grants/denials/expiry use AES-GCM with an Android Keystore-backed key. Registration defaults cannot silently override an explicit denial/revocation.

## Current MANA MCP capability catalog

The current initial catalog contains existing Android device capabilities and these five MANA core capabilities:

- memory.search_public — searches only entries explicitly classified PUBLIC.
- memory.public_stats — returns aggregate public-memory statistics.
- skills.find — searches available verified skills.
- skills.execute — executes a saved verified skill; each lower-level command is reauthorized by Hydra.
- engine.status — returns MANA Engine status.

Private memory, Diary, contacts, Life Manager, personality and other personal modules are not exported yet. Each needs its own narrow schema, sensitivity classification, consent flow and audit trail. The current catalog is not the complete planned MANA OS feature set.

## Permission semantics

- ACP permission prompts display the action, a sanitized parameter preview and exactly the options offered by Hermes. Dismissing the dialog returns a cancelled outcome.
- MANA's persistent grants manage MANA Hydra capabilities; they do not silently rewrite Hermes builtin-tool permissions.
- Termux requires the explicit Android permission com.termux.permission.RUN_COMMAND and the owner-controlled allow-external-apps=true setting. That setting permits authorized external applications to start commands in Termux; it is a sensitive trust decision. MANA does not enable it automatically.
- The owner can pre-authorize supported MANA Hydra resource/action pairs persistently. Android OS permission prompts and role requirements remain separate.

## Remaining integration gates

- Validate the current Hermes Termux APT package and its signing provenance. The audited upstream Termux guide marks the package path as unstable/canary and does not provide a stable release channel, so this is experimental until verified on the target ARM64 device.
- Complete and pass Gradle unit tests, API 36 emulator install/launch and instrumentation tests on the latest PR head.
- Confirm live ACP/MCP compatibility with the actual Hermes package, including MCP protocol negotiation, headers, tool discovery/calls, errors, notification handling and reconnect.
- Verify live Hermes→MCP→MANA Brain flow, including streamed final synthesis, protocol auto-negotiation, tool calls and reconnect on the installed Termux package.
- Expand MANA capabilities module-by-module with consent-aware schemas; do not dump personal records into Hermes context by default.
- Test process start/stop, process death, cancellation and reconnection on a physical realme RMX5566, recording the exact build fingerprint.

**Release rule:** source code, contract tests or a successful debug compile alone do not prove a production-ready MANA XZ APK or operation on the target phone.
