# MANA XZ — карта готовности пользовательского приложения

Дата ревизии: 2026-12-04  
Рабочая ветка: `chatgpt/mana-local-model-one-tap-20261204`  
PR: #48 — локальный движок, универсальная настройка, телефонные роли и безопасное обновление APK.

Документ охватывает **только Android-приложение MANA XZ**. AOSP, системный UI, системные службы, ядро, прошивка, OTA и recovery image вынесены в отдельный будущий этап.

## Как читать статусы

- **SOURCE** — код/ресурс существует.
- **UNIT/CI** — автоматические тесты исходников прошли.
- **APK** — Gradle собрал APK.
- **EMULATOR** — проверено на Android emulator.
- **DEVICE** — проверено на физическом телефоне.
- **PARTIAL** — работает только ограниченная часть заявленной функции.
- **BLOCKED** — обычному Android APK недоступно или требуется отдельная системная интеграция.
- **NOT IMPLEMENTED** — рабочей реализации пока нет.

Наличие экрана, модели, зависимости или исходника само по себе не означает runtime-ready.

## 1. Базовое приложение, лаунчер и first-run

| Область | Реализация | Статус и оставшаяся проверка |
|---|---|---|
| Единый UI MANA XZ | `MainActivity.kt`, фирменная тема/ресурсы | SOURCE; проверить макеты и поведение на разных размерах экранов DEVICE |
| Launcher / список приложений | `MainActivity.kt`, Android Launcher queries | SOURCE; проверить запуск/возврат системных приложений OEM DEVICE |
| Каталог функций и Settings | `MainActivity.kt`, отдельные Activities | SOURCE; аудит всех карточек и обработчиков клика |
| Универсальный first-run | `ManaOneTapSetupCoordinator.kt`, `ManaAndroidBaseSupport.kt` | Android 10+ / arm64-v8a и x86_64; новые unit/source tests ожидают CI |
| Приоритетная квалификация realme | профиль RMX5566 / Android 16 | Отдельный профиль, а не gate для запуска приложения; DEVICE ещё нужен |
| Background supervisor | WorkManager и Genesis First Boot | SOURCE; Android/OEM может откладывать работу, требуется DEVICE |
| Settings / Control Center | `ManaControlCenterActivity.kt`, Settings handoffs | PARTIAL: использует штатные панели Android, не подменяет системные переключатели |
| Android Home role | `RoleManager.ROLE_HOME` request flow + fallback to Home Settings | SOURCE: system confirmation required; OEM/role availability and actual default-launch behavior need DEVICE check |
| Android Voice Assistant role | `RoleManager.ROLE_ASSISTANT`, VoiceInteractionService + session opening avatar | SOURCE: role is opt-in; long-press gesture depends on OEM firmware and is not guaranteed |
| Game Intelligence | `ManaGameIntelligenceActivity`, usage access and resource snapshot | SOURCE: monitor + manual launch list; Usage Access and per-device battery/thermal behavior need DEVICE confirmation |



## 2. MANA Brain, Engine и память

| Область | Реализация | Статус и оставшаяся проверка |
|---|---|---|
| Brain / provider router | `ManaBrainBridge.kt`, `ManaEngineAndroidRuntime.kt` | SOURCE + тесты Brain/Core; итоговый CI текущей ветки ожидается |
| Engine service lifecycle | `ManaEngineService.kt`, `ManaEngineProcessOwner.kt` | SOURCE; отдельная app-level служба и Binder |
| Binder guard | `ManaEngineBridgeService.kt`, `ManaBinderCallerGuard.kt` | SOURCE + instrumentation contract; физический запуск не проверен |
| Encrypted Memory | `ManaMemoryService`, Android Keystore store | SOURCE; требуется тест полного цикла на устройстве |
| Diary | `ManaDiaryService`, отдельный encrypted store | SOURCE + JVM тесты; DEVICE pending |
| Planner / Shogun | планы, одноразовое подтверждение, отдельное хранилище | SOURCE; часть инструментов Shogun остаётся read-only |
| Life Manager | зашифрованные задачи и WorkManager reminders | SOURCE; OEM battery/background поведение требует DEVICE |
| Genesis Recovery / checkpoints | контрольные снимки, сохранение повреждённого checkpoint | SOURCE + тесты восстановления; DEVICE pending |

## 3. Локальный ИИ и голос

| Область | Реализация | Статус и оставшаяся проверка |
|---|---|---|
| Основной локальный runtime | `ManaLlamaCppInferenceProvider.kt`, `ManaGgufModelStore.kt`, JNI llama.cpp | SOURCE: Qwen3 1.7B Q4_K_M GGUF встроена в APK; JNI arm64-v8a/x86_64. Фактическая генерация на RMX5566RU ещё требует DEVICE-проверки |
| Модель Qwen3 | `ManaGgufModelStore.kt`, `assets/mana/models/Qwen_Qwen3-1.7B-Q4_K_M.gguf` | SOURCE: Qwen3 1.7B Q4_K_M GGUF (~1.28 GB), pinned SHA-256, Apache-2.0; модель включается в APK и устанавливается в приватное хранилище при первом запуске. Gemma не используется |
| Импорт внешних GGUF | `ManaGgufModelStore.kt` | PARTIAL: предусмотрен импорт совместимых GGUF; основной штатный путь — встроенная Qwen3, а не внешняя модель |
| Локальная генерация Brain | `ManaBrainBridge.probePrimaryQwen3Model`, Shogun `model.infer` | SOURCE: локальный Qwen3 через llama.cpp без облачного fallback в inference probe; Shogun требует одноразового подтверждения владельца; реальный ответ на RMX5566RU ещё не подтверждён |
| Облачные провайдеры | Gateway и отдельное согласие на запрос | Опционально; ключи вводит владелец, личная память не отправляется по умолчанию |
| Offline Russian TTS | pinned Piper/sherpa-onnx voice assets | SOURCE и checksum сборки; реальное воспроизведение/нагрузка на RMX pending |
| Speech recognition | Android on-device SpeechRecognizer | PARTIAL: зависит от локальных speech services/voice packs прошивки и разрешения микрофона |
| Floating 3D avatar | SceneView/Filament overlay service | SOURCE; overlay permission и реальный рендер/анимации на RMX требуют DEVICE |
| Avatar Studio | glTF wardrobe/accessory selection and Idle/Speaking/Happy/Playful animations | Все 6 glTF-вариантов: 78 nodes/20 meshes/12 PBR materials/4 клипа иерархической анимации. Добавлен transform-driven rig: torso/head pivots, плечи, локти, кисти, бёдра, колени и голеностопы; 34 канала движения распределены по Idle/Speaking/Happy/Playful. Instrumentation проверяет узлы rig, связи суставов, адресацию animation tracks, sculpted hair/face meshes и byteLength всех встроенных буферов. Это сегментная анимация отдельных mesh-частей: glTF skin weights и facial morph targets пока отсутствуют, поэтому weighted skin deformation и полноценный facial blendshape lip-sync не заявляются. Главный экран, Avatar Studio и плавающий SceneView/Filament overlay используют один выбранный glTF; все три поверхности наблюдают настройки одежды/аксессуаров, а `key(asset)` гарантирует пересоздание model instance при переключении варианта. Эмоции из Studio синхронизируются с домашним и плавающим аватаром; голосовая анимация имеет приоритет. Фактический render/frame pacing/rotation on-device still needs DEVICE |

## 4. Пользовательские модули

| Модуль | Что реально делает сейчас | Что не считать готовым |
|---|---|---|
| Contact Intelligence | Локальный поиск контакта по номеру | Не передаёт контакты в сеть; требует READ_CONTACTS |
| Smart Receptionist | Android CallScreeningService: пропускает вызов и может показать уведомление о неизвестном номере | Не отвечает, не задерживает, не записывает и не создаёт transcript/summary |
| Adaptive Learning | Планируемый/разрешённый локальный сбор знаний через настроенный провайдер | Нельзя отправлять личную память автоматически |
| Future Updates | Сохранение идей и изменение статусов этапов | Не собирает/устанавливает собственный код автоматически |
| Engineering Lab | Диагностика, CI/репозиторий workflow и owner-gated инженерные сценарии | Полный автономный patch→review→apply→rollback release loop ещё не закрыт |
| Game Intelligence | `ManaGameIntelligenceActivity`: список найденных игр с запуском по нажатию, foreground package через Usage Access, RAM/PSS, thermal state, battery saver и battery % | DEVICE-тест Usage Access на Realme нужен; нет захвата экрана, ввода команд или управления игрой |
| Minecraft Companion | Android экспортирует встроенный Bedrock `.mcpack` в Downloads/MANA и открывает штатный импорт Minecraft; показывает команды и ограничения | Live Android↔Minecraft Brain bridge отсутствует; импорт/активация в установленной версии Bedrock требует DEVICE-теста; это сценарный Allay, не генеративный игровой агент |
| Devices / wearables | Показ уже сопряжённых Bluetooth устройств; переход к системным настройкам | Универсальный watch/earbud/car control и pairing из MANA не реализованы |
| Vehicle Diagnostics | `ManaVehicleDiagnosticsActivity`: ELM327 Bluetooth Classic SPP, standard Mode 01 RPM/speed/coolant/ECU voltage, paired-device select, connect/disconnect and read-only PID parser tests | Physical adapter/car PID compatibility still untested; no DTC clearing, Mode 04, actuator control, ECU writes or OBD BLE adapters |
| Connectivity Recovery | Переход к штатным Wi-Fi/mobile/Bluetooth settings | Сброс сетей не автоматизируется |
| System Recovery | Диагностика MANA и безопасные Settings handoffs | Factory reset/root/flash/OS partition recovery не выполняется |
| Wallpaper Studio | Процедурные локальные lock-screen wallpapers и WorkManager rotation | Это не нейросетевая генерация изображения |
| Document Storage | Выбор папки SAF, поиск кандидатов, quarantine verified copy | Не удаляет исходники и не сканирует весь телефон |

### Minecraft Companion: текущая связка

- Android APK now packages `game/minecraft-bedrock/MANA_Companion_BP` as `assets/mana_minecraft/MANA_Companion_BP.mcpack` during Gradle `preBuild`.
- `ManaMinecraftCompanionActivity` copies the pack into `Downloads/MANA` via MediaStore, calculates SHA-256 and opens Android's normal app chooser for Minecraft.
- The owner still must enable the pack in a test world and any Script API experiment required by their Bedrock version.
- No live transport from Android MANA Brain to Bedrock is included; the Behavior Pack accepts world-side owner commands only. Do not claim a live AI companion bridge.

### Runtime diagnostics and recovery entry points

- `ManaDiagnosticsActivity` is exposed from Settings and Modules; the report samples actual Engine/Memory/role/Usage Access/resource-asset state from the active app process.
- It exposes an owner-triggered local inference probe and only marks the session check successful after llama.cpp returns a non-empty answer.
- The report can be exported as JSON or shared through Android Sharesheet; it cannot inject itself into this ChatGPT conversation.
- `ManaRecoveryHubActivity` is now reachable from Settings/Modules and delegates protected recovery controls to Android Settings; it does not wipe user data or flash firmware.

### MANA Brain: управление каталогом модулей

- Hydra получает инструмент `modules.catalog`: Brain может перечислить реальные точки входа MANA, их назначение и известные ограничения.
- Hydra получает инструмент `modules.open`: Brain может предложить открыть один из allowlist-разделов приложения по точному ID.
- Shogun показывает владельцу точный план; открытие экрана выполняется только после отдельного одноразового подтверждения владельца.
- Разрешены только встроенные Activity MANA: launcher, avatar, diagnostics, system status, recovery, Shield, updates, games, Minecraft, vehicle, devices, integrations, engineering, documents, future updates, adaptive learning, wallpaper и control center.
- Произвольные Android-компоненты, Intent, URI, shell, reflection, root и произвольный запуск кода не принимаются.
- Каталог честно сообщает ограничения функций; наличие Activity не считается доказательством runtime-ready. Разрешения Android по-прежнему выдаются только владельцем.

### MANA Brain: локальный inference probe

- Hydra-инструмент `model.infer` вызывает локальную Qwen3 1.7B Q4_K_M через `ManaBrainBridge.probePrimaryQwen3Model` и llama.cpp; облачный fallback исключён.
- Shogun классифицирует запуск как `EXECUTE`: до загрузки модели/генерации требуется одноразовое подтверждение владельца.
- Вход ограничен 4 000 символами, вывод — 6 000 символами; инструмент выполняется на IO-потоке и не допускает параллельный запуск.
- Только непустой ответ от Qwen3/llama.cpp отмечает `model.inference=VERIFIED_IN_THIS_PROCESS`. Метка сбрасывается при перезапуске процесса; при старте приложение проверяет встроенную модель, копирует её в приватное хранилище и проверяет SHA-256 перед активацией.
- Unit-тесты проверяют выбор primary LiteRT-LM без fallback, успешный ответ, отказ при пустом/слишком большом запросе и ограничение вывода. Физический LiteRT-LM inference на RMX5566RU остаётся DEVICE gate.

### Vehicle Diagnostics: read-only OBD-II

- Android app exposes a vehicle diagnostics screen in Modules and Recovery.
- Adapter support is Bluetooth Classic Serial Port Profile (SPP) with an already paired ELM327-compatible adapter.
- The only vehicle requests are AT adapter setup, supported-PID query `0100`, and Mode 01 PIDs `010C` (RPM), `010D` (speed), `0105` (coolant) and `0142` (ECU voltage).
- No Mode 03/04 commands, DTC clearing, actuator test, ECU writes, driving control or arbitrary command input exists.
- Unit tests cover standard positive frames, unsupported replies and the command allowlist.
- Physical adapter compatibility and live sensor data must still be checked with a real ELM327; values are telemetry, not a workshop diagnosis.

- The Android screen lists paired Bluetooth devices, requires owner selection, opens only the serial SPP channel and exposes an explicit disconnect button; device scanning/pairing remains in Android Settings.

## 5. MANA Shield и App Update Manager

### MANA Shield
`ManaShieldActivity.kt` добавляет read-only baseline posture report: security patch, ABI, lockscreen state, app signer SHA-256, debug/backup flags, install source и app permissions. Отчёт можно скопировать.

Ограничения: это не антивирус, не exploit detector и не IOC/spyware scanner; обычное приложение не может доказать отсутствие Pegasus/unknown spyware или проверять память всех других процессов.

### App Update Manager
`ManaAppUpdateActivity.kt` добавляет локальную проверку выбранного APK:
- package ID должен совпасть с установленной MANA;
- versionCode должен быть выше;
- signer SHA-256 должен совпасть с установленной подписью;
- файл копируется в приватное staging, SHA-256 повторно проверяется прямо перед установщиком;
- установка передаётся только штатному Android Package Installer после действия владельца.

Оставшиеся release gates: постоянный production signing key, подписанный release artifact, in-place update с реальной установленной сборки, post-update health checks и rollback. Временный debug certificate нельзя считать стабильным каналом обновления.

## 6. Отдельно исключено из этапа приложения

В рамках этой задачи не строятся и не прошиваются:
- AOSP/Soong product image, системный UI/Quick Settings на уровне ОС;
- privileged platform Brain service, системная SELinux policy и platform signing;
- kernel/device tree/vendor blobs/VINTF/HAL для RMX5566RU;
- boot/recovery images, OTA и rollback системных разделов.

Эти задачи начнутся после закрытия app-level Definition of Done и проверки совместимого release APK.

## 7. Итоговый Definition of Done приложения

Не объявлять приложение полностью готовым, пока не выполнено:

1. CI проходит на текущем PR: validator, Brain/Core, app unit tests, Android compile/release package, JNI ABI checks.
2. API 29/33/36 emulator install/launch и instrumentation проходят на точном финальном commit.
3. APK имеет стабильную release подпись, SHA-256, version, package identity и полный отчёт сборки.
4. На реальном RMX5566 проверены first-run, avatar rendering/animations, offline TTS/STT, permissions, background work и encrypted memory recovery.
5. Импортирована/загружена совместимая GGUF и получен реальный ответ MANA Brain локально; измерены RAM, latency, CPU, temperature, battery.
6. Все неготовые modules явно помечены PARTIAL/BLOCKED/NOT IMPLEMENTED; нет фиктивных кнопок.
7. App Update Manager проверен на совместимом сертификате, обновлении поверх существующей установки и безопасном отказе при mismatch.
8. Ключевые функции приложения имеют runtime evidence; прошивка и ОС остаются отдельным будущим этапом.

