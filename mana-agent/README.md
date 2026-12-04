# MANA Agent — standalone Android companion

MANA Agent is a separate Android app for the realme RMX5566 / Android 16 class of devices. It is the execution body of the single MANA system; it is not a second AI personality. MANA Brain owns goals, identity, decisions, and canonical long-term memory.

## Implemented in this branch

- Android app scaffold with dark MANA dashboard.
- Pairing form for the actual MANA Engine Bridge URL and bearer token.
- HTTPS-only remote Bridge policy; HTTP loopback development support.
- AES-GCM token encryption using the Android Keystore.
- Authenticated Bridge health check with strict protocol validation.
- Android JobScheduler task polling (15-minute minimum interval; OS may defer it).
- Task/result envelope parsing, expiry check, and fail-closed behavior.
- Visible MediaProjection foreground service with an Android consent prompt and persistent stop notification.
- On-device ML Kit text recognition; observations remain in memory unless user opts into sharing.
- Accessibility interface reading limited to user-allowlisted packages; password fields and sensitive app package names are excluded.
- Optional text-target tap and Back action, requiring an enabled Accessibility service, local package allowlist, explicit automatic-actions opt-in, and a Brain task without a confirmation requirement.
- Unit tests for Bridge URL and action policy.
- GitHub Actions workflow for tests and a debug APK artifact.

## Not implemented / external dependencies

- The MANA Brain / Termux Bridge server does not yet expose the /v1/agent/* routes in this repository. Implement the server side using PROTOCOL.md before pairing can succeed.
- The app does not create its own AI model or independent memory. Self-directed goal selection belongs to MANA Brain; Agent polls and executes bounded tasks.
- Game-specific vision/control adapters are not included. Generic Android Accessibility can interact only with exposed accessible controls; many games render a canvas and are not controllable this way.
- No device-side run or install test has been claimed.

## Build

Open mana-agent/ in Android Studio with JDK 17 and Android SDK Platform 36. Or use GitHub Actions: workflow MANA Agent Android runs unit tests and assembles app-debug.apk as an artifact when the branch is pushed or workflow_dispatch is used.

The project uses Android Gradle Plugin 8.10.0 and Gradle 8.11.1.

## First use

1. Install the debug APK.
2. Enter the actual Brain Bridge base URL and bearer token. Do not invent the address; use the configured server address.
3. Save and test. CONNECTED is shown only when the server returns protocol mana-agent/1 and status ok or ready.
4. Enter exact app package names in the allowlist. Enable MANA Agent in Android Accessibility settings.
5. Start screen observation through the Android consent dialog. A persistent notification appears while capture is active.
6. Enable observation sharing only when you want OCR text sent to Brain.
7. Enable autonomous task polling and, separately, limited UI actions only if required. Consequential actions remain blocked.

Android manages battery use and background execution; the app cannot promise uninterrupted background operation.
