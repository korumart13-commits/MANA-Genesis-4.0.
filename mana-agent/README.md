# MANA Agent — standalone Android companion

MANA Agent is a separate Android app for the realme RMX5566 / Android 16 class of devices. It is the execution body of the single MANA system; it is not a second AI personality. MANA Brain owns goals, identity, decisions, and canonical long-term memory.

Russian technical specification: [ARCHITECTURE_RU.md](ARCHITECTURE_RU.md).

## Implemented in this branch

- Standalone Android app with a dark MANA dashboard.
- One-tap pairing with the installed MANA OS through a user-approved Android activity result.
- Main MANA app starts the Brain-owned local HTTP adapter on 127.0.0.1:8766 only. It is not exposed to Wi-Fi or the internet.
- A random 256-bit bearer token stored encrypted with Android Keystore on both sides; token rotation is available in the MANA pairing screen.
- Authenticated Bridge health, task-claim, task-result, and observation endpoints.
- Brain-side task selection delegates to the existing ManaEngineAndroidRuntime; there is no second AI.
- Brain reasoning is local-only for this path (allowCloud=false, sensitive=true).
- Screen observations can be sent only after a separate user opt-in. The main MANA service stores generalized interface/gameplay notes in the existing encrypted MANA memory, with a 30-day expiry; it does not persist raw OCR text.
- Android JobScheduler polls for Brain tasks with a 15-minute minimum interval; the OS can defer execution.
- Visible MediaProjection foreground service, Android capture-consent dialog, and persistent stop notification.
- On-device ML Kit text recognition; OCR remains in memory unless explicitly shared.
- Accessibility reading is limited to the manually configured package allowlist; password fields and app packages associated with banking, wallets, passwords and authenticators are excluded.
- Optional text-target tap and Back action require user-enabled Accessibility, allowlisted package, explicit automatic-actions opt-in, unexpired Brain task, and requires_confirmation=false.
- Unit tests for Bridge URL and action policy; GitHub Actions workflow for test and debug APK artifact.

## Not implemented / external limitations

- No verified APK or device run is claimed until CI produces the artifact and it is installed/tested on the RMX5566.
- Generic Accessibility cannot control many games that render the entire scene to a canvas. Game-specific visual control adapters are future work; no anti-cheat bypass is included.
- Android battery and background-execution policies prevent guaranteeing uninterrupted autonomous operation.
- The MANA Agent app does not contain its own model or independent memory. All goal selection, thinking and durable learning remain with the one MANA Brain.

## Build

Open mana-agent/ in Android Studio with JDK 17 and Android SDK Platform 36. Or use GitHub Actions workflow MANA Agent Android to run unit tests and assemble app-debug.apk.

The project uses Android Gradle Plugin 8.10.0 and Gradle 8.11.1. The main MANA launcher integration is checked by the existing MANA Launcher workflow.

## First use

1. Install MANA Agent and open the main MANA OS app once if it has not been installed yet.
2. In MANA Agent tap “Подключить MANA Brain на этом телефоне”. The MANA OS pairing activity shows the local-only address; approve the connection. The token is transferred back to MANA Agent through the activity result and stored encrypted.
3. Enter exact app package names in the allowlist. Enable MANA Agent in Android Accessibility settings.
4. Turn on “Разрешить MANA наблюдать за экраном”. Start MediaProjection when you need full-screen OCR; Android displays an ongoing notification with a stop action.
5. Turn on observation sharing only when you want screen-derived text sent to Brain and considered for learning. Disabling it clears the cached observation.
6. Enable autonomous task polling and, separately, limited UI actions only if required. Consequential actions remain blocked.

Android manages battery use and background execution; the app cannot promise uninterrupted background operation.
