# MANA Agent (standalone Android companion)

This is a separate Android application module/project intended to be installed independently and paired with the existing MANA Brain through its authenticated local Engine Bridge. It is an execution companion, not a second AI personality.

## Current status
This commit establishes a buildable Android project scaffold, explicit permission surfaces, pairing configuration, a task/health dashboard, and the documented command protocol. It does **not** claim a working connection to MANA Brain until a real bridge endpoint and credentials are configured and an integration test succeeds. It does not yet implement screen capture, Accessibility actions, or gameplay automation.

## Build
Open `mana-agent/` in Android Studio with JDK 17 and Android SDK 36, then build the debug variant. CI builds the debug APK. No APK is claimed as tested until CI produces it.

## Pairing
In the app, enter the actual MANA Engine Bridge base URL and bearer token supplied by the Brain host. The token is stored in Android encrypted preferences when supported and is never included in logs. The app does not guess an endpoint.

## Safety model
- Screen observation must be explicitly started through Android's MediaProjection consent flow, with a persistent foreground notification and a stop control.
- Accessibility is optional, user-enabled in Android Settings, and must be scoped to user-approved packages and actions.
- No hidden monitoring, Pegasus/spyware, privilege escalation, anti-cheat bypass, or protected-window capture.
- Purchases, external messages, destructive actions, installs, security changes, and other consequential actions require fresh user confirmation.
- Android may defer or stop background work; this app does not promise always-on execution.

See [PROTOCOL.md](PROTOCOL.md) for the Brain/Agent contract.
