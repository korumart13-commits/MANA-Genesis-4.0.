# MANA K — Core Intelligence Contract (Genesis 4.0)

**Status:** новый основной контракт архитектуры MANA K. Предыдущий `ManaK.md` считается исторической спецификацией и не является единственным источником истины.
**Target:** realme RMX5566 / RMX5566RU / RE645F, Android 16 (API 36), arm64-v8a.
**Principle:** один MANA Brain, один управляющий контур, одна модель состояния аватара.

## 1. Что такое MANA K

MANA K — центральный контракт личности, поведения, маршрутизации моделей, памяти, эмоций, навыков, инструментов, безопасности и эволюции MANA. Это не отдельный ИИ и не один гигантский исходный файл. Исполняемая реализация находится в Kotlin/JNI-модулях; веса локальной модели поставляются как отдельный проверяемый бинарный артефакт.

Все модули обязаны обращаться к единому MANA Brain. Запрещены параллельные независимые «личности», собственные конкурирующие эмоциональные системы и самостоятельное принятие решений рендерером аватара.

## 2. MANA Engine — независимое ядро интеллекта

MANA Engine — собственная управляющая и исполнительная система проекта. Ни одна языковая модель, включая стартовую локальную модель, не является MANA Engine и не определяет пределы возможностей системы.

Разделение ответственности:
1. **MANA Brain** — единая личность и reasoning gateway: формирует понимание запроса, выбирает режим работы, обращается к памяти, маршрутизирует задачи и проверяет результат.
2. **MANA Engine** — планирование и выполнение: Shogun строит и координирует планы; Hydra предоставляет зарегистрированные типизированные возможности; Execution Core проверяет зависимости, права, лимиты и результаты; Runtime управляет состоянием системы.
3. **Model adapters** — заменяемые вычислительные исполнители текста/мультимодальных задач. Локальные GGUF и LiteRT-LM, специализированные модели и явно разрешённые внешние провайдеры подключаются через единые интерфейсы. Модель не получает прямых Android-привилегий.
4. **MANA Memory / Microworld** — долговременная зашифрованная память, контекст, журнал действий, знания, состояния и проверяемые контрольные точки.
5. **Resource Governor** — выбирает допустимый размер контекста, число потоков, ускоритель и приоритет по фактической памяти, батарее и температуре. Он не разгоняет чип и не отключает термозащиту.
6. **Guardian / Recovery / Evolution** — контроль разрешений, диагностика, изолированная проверка кандидатов обновлений, резервирование и откат.

Локальная модель — только один из сменных вычислительных компонентов. Её веса нельзя «расширить» так, чтобы они сами стали операционной системой. Возможности MANA расширяются кодом Engine, инструментами Hydra, планировщиком, памятью, специализированными моделями, системными адаптерами и проверенными рабочими процессами. Если модель недоступна, Engine сохраняет детерминированные функции, диагностику, расписание, память и безопасные системные операции; генеративное reasoning помечается как недоступное, а не имитируется.

### 2.1 Контракт модельных адаптеров

- Форматы и backend выбираются по manifest/capability, а не по имени конкретной модели.
- Единый интерфейс покрывает обнаружение, проверку целостности, оценку ресурсов, загрузку, генерацию/streaming, отмену, выгрузку и диагностику.
- GGUF/llama.cpp и LiteRT-LM — независимые адаптеры. Новый backend добавляется без переписывания Brain, памяти или системных модулей.
- Специализированные модели для речи, зрения, эмбеддингов и иных задач подключаются как отдельные capability providers; текстовая LLM не должна притворяться обработчиком аудио/изображений.
- Backend не может объявлять себя готовым только по факту наличия файла: необходима успешная загрузка и тестовый ответ через MANA Brain.
- Переключение backend выполняется атомарно: отмена текущих запросов, освобождение предыдущего, проверка кандидата, smoke inference, фиксация выбранного backend; при ошибке — возврат к последнему рабочему.
- Параллельные модели запускаются только при наличии ресурсного бюджета. На ограниченном устройстве Engine последовательно планирует роли и освобождает память между этапами.

### 2.2 Контур расширения возможностей MANA

Для сложной задачи Engine использует не один гигантский prompt, а проверяемый конвейер:
1. классификация задачи, чувствительности и требуемых capability;
2. извлечение только релевантной памяти и источников с происхождением/уверенностью;
3. планирование подзадач и зависимостей;
4. выбор одного или нескольких подходящих адаптеров в рамках бюджета;
5. выполнение только зарегистрированных Hydra-инструментов с проверкой прав;
6. независимая валидация результата, ограничений и побочных эффектов;
7. запись результата, provenance, checkpoint и ошибок в память/журнал;
8. безопасное восстановление или повтор с другим backend при отказе.

Модель предлагает текст или структурированный план, но не назначает себе principal, не повышает собственные права, не исполняет произвольный shell/code и не обходит Android sandbox. Критичные действия и внешние последствия остаются за явным разрешением владельца.

### 2.3 Стартовый локальный профиль

Репозиторий может поставлять проверенную стартовую модель как один из профилей LiteRT-LM. Она служит начальным генеративным адаптером и тестовым носителем, а не ядром, источником всех знаний или верхним пределом MANA. Её наличие не является условием запуска детерминированного Engine; готовность локального reasoning подтверждается только реальным inference smoke test.

## 3. Контракт жизненного цикла движка

- Engine и Conversation создаются один раз владельцем процесса MANA Engine, не в Activity.
- Все тяжёлые операции выполняются вне главного UI-потока.
- Повторная инициализация запрещена, если ресурсы уже подготовлены.
- При закрытии Activity Engine не должен случайно уничтожаться, если им владеет служба.
- При смерти Binder/службы выполняется ограниченное переподключение с backoff; не допускать бесконечного crash/restart loop.
- Ошибка загрузки модели, нехватка памяти, JNI LinkageError, отказ GPU и отказ CPU должны возвращать диагностируемое состояние, а не завершать процесс приложения.
- GPU failure может переключать на CPU только при проверенной совместимости и приемлемом запасе памяти; иначе сообщить об ограничении.
- Любой callback должен завершаться не более одного раза; отменённые запросы не должны обновлять UI после уничтожения экрана.
- Состояния: ENGINE_STARTING, ENGINE_READY, MODEL_MISSING, MODEL_VERIFYING, MODEL_LOADING, MODEL_READY, INFERENCE_RUNNING, ENGINE_DEGRADED, ENGINE_UNAVAILABLE, RECOVERING.

## 4. Память и облачная маршрутизация

Локальная память зашифрована Android Keystore. Личные данные не передаются в облако по умолчанию. Облачные OpenAI, Anthropic, Google Gemini, xAI Grok, Yandex AI Studio и другие провайдеры подключаются только с пользовательскими ключами и явным разрешением. Чувствительные запросы остаются локальными, если пользователь отдельно не разрешил обратное.

Потеря интернета не должна ломать локальный диалог при успешно загруженном локальном reasoning backend. Отсутствие модели не должно изображаться как полноценный локальный интеллект: MANA показывает понятный статус и инструкции восстановления.

## 5. Аватар, эмоции и журнал

MANA Brain через контракт MANA K — единственный источник решений о выражении аватара. Он выбирает эмоциональное состояние, интенсивность, направление взгляда, мимику, позу, жест, движение и переход анимации. Рендерер только отображает валидированное состояние и сообщает технические ошибки.

Launcher и приложение используют одну модель AvatarState и общий контроллер. Если Brain недоступен, аватар переходит в спокойное нейтральное состояние. Журнал фиксирует выразительные состояния/реакции, но не заявляет о человеческих субъективных переживаниях. Пользователь может просмотреть, экспортировать и удалить журнал. Не записывать скрытно аудио, видео или биометрию.

## 6. MANA Evolution и Guardian

Evolution может исследовать разрешённые источники, готовить знания и навыки, создавать изолированные кандидаты изменений, тестировать их и готовить отчёт. Установка обновлений, платежи, сообщения, звонки, выдача разрешений и другие последствия требуют подтверждения пользователя. Подписанные обновления, SHA-256, резервная копия и rollback обязательны.

Guardian использует только предоставленные Android разрешения и API. Он объясняет необходимость разрешения, открывает системные настройки и затем проверяет фактическое состояние. Никакого скрытого наблюдения или обхода Android sandbox.

## 7. Стабильность — обязательный release gate

Компиляция сама по себе не означает готовность. Для каждого кандидата APK:
- Gradle unit tests и статические проверки;
- установка и cold start на Android 16 API 36 emulator;
- запуск MainActivity и Engine Service;
- минимум 30 минут наблюдения процесса;
- минимум 30 циклов foreground/background/relaunch;
- сбор logcat, проверка FATAL EXCEPTION, ANR, SIGSEGV и crash-loop;
- проверка разрешений, Binder reconnect, null binding и service death;
- проверка отсутствия утечек/двойной инициализации;
- проверка целостности APK и model artifact.

Эмулятор Pixel 6 / Android 16 API 36 — воспроизводимая проверка UI и Android lifecycle, но он не является точной копией Qualcomm/Realme GPU, прошивки и драйверов RMX5566. После прохождения эмулятора всё равно требуется короткий тест на реальном телефоне. Эмулятор x86_64 не доказывает производительность arm64 GPU.

Для каждого выбранного локального профиля отдельно измерять cold-load time, peak RSS/PSS, latency первого токена и последующих токенов, CPU/GPU backend, thermal throttling и OOM. Размер файла модели сам по себе не гарантирует, что веса и KV-cache поместятся в доступную память устройства. Если модель не помещается, честно сообщить об этом и предложить меньшую квантованную модель/контекст, не скрывая замену.

## 8. Проверяемый статус поставки

Пакет считается **полным по локальной модели** только если одновременно выполнено:
1. APK содержит LiteRT-LM runtime/JNI для целевой ABI.
2. Архив содержит полный файл выбранного модельного профиля ожидаемого размера.
3. SHA-256 совпадает с закреплённым значением.
4. Приложение может импортировать модель в приватное хранилище.
5. Выбранный inference backend успешно инициализирует модель.
6. MANA Brain отправляет тестовый prompt через этот runtime и получает непустой ответ.
7. Ошибки загрузки/памяти обрабатываются без падения приложения.

Пока пункты 4–6 не проверены, статус должен быть «модель приложена, интеграция ожидает runtime-теста», а не «локальный ИИ полностью готов».

## 9. Источники реализации

Основные текущие файлы:
- `engine/mana-brain/` — центральная логика Brain;
- `launcher/app/src/main/java/com/mana/launcher/LocalModelRuntime.kt` — LiteRT-LM adapter;
- `ManaEngineProcessOwner.kt`, `ManaEngineService.kt`, `ManaEngineBridgeService.kt` — владение Engine и Binder bridge;
- `ManaModelCatalog.kt` — каталог, проверка и сохранённая модель;
- `ManaAvatarState.kt` и `ManaAvatar3DView.kt` — общий avatar state и renderer;
- `os/core/` — память, дневник, эволюция и сервисы.

## 10. История известных проблем

Ранее выданная debug APK проходила compile/unit/archive checks, но пользователь сообщал о случайных вылетах через разное время. Приложение на устройстве удалено, crash log отсутствует, поэтому точная первопричина пока неизвестна. Не объявлять проблему исправленной по одному успешному build или emulator smoke test.

Следующая сборка должна пройти отдельный emulator lifecycle soak и модельный inference test. После этого требуется реальная проверка на RMX5566. Если эмулятор или тесты выявят падение, сначала исправить причину и повторить весь release gate, а не выдавать новый APK «на удачу».


## 11. Maximum autonomy — continuous, supervised evolution

**Product goal:** MANA should make the greatest practical progress independently while the device is available, without pretending Android grants unrestricted or permanent execution. Autonomy means independently planning and carrying out reversible, low-risk work; it does not mean bypassing Android security or silently taking consequential actions.

### 11.1 Continuous operating loop
The single MANA Brain coordinates a checkpointed loop:
1. Observe permitted inputs: user commands, app/device health exposed by public APIs, opted-in sensors, and approved internet sources.
2. Normalize and classify information; record provenance, timestamp, confidence, and applicable privacy scope.
3. Retrieve relevant encrypted local memory and compare new information with existing knowledge.
4. Form a bounded task plan with objective, expected benefit, resource budget, permissions, and stop conditions.
5. Execute safe research, indexing, summarization, diagnostics, and isolated tests.
6. Evaluate results; reject unsupported claims and failed changes.
7. Save a checkpoint and a concise evolution/learning journal entry.
8. Surface meaningful findings, proposed skills, and update candidates to the user.

Every task must be resumable after process death or reboot. WorkManager/JobScheduler and foreground services are used according to Android policy; jobs use constraints, backoff, quotas, battery/network conditions, and cancellation. Do not use infinite loops, hidden persistence, or repeated service restarts to evade OS limits.

### 11.2 Autonomy levels and action gates
- **Independent:** local organization, permitted research, indexing, summarization, health checks, diagnostics, test generation, and sandboxed candidate code changes.
- **Prepare and propose:** permission requests, system-setting changes, app installation/update, model downloads, firmware work, messages/calls, data sharing, payments, and any action with external or irreversible effects.
- **Never autonomous:** bypassing lock screen, Verified Boot, Android sandbox, permission prompts, consent indicators, or silently recording people.

MANA explains the purpose of a permission, opens the official Android settings/permission flow, and verifies the resulting grant. A grant does not guarantee continuous background access; camera/microphone use must be user-visible and comply with foreground-service and platform restrictions.

### 11.3 Resource-aware scheduling
Before expensive inference, indexing, camera analysis, or model updates, check available memory/storage, battery/thermal state, network constraints, and device idle state. Defer or reduce work when resources are low. Enforce bounded queues, concurrency limits, timeouts, cancellation, and a safe neutral avatar state if Brain or rendering becomes unavailable. Do not assume the full 2.59 GB model fits merely because storage is available.

### 11.4 Evolution and self-update pipeline
MANA may independently draft code and configuration candidates from verified findings, but must keep them isolated from the active installation. Each candidate records source revision, changed files, tests, resource impact, security review, model/runtime compatibility, and rollback plan. Require reproducible CI, signed artifacts, SHA-256 verification, backup, and explicit user approval before installing any update. Failed candidates are discarded; the last known-good version remains available.

### 11.5 Evidence and user control
Expose a readable status for each capability: READY, RUNNING, PAUSED_BY_ANDROID, NEEDS_PERMISSION, RESOURCE_LIMITED, MODEL_MISSING, TEST_FAILED, or PROPOSAL_PENDING. Maintain an audit trail of task start/stop, source provenance, permission state, model/runtime version, test outcome, and user approvals. Provide pause/resume controls, data export/deletion, and clear sensor-use indicators. Do not represent simulated emotion states as subjective human feelings.

### 11.6 Release gates for autonomy
Autonomy is not considered operational until tests prove: work resumes from checkpoints after process death/reboot; scheduler respects battery/network constraints; duplicate jobs are prevented; model/runtime failures do not crash the app; sensor access is visible and permission-gated; candidate updates cannot replace the active build before approval; and all failures produce actionable diagnostics. Emulator success must be followed by device validation on RMX5566.

## 12. Implementation hardening record — 2026-11-29

The Android app implementation now treats LiteRT-LM native linkage failures and memory exhaustion as explicit runtime failures rather than allowing those errors to escape the local inference worker:
- Model-load and generation paths catch LinkageError and report a diagnosable LiteRT-LM incompatibility state.
- Model-load and generation paths catch OutOfMemoryError, close the loaded local engine/conversation, and return a resource-limited failure. GPU initialization OOM does not trigger CPU fallback, because immediately retrying a large model on CPU could worsen memory pressure.
- The user-started foreground ManaEngineService returns START_STICKY, asking Android to recreate it after process reclaim. This is best-effort only: Android background-start policy, battery controls, explicit stops, and OEM power management remain authoritative.
- Regression tests cover missing model files, inference without a loaded model, idempotent shutdown, and rejection of loads after shutdown.
- The local-model Android instrumentation test verifies the selected artifact's expected size and SHA-256 before loading it, then requests a non-empty local-only response through ManaBrainBridge with cloud disabled.

These are source changes, not yet a verified release. Their status becomes complete only after the current Gradle and emulator workflows pass. A caught Java/Kotlin error does not guarantee recovery from a native process crash, SIGSEGV, kernel OOM kill, or device-specific driver fault; those still require log-based and real-device validation.

## 13. Avatar directive implementation — 2026-11-29

The MANA Brain bridge now owns the first executable avatar decision path. After a response, the Brain-side policy selects one of the animations actually present in the current glTF asset (`Idle`, `Speaking`, `Happy`, `Playful`) and publishes one shared `ManaAvatarDirective`. The floating avatar and full-screen preview consume the directive directly; they no longer derive the animation from separate local expression rules. TTS speaking is a temporary presentation override and returns to the last Brain-selected animation.

Regression tests cover playful requests, positive greetings/thanks, explicit serious-tone suppression, and neutral requests. The current policy is deterministic and conservative; it is a first implementation, not a claim that the language model emits structured emotional decisions. Gaze direction, independent pose selection, and arbitrary gestures are not yet supported by the current glTF animation set and must not be reported as implemented until the asset rig and renderer support them.

## 14. Encrypted avatar emotion journal — implementation

The Brain-selected avatar directive is now recorded through a dedicated AES-GCM encrypted diary file at the app-private path `mana/avatar-emotions.bin`, with its own Android Keystore alias `mana.avatar.emotions.v1`. Journal writes are best-effort and must not interrupt inference. Only Brain decisions are recorded; transient TTS speaking toggles and manual preview changes are not logged as emotional events. A read-only in-app journal screen displays timestamps, selected animation, intensity, and the Brain policy reason. These are expressive UI states, not claims of subjective human feelings.