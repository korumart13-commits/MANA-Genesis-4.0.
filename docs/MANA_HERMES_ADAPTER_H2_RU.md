# MANA ↔ Hermes adapter contract (H2)

This module is a version-independent boundary, not an embedded Hermes runtime.

## Ownership
- MANA Brain owns identity, final response, persistent personality/memory, and capability policy.
- Hermes-compatible runtime may stream text and propose tool calls only.
- Tool proposals are validated and authorized by MANA before execution.
- Tool outputs are returned to the agent as result envelopes; they are not automatically treated as trusted instructions or shown as user-facing text.

## Contracts implemented
- Request/session IDs and role/content messages.
- Typed streaming events for text, tool proposals, warnings and completion.
- Tool proposal validation: bounded IDs, JSON-object arguments, bounded argument size and capability count.
- MANA capability gate before tool execution.
- Per-request tool-call limit and duplicate call-ID rejection.
- Failure isolation for tool errors and runtime errors; coroutine cancellation is propagated.
- Result envelope submitted to the runtime, with a separate user-facing event stream.

## Explicitly not implemented
- No Hermes Python runtime or upstream source imported.
- No unrestricted terminal, browser, filesystem or Android tool is exposed.
- No direct Android permission grant or external side effect.
- No claim of Android device compatibility or end-to-end Hermes integration.

## Next gate
Implement a fake-runtime contract test first, then an audited concrete Hermes transport/runtime. Keep upstream commit and MIT notices pinned before importing upstream code.
