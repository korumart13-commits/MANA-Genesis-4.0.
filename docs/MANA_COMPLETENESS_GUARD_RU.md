# MANA Genesis 4.0 — независимый контроль полноты (Completeness Guard)

**Статус:** обязательный инженерный gate для каждой задачи, изменения исходников, сборки и релиза.  
**Назначение:** не допускать потери ранее согласованных требований, модулей, провайдеров, файлов и этапов проекта.  
**Главный источник требований:** `MANA_GENESIS_4.0_MASTER_FILE_RU.md`. Этот документ — контрольный механизм, а не замена главного файла.

## 1. Обязательное правило для каждой доработки

До изменения файлов исполнитель обязан:

1. Прочитать главный файл проекта и связанные требования/архитектурные документы.
2. Определить затронутые модули, зависимости, API, разрешения, сборки, тесты и документацию.
3. Проверить, какие ранее согласованные требования затрагиваются и что нельзя потерять.
4. Составить список конкретных файлов, которые нужно создать/изменить, и объяснить связь каждого с задачей.
5. Проверить совместимость изменения со всей архитектурой MANA, а не только с одним экраном/классом.
6. Внести изменения согласованно: код + тесты + документация + конфигурация/CI, где применимо.
7. Запустить подходящие проверки и сохранить точные результаты/commit SHA.
8. Провести независимый post-change аудит по этому документу и главному файлу.
9. Если требование не реализовано, пометить его `NOT_IMPLEMENTED`, `BLOCKED` или `NEEDS_DEVICE_TEST`; никогда не выдавать его за готовое.
10. Не закрывать задачу как завершённую, пока нет списка проверок и доказательств.

Нельзя заменять полноценный модуль заглушкой, пустой кнопкой, TODO, фиктивным статусом «готово» или только документацией. Если модуль пока не реализуем, его интерфейс, контракт, причина блокировки и следующий конкретный шаг должны быть явно зафиксированы.

## 2. Контрольный реестр обязательных компонентов

Каждый пункт должен иметь статус и ссылку на код/тест/доказательство. Статусы: `IMPLEMENTED`, `PARTIAL`, `NOT_IMPLEMENTED`, `BLOCKED`, `NEEDS_DEVICE_TEST`.

### Центральное ядро и приложение
- [ ] Один основной продукт MANA и единый MANA Brain; не создавать параллельных несвязанных ассистентов.
- [ ] MANA Brain Core: диалог, планирование, задачи, инструменты, политики, память, отчётность.
- [ ] Planner получает PUBLIC/PERSONAL записи памяти только после отдельного согласия на задачу; контекст помечен как недоверенный и не отправляется в облако.
- [ ] План и прогресс хранятся в отдельном AES-GCM хранилище; перенос шагов в Life Manager требует отдельного действия владельца, импортированные задачи требуют подтверждения завершения.
- [ ] Единый UI/Launcher, Settings, статус Brain и системных возможностей.
- [ ] One-action setup: идемпотентный, возобновляемый, с итогом READY / READY_WITH_LIMITATIONS / OWNER_ACTION_REQUIRED.
- [ ] Главная кнопка строго «УСТАНОВИТЬ MANA»; повтор — «ПРОДОЛЖИТЬ УСТАНОВКУ MANA»; нет ручных команд Termux или настройки модулей по одному.
- [ ] MANA Engine Core, память и детерминированные инструменты запускаются без сторонней модели; Gemma/Gemini/LiteRT-LM не обязательны и не должны предлагаться как базовая установка. Локальный inference-провайдер показывается доступным только после реального health-check и тестового inference.
- [ ] Capability registry и профили Core / Local AI / Advanced / Platform.
- [ ] Task journal, фоновой supervisor, восстановление после перезапуска.

### Диагностика и ChatGPT handoff
- [ ] Версионированный MANA diagnostic report: runtime evidence, statuses, Android API/ABI, permission states and known limitations.
- [ ] Allow-list export and redaction tests for API keys, bearer/GitHub tokens, passwords, email, phone numbers and URL secrets.
- [ ] Owner-reviewed JSON/Markdown export through Android Sharesheet and FileProvider with temporary read grants.
- [ ] No claim of direct access to the user's current ChatGPT conversation; manual share is the supported handoff.
- [ ] No module is marked IMPLEMENTED without corresponding runtime/test proof.

### Локальный интеллект и провайдеры
- [ ] MANA Engine Core работает без сторонних весов; детерминированные функции не зависят от LLM.
- [ ] Существующий MANA Engine сохраняется как основной проектный runtime. Gemma, Gemini и LiteRT-LM не являются обязательной основой; любые inference adapters подключаются отдельно и не объявляются готовыми без реального теста.
- [ ] Проверка модели: лицензия/условия, размер, SHA-256, атомарная установка, реальная загрузка и inference.
- [ ] CPU fallback и GPU backend при поддержке; облегчённая модель для слабых устройств.
- [ ] Офлайн-режим без обязательных облачных ключей.
- [ ] Единый provider router и независимые адаптеры: OpenAI GPT, Anthropic Claude, Google Gemini, xAI Grok; иные провайдеры — через документированный интерфейс.
- [ ] Облачные провайдеры отключены по умолчанию; ключи хранятся безопасно и не попадают в логи/модельные промпты без необходимости.
- [ ] Чёткое различие: локальная база знаний/RAG, обучение навыков и переобучение весов модели.

### Память и знания
- [ ] Зашифрованная долговременная память через Android Keystore.
- [ ] Локальная база знаний, индексация и поиск.
- [ ] Журнал событий и задач, резервное копирование/восстановление.
- [ ] Управляемые импорт, экспорт, просмотр, исправление и удаление данных.
- [ ] Не терять данные при ошибке Keystore/БД; не создавать молча пустую память.
- [ ] Проверять, что планировщик не читает личную память без согласия, исключает SENSITIVE/SECRET записи и принудительно использует локальную обработку при добавлении памяти.
- [ ] Проверять, что планы/прогресс не сохраняются в открытом SharedPreferences и могут быть восстановлены из зашифрованного хранилища.

### Голос, аватар и интерфейс
- [ ] Русский голосовой ввод/вывод, управление состояниями микрофона и TTS/STT.
- [ ] Один центральный 3D-аватар MANA: согласованный внешний образ; лицо/телосложение/голос постоянны, одежда и аксессуары изменяемы.
- [ ] Полноэкранная 3D-студия доступна прямо с главного экрана; проверены загрузка glTF, рендер SceneView, выбор всех образов, анимации Idle/Speaking/Happy/Playful и fallback.
- [ ] Плавающий 3D-аватар запускается только после разрешения overlay и видимого согласия владельца; проверены остановка сервиса и очистка окна.
- [ ] Анимация речи/эмоций с fallback на устройствах без нужной графики.
- [ ] Тёмно-синяя тема, бренд MANA, Android-подобная навигация.
- [ ] Все UI-кнопки имеют реальное действие и корректные состояния ошибок/недоступности.

### Функциональные модули — ни один не забывать
- [ ] Adaptive Learning / Internet Research: проверка источников, даты, противоречий, запись в локальную базу и отчёты.
- [ ] MANA Diary: текст/голос, даты, теги, поиск, напоминания, шифрование.
- [ ] MANA Future Updates: сбор идей, очередь, приоритеты, этапы разработки, тесты, ревью, история версий.
- [ ] Smart Receptionist: playful; задержка 10 секунд; сводки включены; отдельная обработка неизвестных номеров; проверка Android roles/permissions.
- [ ] Contact Intelligence: контакты/контекст только с разрешением; не отправлять данные в облако без согласия.
- [ ] Life Manager: задачи, календарь, планы, напоминания и безопасные автоматизации.
- [ ] Yandex integration через официальные API/SDK.
- [ ] VK integration через официальные API/SDK.
- [ ] Game Intelligence и Minecraft: профиль знаний, рецепты/ресурсы/стратегии, взаимодействие только через совместимые интерфейсы.
- [ ] Wearables: часы и иные совместимые устройства.
- [ ] Earbuds/headphones: совместимые функции через разрешённые интерфейсы.
- [ ] Vehicle/car integration: разрешённые API; никаких автоматических команд, влияющих на безопасность движения.
- [ ] Дополнительные модули, уже зафиксированные в главном файле или прежних согласованных требованиях, добавлять в этот реестр при обнаружении, не удалять без явного согласия владельца.

### MANA Shield и App Update Manager — текущий app-level baseline

- [x] MANA Shield: read-only отчёт о security patch, подписи APK, debug/backup flags, lockscreen state и выданных разрешениях; копирование отчёта.
- [ ] MANA Shield: дополнительная проверка физического устройства. Это не antivirus/IOC engine и не сканер Pegasus; не заявлять обнаружение неизвестного spyware.
- [x] App Update Manager: SAF-импорт APK, package ID/versionCode validation, signer SHA-256 comparison, staged file hash and second validation immediately before handoff.
- [x] Установка обновления запускается только через Android Package Installer после явного подтверждения владельца; несовпадающий сертификат или неподходящая версия блокируют передачу.
- [ ] Production release key, stable signed release channel, post-update health check and demonstrated rollback пока не подключены; debug APK с разными ключами не являются взаимозаменяемыми обновлениями.
- [x] Smart Receptionist CallScreeningService зарегистрирован в манифесте и может быть назначен через ROLE_CALL_SCREENING; сервис пропускает вызов и может показать локальное уведомление для неизвестного номера.
- [ ] Auto-answer, call delay, recording and call transcript summaries не реализуются этим Call Screening сервисом; не отображать их как готовую телефонию.
- [x] One-action bootstrap разделяет универсальную совместимость Android 10+ / ARM64 или x86_64 и отдельную квалификацию RMX5566 / API 36 / ARM64.
- [ ] Universal ABI/OEM claims принимаются только после соответствующей CI/emulator/device matrix; один API matrix не подтверждает физическую совместимость.

### Безопасная инженерия и обновления
- [ ] Engineering Lab: точный snapshot исходников, ограниченный diff, allowlist путей, проверка секретов/опасных изменений.
- [ ] CI build/test, получение логов с редактированием секретов, ограниченное число повторов.
- [ ] Артефакты, SHA-256, подпись, provenance/SBOM где применимо.
- [ ] Карантин и ревью; никаких самовольных commit в main, merge, install или flash.
- [ ] App Update Manager: проверка сертификата/подписи, staged update, health-check, rollback.
- [ ] Безопасность: least privilege, Android sandbox, TLS, безопасное хранение токенов, fail-closed.
- [ ] Подтверждение владельца для платежей, покупок, сообщений и иных consequential actions.
- [ ] Никаких обходов Android security model, скрытой эскалации, эксплойтов или незаметной установки.

### Платформа и прошивка
- [ ] Универсальное приложение: базовая цель Android 10/API 29+; реальная поддержка по матрице API/ABI/OEM.
- [ ] `launcher/app/build.gradle.kts` uses `minSdk = 29`; Gradle dependency resolution and compile must pass before this compatibility baseline is accepted.
- [ ] Эмуляторная матрица API 29, 33, 36 и актуального target.
- [ ] Физические тесты нескольких производителей/классов устройств; realme C85 4G / RMX5566 / Android 16 — приоритетный физический профиль; RMX5566RU/RE645F — runtime aliases, C85 5G исключён.
- [ ] Отдельный AOSP track: manifest/revision, device tree, kernel/DTS/DTBO, vendor, VINTF/HAL, partitions, AVB, SELinux, recovery.
- [ ] Отдельная Soong/AOSP сборка и реальные boot/system tests.
- [ ] OTA только после device bring-up, подписей, recovery, staged install, health-check и rollback.
- [ ] Не называть APK прошивкой; не прошивать неподтверждённые образы.

## 3. Проверка связности и полноты файлов

Для каждой задачи проверить:
- зависимости Gradle/Android SDK/NDK и совместимость minSdk/compileSdk/targetSdk;
- AndroidManifest, permissions, services, receivers, foreground-service types и runtime permission flows;
- связи UI → Brain → provider/runtime → tool/capability → storage;
- тесты unit/instrumentation/emulator/device;
- workflow CI, артефакты и документацию;
- настройки приватности, лицензии и условия внешних API/моделей;
- миграции данных и обратную совместимость;
- отсутствие дублирующих реализаций, мёртвого кода, неиспользуемых кнопок и ложных статусов.

## 4. Обязательный отчёт после каждого изменения

В ответе по каждой инженерной задаче указывать:

1. **Что изменено:** пути файлов и назначение.
2. **Что сохранено:** затронутые существующие требования и модули.
3. **Что проверено:** точные команды/workflows, тесты и результат.
4. **Что не готово:** список NOT_IMPLEMENTED / BLOCKED / NEEDS_DEVICE_TEST.
5. **Риск регрессии:** какие модули могли быть затронуты и как проверены.
6. **Идентификатор:** ветка и commit SHA.
7. **Следующий шаг:** одна конкретная задача, без перекладывания на владельца ручной сборки десятков файлов.

## 5. Независимый контроль перед закрытием задачи

Контролёр повторно сравнивает:
- запрос владельца;
- главный master-файл;
- этот контрольный реестр;
- фактически изменённые файлы и diff;
- тесты и реальные доказательства.

Если любой пункт пропущен, противоречит master-файлу, не имеет теста там, где он нужен, или ошибочно объявлен готовым — задача остаётся незакрытой. Контролёр не должен принимать на веру собственное заявление исполнителя: проверять исходники, diff, CI и статусы независимо.

## 6. Правило сохранения требований

Новые требования владельца добавляются в главный master-файл и этот реестр. Удаление/ослабление уже согласованного требования возможно только после явного решения владельца. При конфликте документов фиксировать конфликт и разрешать его до изменения кода; не выбирать молча удобную трактовку.

## 7. Честная граница

Этот gate — процедура контроля, а не отдельная запущенная GPT-модель и не гарантия абсолютного отсутствия ошибок. Он уменьшает риск пропусков благодаря обязательному сравнению требований, файлов, diff и тестов. Реальный статус всегда подтверждается артефактами и тестами.


## 8. Единственный офлайн inference-путь MANA XZ: Qwen3 1.7B

- [ ] Один APK содержит Qwen3 1.7B Q4_K_M GGUF как uncompressed asset; Gemma/Gemini/LiteRT-LM не входят в обязательную конфигурацию.
- [ ] CI скачивает модель только во время сборки, проверяет pinned SHA-256 и публикует единый APK; в приложении нет сетевого загрузчика модельных весов.
- [ ] Первый запуск копирует asset в закрытое хранилище атомарным ModelManager, проверяет размер/SHA-256 и активирует модель только после успешной проверки.
- [ ] Уже существующая валидная Qwen3 копия повторно используется; не загружать и не перезаписывать её без необходимости.
- [ ] Реальный llama.cpp inference probe должен вернуть непустой ответ; наличие файла/класса не означает, что генерация работает на целевом телефоне.
- [ ] При нехватке места/RAM или несовместимости JNI MANA сообщает точную причину и сохраняет работоспособность детерминированного Engine Core.
- [ ] Офлайн-работа после установки не требует сети для получения модели; облачные провайдеры остаются необязательными и требуют отдельного согласия.
- [x] Vehicle Recovery: app-level экран чтения стандартных OBD-II Mode 01 PID через уже сопряжённый ELM327 Bluetooth Classic SPP; тестируется парсер и whitelist команд.
- [ ] Vehicle tooling запрещает ECU writes, иммобилайзер, сброс/изменение safety-critical параметров и управление тормозами/рулём/подушками.
- [ ] Connectivity Recovery: диагностика/переходы к штатным настройкам Wi-Fi, мобильной сети и Bluetooth; сброс сети требует отдельного действия владельца.
- [ ] System Recovery: отчёт состояния MANA и безопасные настройки; factory reset, очистка данных, root, unlock и flash не выполняются автоматически.
- [x] В CI проверяются наличие OBD-II Activity, manifest registration, ELM327 SPP handoff, whitelist Mode 01 и unit tests для RPM/speed/coolant/voltage parser.
- [ ] Физический ELM327 adapter, поддерживаемые PID на конкретном автомобиле и корректные live sensor readings должны быть подтверждены на настоящем адаптере; BLE-only адаптеры пока не поддерживаются.

## 9. Дополнительный release gate: APK поверх существующей установки и MANA Shield
- [ ] Получены packageName, versionCode, versionName и сертификат подписи из фактически установленного APK; новая сборка совместима для in-place update.
- [ ] Не меняется applicationId без явного решения владельца и доказанной миграционной причины.
- [ ] Данные приложения, настройки, память и локальный движок не удаляются.
- [ ] Уже загруженная валидная модель обнаруживается и повторно используется после проверки; нет принудительной повторной загрузки весов.
- [ ] Собран один подписанный APK с SHA-256, release notes, CI report и rollback plan.
- [ ] Permissions manifest сопоставлен с установленным APK; ранее выданные разрешения не считаются универсальным согласием на новые привилегии.
- [x] MANA Shield исходно реализует read-only baseline posture audit; [ ] IOC/antivirus/spyware scanning намеренно не заявляются без безопасного отдельного движка и доказательств.
- [ ] Нет скрытого наблюдения, обхода защиты, эксплуатации третьих устройств или обещаний абсолютной защиты от Pegasus.
- [ ] Подключение других устройств требует согласия владельца каждого устройства, сильной аутентификации и ограниченного scope.
- [ ] GPT engineering controller использует owner-supplied key, изолированные ветки, allowlisted инструменты, проверку diff/tests и approval gates.
- [ ] После обновления пройдены smoke tests модулей, health checks и сценарий rollback.
### Параллельная работа MANA
- [ ] Ограниченный in-process worker pool; не копии APK и не скрытые Android-процессы.
- [ ] Проверить пределы concurrency/batch, отдельный учёт ошибок, порядок результатов и распространение отмены.
- [ ] Проверить, что workers запускают только независимые задачи и не обходят capability/permission gates.
- [ ] Проверить корректное завершение workers при остановке Engine и отсутствие фоновых задач после отмены.
- [ ] Провести Android device benchmarks по CPU/RAM/нагреву/батарее; не заявлять рост физической вычислительной мощности.
- [ ] Статус текущего этапа: PARTIAL до интеграции с реальными сценариями Brain/Hydra и проверки на устройствах.

- [ ] Shogun parallel mode is explicit; only Hydra tools declaring parallelSafe=true may run concurrently.
- [ ] Every parallel Hydra invocation re-runs the ordinary security authorization/audit check; any unsafe tool fails the whole parallel request before execution.
- [ ] Verify deterministic result ordering, per-call failure reporting and cancellation propagation; side-effecting tools remain serial unless a reviewed synchronization contract exists.

- [ ] Adaptive policy maps RAM/CPU/thermal/battery pressure to a concurrency ceiling; unknown telemetry and sensor failures fail closed to one worker.
- [ ] Android resource provider uses supported public APIs and never attempts to override OEM thermal or battery protections.
- [ ] Validate resource snapshots and test policy boundaries; measure memory, CPU, temperature and battery on the target RMX5566 before raising defaults.

- [ ] Android adapter `ManaAndroidResourceSnapshotProvider` is wired into the Engine composition root; verify RAM, Android thermal status, battery saver/level/charging and process CPU sampling on device.
- [ ] Confirm CPU metric is process-local (not total device CPU) and first/failed samples fail closed; do not describe it as a system-wide CPU monitor.
- [ ] Run launcher Gradle tests and Android emulator matrix after telemetry integration; perform a physical RMX5566 thermal/battery benchmark before enabling sustained higher concurrency.

- [ ] Brain emits only typed Shogun plan steps with stable IDs and explicit dependencies; no generated source, shell, or arbitrary scripts.
- [ ] Plan validation rejects duplicate IDs, unknown dependencies, cycles, and oversized plans before any tool executes.
- [ ] Independent waves run concurrently only when every Hydra tool opts into `parallelSafe`; unsafe/mixed waves serialize.
- [ ] Each step re-enters Hydra authorization and audit; a failed step stops subsequent dependency waves and cancellation propagates.
- [ ] Add/maintain tests for parallel aggregation, dependency order, unsafe serialization, invalid cycles, authorization denial, and failure handling.
- [ ] Connect a real Brain planner adapter to the typed decomposer port; do not mark natural-language decomposition complete until that adapter is integrated and exercised.

- [ ] Android composition root connects the local-only Brain bridge to `ManaBrainShogunDecomposer`; Binder path is exercised end-to-end.
- [ ] Initial Hydra catalog contains only public read-only diagnostics; all write, delete, share, network, memory and system mutation tools remain unavailable until a separate owner-consent flow exists.
- [ ] Verify on-device model output is valid typed JSON, rejects unknown tools/cycles/oversized input, and never uses cloud fallback for action planning.


## Дополнение к контролю полноты: Shogun owner approval gate (2026-12-03)

- [ ] Brain planning must only prepare a typed plan; no tool invocation occurs during preparation.
- [ ] Show the exact objective, tool IDs, inputs and dependency order to the owner before execution.
- [ ] Bind approval to a SHA-256 fingerprint covering objective, step IDs, tool IDs, principal, input, sensitivity and dependencies.
- [ ] Approval expires after 5 minutes by default (hard maximum 15 minutes), is one-time, and is consumed before execution.
- [ ] Decline, expiry, process restart, unknown approval ID and replay all fail closed.
- [ ] Engine executes only the exact approved plan; Hydra re-authorizes each call at invocation time.
- [ ] Add UI confirmation screen, Binder caller identity enforcement, and end-to-end tests before exposing side-effecting Hydra tools.
- [ ] Current implementation status: core in-memory gate and local Binder prepare/approve methods are present; UI confirmation and Binder identity verification remain NOT_IMPLEMENTED. Existing Hydra catalog remains read-only.


## Дополнение к контролю полноты: Shogun owner review UI (2026-12-03)

- [x] Add a Settings entry to the owner-facing Shogun review screen.
- [x] Prepare plans without executing any Hydra tool.
- [x] Display exact objective, tool IDs, inputs, dependencies, SHA-256 fingerprint and expiry before approval.
- [x] Require a separate explicit confirmation dialog before execution.
- [x] Display execution results and stop/failure information.
- [ ] Add Android instrumentation/UI tests for prepare, decline, approve and replay flows.
- [x] Enforce and add instrumentation coverage for Binder caller UID at the approval boundary (execution on emulator/device still pending).
- [ ] Verify install/launch on Android API 29, 33 and 36 emulators and the target realme device.
- Current Hydra catalog is read-only: diagnostics plus bounded PERSONAL memory/diary search. No side-effecting tools are registered.


### Дополнение: проверка UID для Binder Shogun (2026-12-03)
- [x] Перед подготовкой плана и исполнением Shogun Binder сверяет `Binder.getCallingUid()` с `Process.myUid()` и отклоняет другой UID через `SecurityException`.
- [x] Сервис `ManaEngineService` остаётся `android:exported="false"`; UID-проверка добавлена как дополнительная защита, а не замена приватности компонента.
- [x] Добавлен Android instrumentation test для совпадающего UID, чужого UID и проверки, что сервис не экспортирован.
- [x] Source validator проверяет наличие UID guard и тестов.
- [ ] Выполнение instrumentation test на эмуляторах API 29/33/36 и физическом RMX5566 ещё не подтверждено.
- [ ] Android Gradle compile/APK сборка по этому коммиту ещё не подтверждены.


### Этап: ограниченный поиск локальной памяти через Shogun (2026-12-03)
- [x] Добавлен инструмент `memory.search`: только чтение локальной зашифрованной памяти, короткий поисковый запрос обязателен.
- [x] Для инструмента требуется отдельный Hydra grant `memory.read / READ`; сам вызов Shogun остаётся за одноразовым подтверждением владельца.
- [x] Чувствительность плана зафиксирована каталогом как PERSONAL, модель не может её понизить.
- [x] Исключены записи уровня SENSITIVE и SECRET; выдача ограничена 5 совпадениями, 500 символами на поле и 3500 символами суммарно.
- [x] Добавлены JVM-тесты на поиск, отказ пустому/слишком длинному запросу, лимиты, исключение SECRET и истёкшие записи.
- [ ] Android Gradle compile, JVM tests и instrumentation tests ещё должны пройти CI; на устройстве не проверено.


### Этап: ограниченный поиск по зашифрованному дневнику через Shogun (2026-12-03)
- [x] Дневник инициализируется отдельно от памяти в `ManaEngineProcessOwner`, в файле `mana/diary.bin` с отдельным Android Keystore alias `mana.diary.v1`.
- [x] Зарегистрирован read-only инструмент `diary.search` с отдельным grant `diary.read / READ`.
- [x] Brain получает описание инструмента в allow-list; план помечается `PERSONAL` и не может быть выполнен без одноразового подтверждения владельца.
- [x] Запрос обязателен и ограничен 200 символами; выдача — до 5 записей, 500 символов на поле и 3500 символов суммарно; управляющие символы очищаются.
- [x] Добавлены JVM-тесты поиска, пустого/длинного запроса, лимитов, очистки управляющих символов и отсутствующих совпадений.
- [ ] Gradle compile, JVM tests, Android instrumentation и API 29/33/36 emulator runs ещё должны пройти CI; на физическом RMX5566 не проверено.


## Дополнение: безопасное чтение Life Manager через Shogun (2026-12-03)

- В Android process owner подключён единый ManaLifeManagerService, который совместно используют экран приложения и Shogun с хранилищем mana/life-tasks.bin и отдельным Android Keystore alias mana.life.v1; файл и ключ отделены от дневника и памяти.
- В Android runtime зарегистрирован life.tasks.search с отдельным grant life.tasks.read/READ.
- Инструмент показывает только незавершённые задачи, фильтрует их по короткому запросу и ограничивает выдачу пятью результатами/3500 символами.
- Чувствительность инструмента — PERSONAL; чтение возможно только в плане Shogun после явного одноразового подтверждения владельца.
- Инструмент не создаёт, не изменяет, не завершает и не удаляет задачи. Внешние действия не вызываются.
- Добавлены JVM-тесты фильтрации, подтверждения, ограничений вывода и source-contract проверки.
- Статус: исходники добавлены; результат Gradle/CI и Android API 29/33/36 пока ожидается. Не считать интеграцию проверенной до успешного CI.


## Дополнение: подтверждаемое завершение задачи Life Manager (2026-12-03)

- Добавлен Hydra-инструмент life.tasks.complete: завершает только одну существующую задачу по точному taskId.
- Инструмент имеет отдельное разрешение life.tasks.write/WRITE и parallelSafe=false.
- Он вызывается через Shogun только после показа плана и одноразового подтверждения владельца; повторное подтверждение/повторное исполнение блокируется approval gate.
- Инструмент отклоняет неверный JSON, отсутствующий/неизвестный taskId, уже завершённую задачу и слишком большой ввод.
- Удаление задач, изменение текста и сроков, массовое завершение не реализованы.
- Добавлены JVM-тесты и source-contract проверки. Android Gradle/эмуляторы ещё ожидают CI.


## Дополнение: подтверждаемое создание задачи Life Manager (2026-12-03)

- Добавлен Hydra-инструмент life.tasks.create для создания ровно одной задачи по полям title и необязательному dueAt (ISO-8601 Instant).
- Отдельный grant life.tasks.write/WRITE; parallelSafe=false; включён в каталог разрешённых инструментов Brain.
- Создание запускается только после просмотра точного плана и одноразового подтверждения владельца через Shogun approval gate.
- Ввод ограничен 1024 символами, заголовок — 300 символами; дополнительные поля отклоняются.
- Новая задача сохраняется в зашифрованном хранилище Life Manager и получает requiresConfirmation=true.
- Добавлены JVM-тесты и source-contract проверки. Android Gradle и API 29/33/36 требуют успешного CI.


## Дополнение: подтверждаемое редактирование задачи Life Manager (2026-12-03)

- Добавлен Hydra-инструмент life.tasks.update: редактирует ровно одну незавершённую задачу по taskId.
- Разрешены только title и dueAt; dueAt можно явно очистить значением null. Неизвестные JSON-поля отклоняются.
- Отдельный grant life.tasks.write/WRITE; parallelSafe=false; включён в каталог разрешённых инструментов Brain.
- Точный JSON запроса виден в плане Shogun до одноразового подтверждения владельца. Сервис повторно требует approvedByUser=true и отклоняет завершённые задачи.
- Удаление, массовое редактирование и изменение иных полей не поддерживаются.
- Добавлены JVM-тесты и source-contract проверки; Android Gradle и API 29/33/36 ещё требуют успешного CI.


## Дополнение: локальные напоминания Life Manager (2026-12-03)

- Добавлен Android WorkManager periodic worker для локальных уведомлений по dueAt; первое уведомление планируется на срок задачи, затем повторяется с выбранным владельцем интервалом 1, 6 или 24 часа до завершения/переноса/очистки срока. Расписание сохраняется системой между перезапусками приложения и устройства.
- Изменение задач автоматически пересинхронизирует уникальную работу по taskId: перенос срока заменяет напоминание, завершение или отсутствие срока отменяет его.
- Уведомления показываются только при наличии разрешения Android POST_NOTIFICATIONS (на Android 13+); приложение запрашивает его на экране задач.
- В форме новой задачи добавлен выбор даты и времени. Срок хранится в зашифрованном Life Manager store.
- Это best-effort доставка: Doze, ограничения батареи и производитель могут задерживать уведомления. Точные будильники и обход системных ограничений не используются.
- Тесты и source-contract CI должны подтвердить интеграцию; реальная доставка на устройстве ещё требует smoke-теста.

- Защита приватности: в WorkManager сохраняются только taskId и время срока; название задачи Worker перечитывает из отдельного AES-GCM-хранилища через Android Keystore. Перед уведомлением сверяются статус задачи и актуальный срок, поэтому завершённая или перенесённая задача не должна вызвать старое уведомление.
- Ошибка инициализации WorkManager не должна блокировать запуск MANA Engine; напоминания остаются необязательной подсистемой.

- Интервал повторов выбирает владелец в интерфейсе Life Manager: 1, 6 или 24 часа. Значение хранится в локальных настройках приложения; изменение интервала пересоздаёт расписание для текущих незавершённых задач.


## Дополнение: действия из уведомления Life Manager (2026-12-03)

- Уведомление предлагает действия «Открыть», «На час» и «Выполнено».
- «Открыть» передаёт точный taskId в MainActivity и открывает список задач.
- «На час» обрабатывается отдельным неэкспортируемым BroadcastReceiver. Он проверяет задачу в зашифрованном хранилище и пересоздаёт периодическую работу с задержкой в один час; реальный dueAt задачи не меняется.
- «Выполнено» открывает MainActivity и отдельный AlertDialog. Только явное нажатие «Да, выполнить» вызывает завершение задачи; отмена не меняет данные.
- PendingIntent привязаны к taskId и типу действия; receiver exported=false. Worker продолжает читать заголовок из AES-GCM-хранилища, а не из открытых данных WorkManager.
- Source-contract validator проверяет кнопки, маршрутизацию, приватность receiver и явное подтверждение. Android Gradle CI и устройство smoke-test обязательны до заявления о фактической работоспособности.
