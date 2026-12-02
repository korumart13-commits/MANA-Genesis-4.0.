# MANA Genesis 4.0 — автономный инженерный аудит

Дата: 2026-11-28  
Ветка: `chatgpt/mana-asi-rmx5566-one-action-setup`  
PR: [#22](https://github.com/korumart13-commits/MANA-Genesis-4.0./pull/22)  
Проверенный кодовый снимок после исправлений: `fc6795a20847da9dc48e4b176f767e508bbdb0d2`  
Последний документальный снимок перед созданием этого журнала: `57318e9c80aa1b7f6c3fbdd457c09c80cdcf9035`

## Что проверено

Перед аудитом прочитаны `MANA_GENESIS_4.0_MASTER_FILE_RU.md` и `docs/MANA_COMPLETENESS_GUARD_RU.md`. Проверены PR #22, полный список изменённых файлов, ключевые Android/Brain/Core исходники, инженерный workflow, связанные тесты и актуальные GitHub Actions. `main` не изменялся, PR не объединялся и не закрывался.

## Исправления этого аудита

- **Model bootstrap:** добавлена очередь общих callback-ов для параллельных вызовов Engine/UI/Bridge. Отсутствие проверенной модели теперь возвращается как явный результат, а не как тихий выход из фонового потока. Это позволяет UI показать владельцу условия Gemma и запросить отдельное согласие. Добавлены JVM unit-тесты очереди.
- **Завершение загрузки модели:** MainActivity теперь слушает системное событие DownloadManager и автоматически пытается активировать модель после завершения загрузки; событие фильтруется по ID именно MANA-загрузки, повторная загрузка блокируется флагом.
- **Сохранность отчёта:** отчёт one-action setup публикуется через atomic replace с безопасным fallback; старый отчёт больше не удаляется заранее перед попыткой переименования.
- **Честный статус:** экран после bootstrap теперь говорит о завершении базовой подготовки, а не о полной готовности MANA; отдельно указывает, что модель, разрешения и внешние интеграции могут требовать действий владельца.
- **CI hardening:** job, который применяет и исполняет предлагаемый patch в Gradle/tests, оставлен с `contents: read`. `id-token: write` и `attestations: write` перенесены в отдельный post-test job, который только скачивает готовый артефакт и не исполняет изменённый код. Документация обновлена.
- **Сохранение требований:** Google ecosystem services (Calendar, Maps, Search, Drive/files и продуктивные сервисы через официальные API/OAuth) добавлены в master и completeness guard отдельно от Google Gemini AI provider.
- **README:** устранено противоречие, будто MANA поддерживает только RMX5566; теперь указаны Android 10/API 29+ как цель приложения и RMX5566RU/RE645F как первый тестовый профиль.

Основные commits исправлений: `4e74dabe`, `2db8b62b`, `c9e526e8`, `1fa42225`, `fd4e17de`, `2c28f136`, `34e1c129`, `6a8a935b`, `788cabc3`, `8a1c47b7`, `bd0b067c`, `b32c03d2`, `fc6795a2`, `57318e9c`.

## CI evidence

Для промежуточного кодового снимка `788cabc3da96db75019c216cde9152ffdb0483b6` завершились успешно:
- [MANA Brain Engine — JVM verification](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125053080)
- [MANA llama.cpp JNI — Android ARM64 build](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125053032)
- [Soong and Binder integration contract](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125053067)
- [MANA Engineering CI](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125053060)

Для проверки hardening workflow:
- Первичный run `46124755303` завершился ошибкой только на записи machine-readable diagnostics и загрузке этого отчёта. Причина была в shell escaping в YAML.
- После исправления escaping [push run `46124835779`](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46124835779) прошёл полностью, включая отдельный OIDC provenance-attestation job.
- [PR run `46125268933`](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125268933) прошёл validation, JVM tests и JAR build; attestation был корректно пропущен для pull_request.

Для более позднего кодового снимка `fc6795a20847da9dc48e4b176f767e508bbdb0d2` на момент последней проверки:
- [JNI ARM64 build `46125402757`](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125402757) — **success**.
- [OS Core JVM `46125402705`](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125402705) — **success**.
- [Microworld Core JVM `46125402742`](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125402742) — **success**.
- [Launcher Gradle `46125398366`](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125398366) — **in progress**, сейчас собирает unsigned release APK для последующей AOSP platform signing.
- [Android API 36 smoke `46125398394`](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125398394) — **in progress** на шаге emulator install/launch; API 29 и 33 ещё queued.
- Brain Engine `46125402770`, Engineering CI `46125402745` и emulator install/launch matrix `46125398361` — **queued**. Дублирующие PR runs для части workflow были cancelled при одновременных push/PR запусках, это не считается тестовым провалом.
- После создания audit log запуски на документальном head `982b5b6366e7d765a1df4e63da132c294fb5d367` были queued; после обновления CI-раздела новые запуски для head `21bdfad1b4ab73e680813fade62bbb15fc4bd57d` тоже начались: OS Core JVM `46125765603` — **in progress**, остальные соответствующие runs пока **queued**.
- Успех промежуточного SHA не выдаётся за успех последнего снимка; актуальные queued/in-progress проверки должны завершиться. Отдельно: unsigned APK не является обычным installable release APK или прошивкой.

## Матрица реального статуса

Статус означает наличие исходников/контракта, а не подтверждённую работу на телефоне.

| Компонент | Статус | Фактическая граница |
|---|---|---|
| MANA Brain | PARTIAL | Есть единый local-first router и Android composition root; физический inference на целевом телефоне не подтверждён |
| LiteRT-LM / Gemma 4 E2B | PARTIAL / NEEDS_DEVICE_TEST | Есть настоящий Engine/Conversation runtime, каталог, согласие, size/SHA проверки; модель не поставляется в APK и не проверена на RMX5566 |
| OpenAI / Claude / Gemini / Grok | PARTIAL | Адаптеры присутствуют; API-ключи владельца не подключены и live API-запросы не проверены |
| Локальная память и знания | PARTIAL | AES-GCM/Keystore-backed хранилища и поиск есть в исходниках; физическая миграция/восстановление не проверены |
| Diary | PARTIAL | Зашифрованные CRUD/search сервисы есть; полный runtime сценарий на телефоне не проверен |
| Voice / avatar | PARTIAL / NEEDS_DEVICE_TEST | Есть voice/UI/3D компоненты; качество, разрешения и производительность на RMX5566 не проверены |
| Adaptive Learning | PARTIAL | Периодический поиск по темам владельца через Yandex Search; это не переобучение весов и не широкое автономное обучение |
| Future Updates | PARTIAL | Зашифрованный inbox идей и ручной журнал этапов; экран сам не собирает и не устанавливает обновления |
| Smart Receptionist | BLOCKED | Есть только policy object; реальное call screening/answering и двусторонний разговор не реализованы и зависят от Android/OEM telephony roles |
| Contact Intelligence | PARTIAL | Локальный PhoneLookup с READ_CONTACTS; более широкая аналитика истории звонков не реализована |
| Life Manager | PARTIAL | Локальный task CRUD; календарь, полноценные напоминания и внешние автоматизации не подключены |
| Yandex | PARTIAL | Официальные AI Studio/Search adapters; аккаунт, ключи и оплачиваемые запросы владельца не проверены |
| VK | PARTIAL | Только read-only `users.get` / `wall.get`; аккаунт и токен не проверены |
| Google services | NOT_IMPLEMENTED | Требование сохранено; Calendar/Maps/Drive/Search service connectors ещё отсутствуют. Gemini model adapter — отдельная функция |
| Game Intelligence / Minecraft | PARTIAL | Есть session monitor и adapter contract; реального Minecraft adapter/world control нет |
| Wearables / earbuds / vehicle | PARTIAL | Экран показывает уже сопряжённые Bluetooth-устройства и открывает системные настройки; device-specific control APIs не реализованы |
| One-action setup | PARTIAL | Профиль, encrypted checkpoint, WorkManager и продолжение запуска есть; это не полная активация всех модулей и не отменяет системных согласий |
| Self-development | PARTIAL / BLOCKED | Patch policy, bounded repair loop и CI есть; live dispatch из APK заблокирован до появления workflow на default branch и настройки владельцем repo token |
| AOSP / ROM / OTA / Recovery | BLOCKED | Есть source contracts, Soong/Binder scaffolding и fail-closed OTA gate; нет полного AOSP build, RMX5566 device tree, matching kernel/vendor/VINTF/HAL, подписанного ROM, boot/rollback/OTA испытаний |

## Оставшиеся блокеры

1. `.github/workflows/mana-engineering-pipeline.yml` присутствует только в feature branch; запрос файла на default branch `main` вернул 404. GitHub не разрешит app-originated `workflow_dispatch`, пока workflow не появится в default branch. Этот аудит не меняет `main` и не объединяет PR.
2. Установленный APK ещё не получил repository-scoped GitHub token владельца. Токен нельзя передавать в чат или коммитить.
3. Нет физического доказательства установки APK и работы локальной Gemma на RMX5566RU/RE645F.
4. Нет квалифицированного AOSP build host и полного device-specific source set для прошивки/OTA.
5. Внешние агенты OpenHands/Codex/Copilot/Claude Code не подключены к репозиторию как независимые исполнители; pinned Open Jarvis и Nyral — исследовательские submodules, не запущенная команда агентов.

## Следующий инженерный шаг

Дождаться завершения CI для `fc6795a20847da9dc48e4b176f767e508bbdb0d2`; исправлять только конкретные ошибки, найденные в этих runs. После зелёной Android сборки получить проверяемый APK artifact, затем отдельно проверить установку и локальный inference на физическом RMX5566. Workflow dispatch остаётся заблокирован до owner-approved попадания workflow в `main`.


## Аудит 2026-11-29 — исправление Android smoke test и согласование спецификации

Проверенный кодовый снимок: `973a4561889a5e03f69457ddce6dc197308939fe`. Перед этой проверкой повторно прочитаны `MANA_GENESIS_4.0_MASTER_FILE_RU.md` и `docs/MANA_COMPLETENESS_GUARD_RU.md`. PR #22 остаётся открытым draft; `main` не менялся, merge/close не выполнялись.

### Найденные проблемы

- Для предыдущего снимка `1f6063991a978e1a3cb9271c7a0434af6e6b5017` 8 основных CI-проверок завершились успешно: Brain CI, Brain Engine JVM, Microworld JVM, Engineering CI, JNI ARM64, OS Core JVM, Soong/Binder и Launcher Gradle.
- [Universal Android Smoke Test run 46125828195](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46125828195) завершился ошибкой на всех трёх API:
  - API 29 и API 33: сборка APK и unit tests прошли, но `adb install` завершился `Failure calling service package: Broken pipe (32)`.
  - API 36: APK установился, приложение было запущено и процесс MANA наблюдался; тест ошибочно завершился из-за системных падений `droid.bluetooth` (`bt_stack_manage`), которые прежний grep принимал за падение MANA.
- Обнаружено противоречие в документации о первичном Android runtime: master-файл и фактический Android-код используют LiteRT-LM как основной runtime, а два вторичных документа ошибочно называли llama.cpp основным. Исправлено без удаления llama.cpp JNI build: llama.cpp оставлен экспериментальным/вторичным до сравнительных тестов и явного изменения master.
- В описании и UI использовалось неподтверждённое розничное название C85 4G. В других материалах есть упоминание C85 5G на Dimensity 6300 как другого аппаратного профиля. Название C85 4G/5G не используется как доказательство; профиль RMX5566RU/RE645F определяется только runtime Build-полями и fingerprint.

### Изменения этого аудита

- `tools/mana_emulator_smoke.sh`:
  - проверяет готовность Package Manager после `sys.boot_completed`;
  - использует `adb install --no-streaming -r` и до трёх ограниченных попыток; при окончательной ошибке выводит диагностику вместо скрытия отказа;
  - проверяет только crash, принадлежащие `com.mana.launcher`, а не падения посторонних Android system-процессов;
  - включает self-test с фиктивными журналами системного, MANA Java и MANA native crash.
- Локально выполнены `bash -n` и `bash tools/mana_emulator_smoke.sh --self-test` на рабочей копии тестового фрагмента; результат self-test: **PASS**. Это не заменяет GitHub emulator run.
- `MainActivity.kt` и `ManaOneTapSetupCoordinator.kt` больше не называют аппарат C85 4G без runtime-доказательства; показывают профиль RMX5566RU/RE645F.
- UI уточняет, что после отдельного согласия с условиями Gemma MANA сама загружает модель по Wi-Fi, проверяет SHA-256 и подключает её. Ручная кнопка остаётся запасным способом.
- `docs/MANA_GENESIS_4_0_COMPLETE_USER_VISION_RU.md` и `docs/MASTER_PRODUCT_REQUIREMENTS.md` согласованы с master-файлом: LiteRT-LM — основной Android runtime, GPU-first и CPU fallback; llama.cpp — вторичный/экспериментальный до измерений.
- Описание PR #22 согласовано с реальной кнопкой приложения `ЗАПУСТИТЬ MANA` и больше не утверждает розничную модель C85 как доказанную аппаратную идентичность.

### Коммиты исправлений

- Smoke-test implementation: `434977f6a9c2d71e11a6f403e1c9487e3be8e8d3`.
- Runtime documentation alignment: `2011b4480d1ebf495e4b3770d73a2faeccd735b4`, `b439f1aa3b26fbcc465a64ae38b1a8fa73f37f6b`.
- Device-profile UI corrections: `ffcbc461fbec0585a78581ed0e6a7c00c798f701`, `b7093c57a04f4f77899032eeac0b78c6e43d39a2`.
- Gemma setup UI wording: `973a4561889a5e03f69457ddce6dc197308939fe`.

### CI для снимка 973a456

На момент записи:

- [MANA Universal Android Emulator matrix run 46240551454](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46240551454) — **in progress**, API 29/33/36.
- [MANA Launcher Gradle run 46240551457](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46240551457) — **queued**.
- [MANA Universal Android Compatibility matrix run 46240551516](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46240551516) — **queued**, API 29/33/36.
- Успехи на `1f606399` не считаются результатом проверки нового снимка. Новый кодовый снимок ещё не получил полного CI PASS.

### Статусы модулей и блокеры

Ни один модуль не повышен до IMPLEMENTED/TESTED в результате этого аудита. Матрица выше в этом журнале остаётся действующей: Brain и локальная модель — PARTIAL/NEEDS_DEVICE_TEST; GPT/Claude/Gemini/Grok — PARTIAL; память/Diary/голос/аватар/Life Manager — PARTIAL; Adaptive Learning/Future Updates — PARTIAL; Smart Receptionist — BLOCKED; Contact Intelligence/Yandex/VK/Minecraft — PARTIAL; Google service connectors — NOT_IMPLEMENTED; wearables/earbuds/vehicle — PARTIAL; one-action setup — PARTIAL; self-development — PARTIAL/BLOCKED; AOSP/ROM/OTA — BLOCKED.

Остаются конкретные блокеры: workflow_dispatch требует наличия инженерного workflow в default branch; приложению не предоставлен repository-scoped GitHub token; физический inference и производительность Gemma не проверены на RMX5566; точная retail/device identity C85 4G/5G требует runtime-подтверждения; нет полного device tree/kernel/vendor/VINTF/HAL и проверенного AOSP boot/rollback. Внешние OpenHands/Codex/Copilot/Claude Code не подключены как работающие независимые агенты.

Следующий шаг: дождаться трёх новых CI runs для `973a456`, разобрать фактические результаты API 29/33/36 и исправлять только подтверждённые ошибки. Не объявлять APK, Gemma или прошивку готовыми до соответствующих проверок.


## Аудит 2026-11-29 — mandatory review context, retry tests и branch-aware bundle

**Проверенный источник требований:** перед этим аудитом повторно прочитаны `MANA_GENESIS_4.0_MASTER_FILE_RU.md` и `docs/MANA_COMPLETENESS_GUARD_RU.md`.  
**PR:** #22, draft/open, base `main`; main не изменялся, merge/close не выполнялись.  
**HEAD перед записью этого раздела:** `f5a24fba1f12e700c0a82d41d4ac016395d53510`.

### Найденные проблемы

1. **Тестовая регрессия после обязательного review context.** В `ManaEngineeringCopilot.propose()` уже требуется передавать оба канонических документа в каждом инженерном контексте. Старый helper в `ManaEngineeringAutomationTest` передавал только Fixture.kt. Из-за этого три теста падали до проверки retry-логики:
   - `dispatchesReadsFailureAndRetriesUntilCiPasses`;
   - `neverExceedsConfiguredRetryBudget`;
   - `abortsRepairWhenBranchHeadChangesAfterFailedAttempt`.
   Подтверждение: Brain CI run [46242849211](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46242849211) и Launcher Gradle run [46243104443](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46243104443); в каждом Gradle сообщил 56 тестов, 3 failures.
2. **Невозможный выбор артефакта для feature branch.** `.github/workflows/mana-complete-bundle.yml` искал upstream Gemma-approved launcher run только на `main`, хотя требовал, чтобы SHA upstream run совпадал с `GITHUB_SHA` текущего bundle workflow. Для запуска на feature branch это условие невыполнимо. Теперь поиск и проверка `headBranch` используют выбранный `GITHUB_REF_NAME`, а точное равенство SHA сохранено.
3. **Согласие на модель сохранено.** Bundle workflow остаётся manual-only и требует явного `accept_gemma_terms == true`; upstream launcher run должен быть успешным `workflow_dispatch` на том же ref и exact SHA, а artifact с Gemma должен присутствовать. Никакая загрузка модели этим аудитом не запускалась.
4. Два старых bundle runs [46243261178](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46243261178) и [46243264217](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46243264217) завершились failure на предшествующих коммитах с повреждённым/дублированным YAML-блоком. В последующем commit `a52573f6` дублированный фрагмент удалён, итоговый workflow-файл восстановлен; текущий workflow manual-only, поэтому новый run автоматически не создавался.

### Изменения этого аудита

- `engine/mana-brain/src/test/kotlin/com/mana/brain/ManaEngineeringAutomationTest.kt`:
  - test task теперь передаёт Fixture.kt, `MANA_GENESIS_4.0_MASTER_FILE_RU.md` и `docs/MANA_COMPLETENESS_GUARD_RU.md`;
  - добавлены assertions, что оба канонических файла действительно присутствуют в prompt;
  - исправлено экранирование `\n` в JSON fixture, чтобы fake provider выдавал настоящий многострочный unified diff, а не буквальные backslash-n.
- `.github/workflows/mana-complete-bundle.yml`:
  - upstream run ищется на `$GITHUB_REF_NAME`, а не жёстко на `main`;
  - `headBranch` проверяется против выбранного ref;
  - строгая проверка exact `GITHUB_SHA`, успешного workflow, события `workflow_dispatch` и наличия consent-approved artifact сохранена.

### Коммиты

- `4d7cb104711db65a69131c59ebeb7cffbb9d2b05` — тестовые задачи включают mandatory review context.
- `549044f1a0e5fbd3300548e9f5a9d27cdadf8680` — исправлено экранирование JSON/unified diff fixture.
- `f5a24fba1f12e700c0a82d41d4ac016395d53510` — bundle workflow привязан к выбранной feature branch и exact SHA.

### CI evidence для исправленного test snapshot

На момент проверки **29 ноября 2026, около 09:44 CET**, CI для commit `549044f1a0e5fbd3300548e9f5a9d27cdadf8680` ещё не завершился:

- [MANA Brain CI 46244318664](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318664) — queued.
- [MANA Launcher Gradle 46244318649](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318649) — in progress, выполняется проверка canonical MANA Brain и OS core.
- [MANA Brain Engine JVM 46244318657](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318657) — queued.
- [MANA Engineering CI 46244318652](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318652) — queued.
- [Android emulator API 29/33/36 matrix 46244318643](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318643) — все три job queued.
- Более ранний emulator run [46243104448](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46243104448) относится к старому SHA `69721dc27a5ca49ec9a853f35d16174ca93ea202`: API 29 прошёл, API 33 и API 36 на момент проверки ещё выполнялись. Это не доказательство для исправленного snapshot.
- Новый commit `f5a24fba` меняет только bundle workflow; для него нет нового bundle run. Создание единого ZIP, APK или model artifact не подтверждено.

### Статусы модулей и оставшиеся блокеры

Исправления не меняют функциональные статусы из предыдущего раздела: Brain/LiteRT-LM/Gemma — PARTIAL и NEEDS_DEVICE_TEST; OpenAI/Claude/Gemini/Grok — PARTIAL; memory/Diary/voice/avatar/Life Manager — PARTIAL; Adaptive Learning/Future Updates — PARTIAL; Smart Receptionist — BLOCKED; Contact Intelligence/Yandex/VK/Minecraft — PARTIAL; Google ecosystem connectors — NOT_IMPLEMENTED; wearables/earbuds/vehicle — PARTIAL; one-action setup — PARTIAL; secure self-development — PARTIAL/BLOCKED; AOSP/ROM/OTA — BLOCKED.

Остаются блокеры:
- `.github/workflows/mana-engineering-pipeline.yml` ещё не находится в default branch `main`; app-originated `workflow_dispatch` из установленного APK остаётся BLOCKED до разрешённого владельцем появления workflow в default branch.
- Repository-scoped GitHub token не настроен в установленном APK; токен нельзя отправлять в чат или коммитить.
- Нужны физические установка и inference Gemma/LiteRT-LM на подтверждённом RMX5566 profile; CI emulator не заменяет тест на телефоне.
- Внешние OpenHands/Codex/Copilot/Claude Code не подключены как реальные независимые агенты; Open Jarvis и Nyral остаются pinned research submodules.
- Smart Receptionist требует разрешённых Android/OEM telephony roles; Google services, Minecraft, device-specific wearable/vehicle APIs и полноценный AOSP device bring-up остаются нереализованными/непроверенными.

**Следующий шаг:** дождаться всех runs для `549044f1`, получить точные failure logs при необходимости и исправлять только подтверждённые ошибки. Не запускать bundle без явного согласия с условиями Gemma и не объявлять APK, Gemma или прошивку готовыми до фактической проверки.


## Аудит 2026-11-29 — расхождение feature branch с актуальным main

### Git state

Сравнение `main...chatgpt/mana-asi-rmx5566-one-action-setup` после исправлений показало:

- merge base: `70dcb1bf9ca24e6f174821ae3dcbecb87aa6ec6f`;
- feature branch: **205 commits ahead** и **36 commits behind** относительно `main`;
- GitHub PR API: `mergeable=false`, `mergeable_state=dirty`;
- текущий PR head на момент проверки: `d1d3cbf66f2e7ca7cdd75b489a9bb0a6dc154917`;
- PR #22 остаётся open/draft. Никаких merge, force-push или изменений `main` не выполнялось.

### Что находится в main и пока не интегрировано в feature branch

В 36 новых commits main появились существенные изменения, которые нельзя потерять:

- новые канонические архитектурные документы `MANA_K_CORE.md` и `ManaK.md`: единый MANA Brain, один источник состояния аватара, Gemma + LiteRT-LM как единая локальная цепочка, supervised continuous evolution, ресурсные ограничения и release gates;
- Brain-owned avatar directive, общий render snapshot и зашифрованный emotion journal;
- дополнительные тесты LiteRT-LM/Gemma: SHA-256 внутри inference test, обработка отсутствующей/пустой модели, cleanup native GPU/CPU и lifecycle soak;
- восстановление user-started foreground engine после process reclaim;
- дополнительные изменения в `LocalModelRuntime.kt`, `MainActivity.kt`, `ManaEngineProcessOwner.kt`, `ManaAvatarState.kt`, avatar renderer и CI workflows.

### Пересекающиеся файлы и риск

Изменения main пересекаются с файлами feature branch, в частности:
- `.github/workflows/mana-complete-bundle.yml`, `.github/workflows/mana-launcher.yml`;
- `launcher/app/src/main/java/com/mana/launcher/LocalModelRuntime.kt`;
- `MainActivity.kt`, `ManaEngineProcessOwner.kt`, `ManaBrainBridge.kt`;
- `GemmaLiteRtBrainIntegrationTest.kt`, `ManaWallpaperStudioActivity.kt`;
- новые avatar state/decision/rendering files.

В main-версии bundle workflow есть автоматический `workflow_run` путь и загрузка Gemma без явного consent input; это не должно быть механически перенесено в feature branch. В feature branch оставлен более строгий manual-only consent gate, а поиск артефакта привязан к выбранной ветке и exact SHA.

**Решение этого аудита:** не выполнять слепой merge/rebase и не заменять целые файлы main-версией. PR сейчас dirty, изменения затрагивают общий runtime и жизненный цикл Brain. Для безопасного объединения нужен полноценный Git checkout с разрешением конфликтов и повторным запуском всей матрицы тестов. Доступные GitHub contents API позволяют менять отдельные файлы, но не дают безопасной среды для разрешения такого набора конфликтов. Этот пункт остаётся **BLOCKED_INTEGRATION**; код main не перезаписывался.

### Обновлённый CI evidence

Для исправленного code/test snapshot `549044f1a0e5fbd3300548e9f5a9d27cdadf8680`:

- [MANA Brain CI 46244318664](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318664) — **success**. Тесты Brain прошли после добавления обязательных master/guard файлов в test context.
- [MANA Launcher Gradle 46244318649](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318649) — **in progress**, выполняется сборка unsigned release APK для последующей AOSP platform signing; это не обычный installable APK.
- [MANA Brain Engine JVM 46244318657](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318657) — queued.
- [MANA Engineering CI 46244318652](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318652) — queued.
- [Android emulator API 29/33/36 matrix 46244318643](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46244318643) — все три job queued.
- Эти результаты относятся к code/test snapshot `549044f1`. Последующий `f5a24fba` изменил bundle workflow, а `d1d3cbf6` обновил только журнал; отдельного запуска bundle на текущем HEAD нет.

### Следующий безопасный шаг

Сначала дождаться завершения Launcher, Brain Engine, Engineering CI и API 29/33/36 jobs для `549044f1`. Затем выполнить полноценную интеграцию 36 main commits с сохранением feature branch one-action setup, consent-gated Gemma bundle и обязательного Completeness Guard. До разрешения конфликтов PR остаётся dirty и не готов к merge.


## 2026-12-01 — автономный аудит, CI и идемпотентность Gemma

### Снимок ветки и расхождение
- Перед этим аудитом PR #22 был открыт как draft; проверенный head: `095f3a95bbe7a4f64e61783fb5e69f1cf324bb32`. Последний commit на ветке содержал запись аудита; прикладной код не менялся после `549044f1`.
- Сравнение с `main`: feature branch опережает на 206 commits и отстаёт на 53; GitHub сообщает `mergeable=false`. Не выполнялись merge, rebase или запись в `main`.
- В `main` появились `MANA_K_CORE.md` и `ManaK.md`, единое Brain-owned состояние/эмоции аватара, дополнительные LiteRT-LM lifecycle/cancellation исправления и настоящая Android 16 Gemma inference проверка. Эти файлы/изменения отсутствуют в PR-ветке или конфликтуют с изменёнными там `MainActivity.kt`, `LocalModelRuntime.kt`, `ManaEngineProcessOwner.kt` и workflow. Автоматический перенос не выполнялся.
- `main` не содержит `MANA_GENESIS_4.0_MASTER_FILE_RU.md`, `docs/MANA_COMPLETENESS_GUARD_RU.md` и `.github/workflows/mana-engineering-pipeline.yml`; это отдельный блокер для in-app workflow_dispatch до согласованной интеграции.

### CI evidence
- PR code snapshot `549044f1`: Launcher Gradle run `46244318649` — success; Brain Engine JVM `46244318657` — success; Brain CI `46244318664` — success; Engineering CI `46244318652` — success.
- Android emulator matrix run `46244318643` — failure. API 29 прошёл; API 33 потерял ADB-соединение после boot (broken pipe/exit 224); API 36 запустился, но Android system processes сообщили ANR/CPU pressure и Monkey aborted из-за meminfo timeout. Debug APK для API 29/33/36 и диагностические артефакты были сохранены; это не подтверждает стабильность приложения на всех трёх API.
- Launcher run `46244318649` загрузил debug prototype, source project ZIP и unsigned release APK для последующей AOSP platform signing. Загрузка Gemma и полный offline bundle не запускались: CI не получил отдельного подтверждения Gemma terms.
- Более новый `main` run `46399402962` собрал unsigned APK и скачал/проверил Gemma SHA-256, но `GemmaLiteRtBrainIntegrationTest.gemmaRespondsThroughLiteRtAndManaBrainWithoutCloud` завершился timeout через 900,000 ms; full bundle был skipped. Это результат `main`, не PR #22.

### Исправление в этом аудите
- `ManaModelCatalog` теперь повторно использует существующую queued/running/paused загрузку Gemma вместо создания второго запроса на 2.59 GB; завершённая загрузка повторно проверяется и активируется.
- После ошибки восстановления модели `MainActivity` проверяет файл/DownloadManager в фоне, не вычисляет SHA-256 многогигабайтного файла на UI thread и не показывает повторный consent prompt, пока загрузка уже выполняется.
- Добавлены unit tests для статусов DownloadManager и политики показа consent prompt. Gradle unit tests и launcher build прошли в run `46603327691`; unit-test/debug-APK steps для API 29/33/36 прошли в runs `46603327687` и `46603327600`. Emulator install/launch steps оставались в работе.

### Реальная полнота и блокеры
- LiteRT-LM runtime в PR содержит реальный `Engine`/`Conversation`; `LocalModelRuntime.generate()` вызывает `Conversation.sendMessageAsync(prompt).collect` на выделенном single-thread executor через `runBlocking`. Launcher Gradle подтвердил компиляцию этого API на code snapshot `49556e73...`; Gemma inference не подтверждён, поскольку model-download/consent steps были skipped и модель не загружалась.
- One-action bootstrap запускает базовый профиль устройства, зашифрованный first-boot checkpoint, WorkManager и подключение Engine; разрешения/роль/условия Gemma остаются отдельными системными/владельческими подтверждениями. Полная автоматическая активация каждого модуля ещё не доказана.
- Engineering Lab требует явного подтверждения перед отправкой исходников/облачным резервом и выдаёт проверяемый diff; in-app цикл пока не делает commit/merge и зависит от GitHub token. Его workflow отсутствует в default branch, поэтому реальный dispatch из APK остаётся BLOCKED.
- GPT/Claude/Gemini/Grok и Yandex/VK: адаптеры/настройки есть, но реальные пользовательские ключи и запросы не проверены. Diary, memory, voice/avatar, Future Updates, Adaptive Learning, Contact Intelligence, Life Manager и Smart Receptionist — различная степень частичной реализации; полноценные end-to-end проверки отсутствуют. Minecraft, wearables, earbuds и vehicle integrations не завершены.
- AOSP/Soong/ROM/Recovery/OTA: отдельный трек, не готов; нет физического boot, platform-signing и OTA rollback evidence на RMX5566RU.
- Новый кодовый commit не объявляется готовым APK. Слияние PR запрещено до безопасного разрешения 53-commit divergence и повторного полного CI.



## 2026-12-01 — результаты CI и уточнение статусов модулей

### Новая проверка после commit `ac217a1356c4d0eb83cf9de996325994788e736d`
- [MANA Launcher Gradle run 46603327691](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46603327691) — **success**. Canonical Brain/OS checks, Gradle unit tests, Android launcher compile и unsigned release APK build прошли.
- Артефакты run 46603327691: source project ZIP (~17.7 MB), debug prototype (~49 MB), unsigned release APK (~46.3 MB). Последний предназначен для AOSP platform signing и не объявляется обычным installable APK.
- Шаги скачивания Gemma и сборки полного offline bundle были **skipped**, поскольку workflow не получил отдельного owner consent.
- В обоих emulator workflow runs `46603327687` и `46603327600` unit-test/debug-APK steps для API 29, 33 и 36 прошли. Emulator install/launch steps оставались `in_progress` на момент этой записи; физическое устройство не проверялось.

### Подтверждённая реализация по модулям
- **SOURCE_PRESENT / DEVICE_NOT_TESTED:** LiteRT-LM Engine/Conversation; облачные адаптеры OpenAI GPT, Claude, Gemini, Grok; Yandex AI Studio/Search; VK read-only; зашифрованные Diary, Memory, Life Manager и Future Updates; локальный Contact Intelligence lookup; voice STT/TTS и 3D/floating avatar.
- **PARTIAL:** Adaptive Learning — opt-in Yandex Search и сохранение результатов в зашифрованную базу знаний, не fine-tuning модели; One-action Setup — базовый bootstrap/Engine start и owner consent prompt, но не end-to-end активация всех модулей; Contact Intelligence — локальный поиск контакта, без полноценного telephony/call context; voice/avatar — нет доказательства постоянной OEM-интеграции и Brain-owned emotion journal в PR-ветке.
- **NOT IMPLEMENTED:** Smart Receptionist call screening/answering (в коде только policy); Minecraft adapter/управление миром (есть только список игр, foreground detection и ссылка на workflow); Google Calendar/Maps/Search/Drive connectors; управление часами/наушниками/автомобилем (есть только список уже сопряжённых Bluetooth-устройств).
- **BLOCKED:** in-app autonomous commit/merge — нужен workflow на default branch и owner GitHub token; реальная работа cloud adapters — нужны owner keys и реальные API tests; Gemma inference на RMX5566RU — нужен явный license consent, модель и физический тест; AOSP/ROM/OTA — нужны device tree/vendor/kernel, platform signing, recovery и физические boot/rollback tests.
- `ManaSystemModuleCatalog` прямо описывает себя как архитектурные metadata, а не доказательство существования Binder services/privileged packages. `ManaSelfDevelopmentEngine` имеет host interface/orchestrator, но production host, который безопасно stage/install/rollback, в app не подключён. Не считать эти контракты готовыми функциями.

### Документация
- Главный master-файл дополнен явным списком необязательных cloud providers: OpenAI GPT, Anthropic Claude, Google Gemini и xAI Grok; отдельные ключи/настройки и согласие владельца сохранены.
- `docs/MANA_COMPLETENESS_GUARD_RU.md` перечитан после изменений; все исходные требования сохранены. Merge/rebase и изменения `main` не выполнялись.



## 2026-12-01 — итоговый указатель текущего снимка
- Текущий feature branch HEAD после документационных уточнений: `df79a419389a1c9a621bd69e918e7740e2103ecb`.
- Сравнение с `main`: 208 commits ahead / 53 behind; PR #22 остаётся open/draft и diverged (`mergeable=false`).
- Последний проверенный кодовый commit — `ac217a1356c4d0eb83cf9de996325994788e736d`; последующий `df79a419` меняет только master/audit documentation.


## 2026-12-01 — последующее обновление Android smoke tests

- Родительский feature-branch HEAD перед этой записью: `37281922aa887341e0d5b1616975b6f3ec9eedcf`; сравнение с `main`: 209 ahead / 53 behind, `mergeable=false`.
- [Compatibility smoke run 46603327600](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46603327600): API 29 полностью прошёл unit tests, APK build, emulator install/launch и artifact upload — **success**. API 33 и API 36 прошли unit tests/APK build; emulator install/launch ещё выполнялся.
- [Universal emulator matrix run 46603327687](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46603327687): API 29/33/36 unit tests и debug APK build прошли; emulator boot/install/launch jobs оставались `in_progress`.
- Это CI emulator evidence, не физический тест RMX5566RU. До завершения API 33/36 не заявлять полную совместимость матрицы.


## 2026-12-01 — аудит после обновления инженерной среды

### Обязательная проверка требований
- Перед аудитом повторно прочитаны `MANA_GENESIS_4.0_MASTER_FILE_RU.md` (blob `3e53355468dec2b99b6be4aa93aa602dc375780d`) и `docs/MANA_COMPLETENESS_GUARD_RU.md` (blob `a89190b0486d8bb960dd95ff6c6cedf894144d07`).
- После исправления оба документа повторно прочитаны на новом HEAD; требования one-action setup, локальной Gemma/LiteRT-LM, четырёх облачных провайдеров, модулей, Android API 29+ и отдельного AOSP/OTA track сохранены.

### Исправление
- Найдена недостоверная аппаратная привязка в `ManaEngineeringActivity`: оба пути инженерного запроса всегда объявляли целевым устройством RMX5566RU / RE645F и Android 16, даже если приложение запущено на другом Android-устройстве.
- Добавлен `ManaEngineeringTargetFactory`; инженерная задача теперь получает manufacturer/model/device/product/fingerprint/API/release из текущих `Build.*` значений. Добавлен unit test, проверяющий, что Samsung API 29 не маркируется как RMX5566.
- Commits: helper `6b49eda3924c1bfa611d9ff259ea059f33f8d88f`; test `3302c7c249118eaed78071aeadeb58036f01c057`; Activity wiring `49556e73bffea53461076642b1d945759a1293e3`.
- Исправлена устаревшая документация Engineering Pipeline: Android-клиент уже умеет отправлять workflow_dispatch, отслеживать run и получать ограниченные логи ошибок; он не скачивает автоматически candidate artifacts и не делает commit/merge. Реальный dispatch всё ещё BLOCKED, поскольку workflow находится только в feature branch, а не в default branch; дополнительно нужен owner fine-grained token.
- Проверен фактический LiteRT-LM API: текущая PR-реализация использует `Conversation.sendMessageAsync(prompt).collect` на выделенном worker thread; API успешно скомпилирован в Launcher Gradle run `46605881897` для code SHA `49556e73...`. Реальный inference остаётся не проверен без модели.

### CI evidence и ограничения
- Последние подтверждённые Launcher Gradle/build artifacts: run `46603327691`, head `ac217a1356c4d0eb83cf9de996325994788e736d` — success. Это предшествует трём новым кодовым commits; не считать проверкой текущего HEAD.
- Compatibility run `46603327600`, head `ac217a1356c4d0eb83cf9de996325994788e736d`: API 29 и API 33 завершились success; API 36 был cancelled.
- Emulator matrix run `46603327687`, тот же head: API 29 success; API 33 failed внутри emulator-runner setup после boot из-за `adb` Broken pipe / exit 224; в доступном логе нет MANA-specific crash signature, поэтому это не доказательство дефекта приложения и не доказательство успешного install/launch; API 36 оставался in_progress на момент проверки.
- После новых commits `6b49eda`, `3302c7c`, `49556e7` GitHub connector не вернул workflow run/check records для текущего SHA; поэтому их сборка и unit test пока **NOT VERIFIED**. Не приписывать предыдущий CI success текущему HEAD.

### Статус ветки и модулей
- Последний кодовый fix commit: `49556e73bffea53461076642b1d945759a1293e3`; затем pipeline-doc correction commit `9b85192df6a242eac05a1827b25f15f2b2296eb4` и audit-log update commit `e02d153c6f67367104d522fa7e7b2b3f27e8d171`.
- PR #22 остаётся open/draft; после документальных commits сравнение с `main`: 215 commits ahead / 53 behind; `mergeable=false`. `main` не изменялся.
- Без изменений: локальная Gemma inference на RMX5566 физически не подтверждена; cloud adapters требуют owner keys/API tests; Smart Receptionist call screening, Minecraft control, Google Calendar/Maps/Search/Drive, управление wearables/earbuds/vehicle и полноценная OTA/Recovery остаются NOT_IMPLEMENTED/BLOCKED/NEEDS_DEVICE_TEST по предыдущему реестру.

### Проверка default-branch dispatch gate и финальная граница этого запуска
- Повторная проверка `main` подтвердила HTTP 404 для `.github/workflows/mana-engineering-pipeline.yml`: workflow отсутствует на default branch. Это реальный блокер для in-app `workflow_dispatch`, а не отсутствие кода клиента.
- Commit `9b85192df6a242eac05a1827b25f15f2b2296eb4` исправил описание работающего Android dispatch/poll/log flow и отдельно отметил отсутствие автоматического скачивания candidate artifacts.
- Последний проверенный PR metadata snapshot до этого audit-log append: head `e02d153c6f67367104d522fa7e7b2b3f27e8d171`; branch остаётся open/draft/diverged. Для этого SHA GitHub connector не вернул workflow-run или combined-status records.
- Попытка локального clone для независимого Gradle запуска не удалась из-за отсутствия DNS/network доступа к github.com в рабочей среде. Поэтому новые unit tests и Android build после runtime-identity fix остаются **NOT VERIFIED** до CI evidence.

## 2026-12-02 — аудит #5: завершение Android API 29/33/36 и проверка Gemma consent gate

### Обязательная проверка требований и состояние ветки
- Перед аудитом перечитаны `MANA_GENESIS_4.0_MASTER_FILE_RU.md` (blob `3e53355468dec2b99b6be4aa93aa602dc375780d`) и `docs/MANA_COMPLETENESS_GUARD_RU.md` (blob `a89190b0486d8bb960dd95ff6c6cedf894144d07`).
- PR #22 на момент начала аудита: HEAD `fc1e3cf596f7e44747ba5026ca06022b1f5e2a68`, open/draft, `mergeable=false`.
- Сравнение с `main`: 216 commits ahead / 53 behind, статус diverged. Изменения в `main`, merge и rebase не выполнялись.
- Сравнение code commit `49556e73bffea53461076642b1d945759a1293e3` с HEAD `fc1e3cf...` показало только три последующих документальных commit; затронуты исключительно `docs/MANA_AUTONOMOUS_AUDIT_LOG.md` и `docs/MANA_AUTONOMOUS_ENGINEERING_PIPELINE_2026-11-27.md`. Поэтому CI на `49556e73...` подтверждает текущий кодовый снимок, но не является новым CI run для документального HEAD `fc1e3cf...`.
- Для `fc1e3cf...` GitHub combined status остался pending без status records; check-runs = 0, PR-filtered workflow-run query не вернул runs. Не приписывать документальному HEAD отдельный CI PASS.

### Подтверждённые GitHub Actions результаты для code SHA `49556e73...`
- [Launcher Gradle run 46605881897](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46605881897) — **success**. Прошли проверки Brain/OS/AOSP contract, Kotlin/JVM tests, Android launcher compile и сборка unsigned release APK для последующей AOSP platform signing. Артефакты: source project ZIP 17,710,655 bytes; debug prototype 48,958,272 bytes; unsigned release APK 46,261,832 bytes.
- [Compatibility smoke run 46605882123](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46605882123) — **success**: API 33 unit tests, APK build, emulator install/launch и artifact upload завершились успешно.
- [Universal emulator matrix run 46605882107](https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46605882107) — **success**: API 29, 33 и 36 прошли unit tests, debug APK build, emulator boot, install/launch и artifact upload.
- Gemma weights download и consent-approved full offline bundle в Launcher workflow были **skipped**. В артефактах нет Gemma-модели и нет единого APK+Gemma bundle. Unsigned release APK не является обычным installable release APK; debug prototype — тестовый артефакт.
- Это эмуляторное CI evidence, не физический тест RMX5566RU/RE645F и не доказательство производительности Gemma.

### Уточнение runtime и one-action flow
- Фактический `LocalModelRuntime.generate()` использует `Conversation.sendMessageAsync(prompt).collect` на выделенном single-thread executor; это подтверждено исходником и компиляцией в Launcher run выше. Предыдущие записи журнала, утверждавшие использование синхронного `sendMessage()`, исправлены как устаревшие.
- One-action path вызывает `ManaOneTapSetupCoordinator`, затем запускает app-level foreground `ManaEngineService`. После подключения Activity проверяет сохранённую модель; если verified model отсутствует и DownloadManager не выполняет загрузку, `continueLocalModelSetupAfterEngineConnection()` показывает отдельный Gemma terms dialog. После явного согласия загрузка идёт через Android DownloadManager и проверяется по размеру/SHA-256.
- Это подтверждает базовую цепочку bootstrap → Engine → owner consent prompt, но не полную активацию всех модулей. One-action setup остаётся **PARTIAL**.

### Новый compliance blocker на default branch
- Текущий `main` workflow `.github/workflows/mana-complete-bundle.yml` содержит `workflow_dispatch` и напрямую скачивает Gemma по Hugging Face URL, но не имеет input `accept_gemma_terms` и не требует отдельного согласия владельца.
- Версия того же workflow в feature branch уже требует `accept_gemma_terms == true` перед сборкой полного комплекта. Однако PR не объединён, поэтому default branch по-прежнему содержит старый consent-less workflow.
- **BLOCKED / DO NOT DISPATCH:** не запускать bundle workflow с `main`, пока default-branch workflow не будет заменён на consent-gated вариант после отдельного разрешения владельца. В этом аудите `main` не изменялся.
- `.github/workflows/mana-engineering-pipeline.yml` также отсутствует на `main` (GitHub Contents API HTTP 404). In-app `workflow_dispatch` остаётся заблокированным до появления workflow на default branch и настройки владельцем repository-scoped GitHub token.

### Актуальная полнота модулей
- **API 29/33/36 Android emulator install/launch:** CI PASS на code SHA `49556e73...`; физические устройства других производителей и RMX5566RU ещё не тестировались.
- **MANA Brain / LiteRT-LM:** реальный Engine/Conversation source и Gradle compile есть; Gemma не была скачана в этом run, inference и resource/thermal measurements не подтверждены.
- **OpenAI GPT / Claude / Gemini / Grok:** адаптеры присутствуют; owner API keys и live requests не проверены.
- **Memory / Diary / Future Updates / Life Manager:** зашифрованные source implementations присутствуют; device-level persistence, migration и recovery не проверены.
- **Adaptive Learning:** частичный Yandex Search → локальная knowledge base; это не fine-tuning модели и не доказательство широкого автономного обучения.
- **Smart Receptionist:** call screening/answering не реализованы; есть только policy/config scaffolding.
- **Contact Intelligence:** локальный contact lookup частичный; полноценный telephony/call context отсутствует.
- **Yandex:** AI Studio/Search adapters в исходниках; credentials/live account calls не проверены. **VK:** read-only API paths; owner token и реальные ответы не проверены.
- **Google Calendar / Maps / Search / Drive:** connectors не реализованы.
- **Minecraft / Game Intelligence:** session/game detection и контракт есть; рабочего Minecraft adapter/world control нет.
- **Wearables / earbuds / vehicle:** обнаружение сопряжённых Bluetooth-устройств не равно управлению; device-specific APIs/control не реализованы.
- **One-action setup / secure self-development:** базовый bootstrap, Engine start, consent flow и CI patch candidate path частично есть; app-originated dispatch заблокирован default-branch gate и отсутствием owner token; app не делает commit/merge.
- **AOSP / firmware / OTA / Recovery:** отдельный трек; есть preflight gate/source scaffolding, но нет подтверждённой полной Soong ROM build, target device tree/kernel/vendor/VINTF/HAL, platform-signed image, physical boot или OTA rollback.

### Итог этого аудита
- Кодовых изменений не вносилось: новых code commits после `49556e73...` нет. Зафиксированы только документальные исправления и подтверждённые CI результаты.
- Новая критичная находка — default-branch Gemma bundle workflow пока не требует consent; не запускать его до безопасного обновления default branch с разрешения владельца.
- Следующий инженерный шаг: после owner-authorized default-branch workflow update обеспечить consent gate для bundle и pipeline dispatch; отдельно получить Gemma terms consent, model artifact и физический RMX5566 inference test. PR #22 остаётся open/draft и не готов к merge из-за 53-commit divergence и `mergeable=false`.
