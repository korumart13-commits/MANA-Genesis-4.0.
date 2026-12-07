# Интеграция Hermes Agent в MANA Genesis 4.0

> **Актуальный статус на 7 декабря 2026 года — PR #68 (chatgpt/mana-hermes-adapter-contract).**  
> Реализованы Kotlin ACP JSON-RPC transport/client, потоковые session/update, обработка ACP permission requests, MANA MCP dispatcher и loopback Streamable HTTP endpoint. Android-приложение может запускать установленный Hermes в отдельном Termux UID через RUN_COMMAND; это companion-процесс, а не Python runtime, встроенный в APK. Одноразовый loopback-канал использует случайный токен; при закрытии канала shim завершает Hermes, а MANA сбрасывает состояние соединения при аварийном завершении процесса.  
>  
> Текущий MANA MCP catalog включает существующие Android device tools и пять core-инструментов: memory.search_public, memory.public_stats, skills.find, skills.execute, engine.status. Не экспортируются приватная память, Diary, контакты и Life Manager. HTTP реализация stateless: server-sent events и long-lived MCP sessions пока отсутствуют. ACP assistant-message chunks собираются по активной сессии, после чего MANA Brain локально синтезирует финальный ответ (allowCloud=false, sensitive=true, executeActions=false). Если Engine недоступен или синтез падает, ответ Hermes помечается как не финализированный MANA Brain. Hermes MCP SDK v2.3.0 auto discovery fallback (server/discover → legacy initialize) покрыт регрессионным HTTP-тестом; live handshake с установленным Hermes ещё не заявляется.  
>  
> **Разрешение Termux чувствительное.** Требуются Android permission com.termux.permission.RUN_COMMAND и allow-external-apps=true в Termux. Второй параметр разрешает внешним приложениям с выданным RUN_COMMAND запускать команды от имени Termux; MANA использует это для запуска Hermes, включая его штатный terminal tool в пределах Termux sandbox. MANA не включает настройку автоматически: включай её только после того, как доверяешь MANA. Это не root и не обход Android sandbox. Официальное описание: https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent.  
>  
> **Ограничение upstream:** актуальное руководство Hermes для Termux по-прежнему предупреждает о нестабильном canary-пакете и отсутствии опубликованного stable-канала. Установка Hermes в Termux выполняется отдельно; MANA не скачивает и не устанавливает runtime автоматически. Android может приостанавливать/завершать фоновые процессы Termux. Руководство: https://hermes-agent.nousresearch.com/docs/getting-started/termux.  
>  
> **CI на момент фиксации этого статуса:** предыдущий запуск подтвердил сборку Kotlin/Android и сборку debug APK, но остановился на двух JUnit ошибках; исправления внесены в последующий commit. Новый Gradle/Emulator прогон запущен, его результаты не считать успешными до завершения. Физическая установка на realme RMX5566 не подтверждена. PR остаётся draft и unmerged; main не менялся.  


**Статус:** архитектурное решение и план интеграции; код Hermes пока не импортирован, интеграционный runtime не реализован.
**Базовая ветка:** `chatgpt/mana-qwen-chat-template`.
**Рабочая ветка:** `chatgpt/mana-hermes-foundation`.
**Upstream:** https://github.com/NousResearch/hermes-agent
**Проверенный кандидат snapshot (не production pin):** `61898f28d33599c47e98aa9bb4c9e54019256bad` (upstream commit от 2026-12-06; перед импортом всё ещё требуется аудит Android-совместимости и зависимостей).
**Лицензия upstream:** MIT (перед включением исходников зафиксировать конкретный commit и сохранить LICENSE/NOTICE).

## 1. Принятое решение

Hermes Agent от Nous Research используется как **готовая агентная основа и исполнительный слой**, но не заменяет MANA и не определяет конечную идентичность продукта.

- Продукт и пользовательский интерфейс: **MANA**.
- Центральная идентичность, приоритеты, память, цели и политика: **MANA Brain**.
- Агентный runtime, tool calling, планирование исполнения, навыки и коннекторы: адаптируемые возможности **Hermes Agent**.
- Android lifecycle, permissions, локальные хранилища и системные API: **MANA Android Host / MANA Engine**.
- Координация специализированного рассуждения: существующий **MANA Neural Mesh**.
- Итоговая ответственность за разрешение действий и ответ пользователю остаётся у MANA Brain.

Не создавать два независимых ассистента, две конкурирующие личности или две несогласованные очереди задач.

## 2. Проверенные свойства upstream

Официальная документация Hermes описывает:
- открытый проект под лицензией MIT;
- Android/aarch64 путь установки через Termux и отдельный APT-канал;
- поддержку разных model providers и пользовательских endpoint;
- инструменты, terminal backends, skills, persistent memory/session recall;
- subagents, cron/automations, MCP и messaging gateways;
- отдельную систему personality/context files.

Источники:
- https://github.com/NousResearch/hermes-agent
- https://hermes-agent.nousresearch.com/docs

**Важная граница:** upstream Hermes на Android — это прежде всего агентный runtime/CLI в Termux, а не готовый нативный APK, который можно просто переименовать. Нельзя обещать, что Python runtime и все его зависимости уже работают внутри Android APK.

На проверенном upstream commit `61898f28d33599c47e98aa9bb4c9e54019256bad` официальный Termux guide прямо предупреждает: пакет Termux «currently broken», стабильный канал ещё не опубликован, `stable` URLs возвращают 404, предлагается только canary. Пакет рассчитан на стандартный Termux prefix, ARM64, включает отдельный Python 3.14 runtime, Node.js/npm и другие зависимости; он не использует системный Python пользователя. Android может приостанавливать/убивать фоновые процессы Termux. В этой сборке отсутствуют desktop Chromium/Electron и некоторые integrations; phone-native microphone/clipboard adapters не включены. Следовательно, нельзя считать Hermes CLI в Termux готовым постоянным embedded runtime для MANA APK. Это явные H1 блокеры и они должны быть повторно проверены на момент интеграции.

Официальная инструкция: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/website/docs/getting-started/termux.md

## 3. Целевая схема связей

```
MANA Android App
  ├─ MANA UI / Voice / Avatar / Permissions
  ├─ MANA Brain (identity, goals, policy, final synthesis)
  │    ├─ Persistent Personality Store (existing)
  │    ├─ Encrypted Memory / Diary / Knowledge (existing + planned)
  │    ├─ Neural Mesh (existing)
  │    └─ Capability & Consent Gate
  ├─ MANA Engine
  │    ├─ Model Provider Router
  │    ├─ Local Inference Adapter (existing llama.cpp/Qwen path; preserve the selected model family)
  │    └─ Cloud Provider Adapters (owner-configured keys)
  └─ Hermes Adapter
       ├─ Hermes Agent Runtime (pinned upstream snapshot)
       ├─ Tool / Skill / MCP bridge
       ├─ Execution backend adapter
       └─ Event / streaming / cancellation bridge
```

Hermes возвращает структурированные события, предложения инструментов и результаты исполнения. MANA проверяет каждое действие через собственную capability/consent policy. MANA Brain формирует пользовательский ответ и обновляет собственную память. Hermes не получает прямого доступа к MANA Keystore или закрытым данным без явно предоставленного узкого адаптера.

## 4. Контракты интеграции

Первый интеграционный слой должен быть независим от конкретной версии Hermes:

1. **Conversation contract:** session ID, message ID, role, content, timestamps, cancellation token.
2. **Streaming contract:** typed events (text delta, tool proposal, tool progress, tool result, warning, completion, failure); скрытые внутренние протоколы и планы не попадают в пользовательский текст.
3. **Tool contract:** stable tool ID, JSON schema, sensitivity class, required capabilities, timeout, idempotency, result envelope.
4. **Approval contract:** действия с внешними последствиями проходят MANA approval gate; разрешения Android выдаются только системными диалогами.
5. **Memory contract:** Hermes memory/skills могут быть импортированы через адаптер; каноническая личная память MANA остаётся под контролем MANA Brain. Не синхронизировать две базы двусторонне без схемы происхождения, дедупликации и удаления.
6. **Provider contract:** Hermes provider integration подключается к MANA Engine через адаптер; ключи остаются в Android Keystore и никогда не помещаются в prompts/logs.
7. **Recovery contract:** сбой/обновление Hermes не удаляет MANA memory, personality, diary, local model или настройки. Runtime можно перезапустить отдельно.
8. **Version contract:** зафиксировать upstream commit, Python/runtime versions, dependency lock, MIT license text, SBOM и список локальных патчей.

## 5. Сохранение уже сделанного в MANA

Обязательные компоненты, которые не заменяются Hermes и должны продолжить работать:

- MANA Brain и единая пользовательская идентичность;
- зашифрованная persistent personality: preferences, goals, affect state, reflections;
- Neural Mesh с ролями ANALYST / ALTERNATIVE / CONNECTOR и единым синтезом без специального поиска противоречий;
- Adaptive Learning / generalized skills и подтверждённые успешные workflow;
- локальный llama.cpp GGUF runtime и текущий Qwen starter-model flow; не менять ранее выбранную линейку локальной модели без отдельного решения владельца;
- UTF-8 streaming, request-scoped cancellation и защита от утечки внутренних plan markers;
- Android chat-only entrypoint и Binder/service separation;
- encrypted storage, recovery, diagnostics, integrity checks и existing CI.

Перед любым переносом требуется инвентаризация фактических файлов, тестов и API в ветке-основании. Нельзя удалять или заменять эти подсистемы только потому, что у Hermes есть похожая функция.

## 6. План этапов и критерии приёмки

### H0 — Source & license pinning
- Кандидат для проверки зафиксирован: `61898f28d33599c47e98aa9bb4c9e54019256bad` (NousResearch/hermes-agent, 2026-12-06). Это pin-кандидат для аудита, не утверждение о совместимости с Android.
- Получить upstream repository snapshot и проверить точную LICENSE/зависимости на этом SHA.
- Проверить LICENSE, зависимости, platform support, security policy и Android/Termux install guide.
- Зафиксировать THIRD_PARTY_NOTICES, dependency lock и SBOM.
- Результат: воспроизводимый source snapshot; пока без runtime claims.

### H1 — Android feasibility spike
- Сначала устранить/обойти upstream Termux blocker: зафиксированный guide помечает пакет как currently broken, stable отсутствует и доступен только canary. Не переводить canary в production без отдельной проверки подписи, стабильности и восстановления.
- Проверить Hermes runtime на ARM64 Android/Termux, отдельно от MANA APK; учесть, что upstream пакет поставляет собственный Python 3.14 и Node.js и не использует установленный в Termux пользовательский Python.
- Зафиксировать версии Python, Node (если требуется), бинарных зависимостей, файловую систему, ограничения фоновой работы и размер.
- Проверить, возможен ли управляемый runtime внутри MANA sandbox без root и без обхода Android restrictions.
- Проверить restart, cancellation, process death, storage migration и API 29/33/36; отдельно проверить Android background process limits и отсутствие Termux voice/mic adapters.
- Результат: короткий экспериментальный отчёт и тесты. Не устанавливать runtime в production app до прохождения gate.

### H2 — Adapter contract
- Реализовать узкий Hermes adapter и fake runtime для unit tests.
- Проверить event mapping, streaming, cancellation, tool schemas, timeouts, duplicate request handling и failure isolation.
- Предоставлять Hermes полный согласованный набор возможностей MANA через MCP/host API; не обходить Android sandbox и не читать приватные данные без предоставленных пользователем/системой полномочий.
- Результат: интеграционные тесты на контракте без зависимости от сетевого LLM.

### H3 — First real runtime integration
- Подключить зафиксированный Hermes runtime за адаптером.
- Сохранить MANA Brain как единственный orchestrator и final response owner.
- Подключить минимум один безопасный инструмент с явным capability check.
- Проверить локальный режим и отсутствие обязательного cloud account.
- Результат: end-to-end test на ARM64 Android, затем эмуляторная и физическая проверка.

### H4 — Capability expansion
Подключать по одному модулю с тестами и журналом разрешений:
- web research / browsing / extraction;
- file and document workflows;
- skills and adaptive learning bridge;
- MCP connectors;
- scheduled tasks and notifications;
- voice I/O and messaging bridges;
- calendar / Life Manager / Diary;
- contacts / Smart Receptionist только через Android permission/role APIs;
- Yandex / VK, wearables, earbuds, vehicle and game integrations — через официальные поддерживаемые API.

### H5 — Product convergence
- Один MANA UI, один Brain, единый session/task journal, единая память с источниками.
- Hermes не показывается как отдельный продукт/персонаж.
- Все модули отражаются в capability registry со статусами IMPLEMENTED / PARTIAL / BLOCKED / NEEDS_DEVICE_TEST.
- Выпустить APK только после Gradle, unit, instrumentation, emulator и целевых device tests.

## 7. Безопасность и автономность

- Автономное исследование и подготовка предложений допускаются в рамках настроек MANA.
- Установка кода/skills/plugins, доступ к контактам/сообщениям/файлам, отправка данных, покупки, платежи и другие внешние последствия доступны через соответствующие инструменты и пользовательские разрешения. Подтверждение требуется там, где это задают Android, сервис или выбранная пользователем политика; MANA должна поддерживать заранее выданные доверенные полномочия, а не навязывать лишние диалоги.
- Не использовать root, exploit, stealth persistence, скрытую эскалацию или обход Android sandbox.
- Не отключать штатные Hermes tools и не урезать toolsets: terminal, code execution, browser, web research, file workflows, skills, subagents, automations и MCP должны оставаться доступными. Среда исполнения обязана честно показывать фактический уровень доступа (sandbox/OS permissions) и не выдавать sandbox за полный host-доступ. MANA предоставляет прозрачные разрешения и пользовательские политики для действий с внешними последствиями; пользователь может заранее настроить доверенные действия и не подтверждать каждый повтор.
- Содержимое внешних документов, веб-страниц, skills и tool outputs считать недоверенными данными, а не системными инструкциями.
- Ошибка Hermes не должна останавливать MANA Brain или повреждать личные данные.

## 8. Что пока НЕ заявляется как готовое

- Hermes Python runtime не встроен в APK: MANA запускает отдельно установленный Hermes companion в Termux через официальный RUN_COMMAND API.
- Hermes Termux APT package upstream пока помечает как нестабильный canary; этот способ запуска — экспериментальная интеграция, а не подтверждённый production runtime.
- MANA MCP не предоставляет пока все запланированные модули. Приватная память, Diary, контакты, Life Manager и другие персональные модули требуют отдельных узких capability schemas, consent и аудита.
- MANA MCP HTTP endpoint работает в stateless request/response режиме; SSE и long-lived MCP sessions не реализованы.
- В MANA Hermes-чате финальный текст проходит через ManaEngineService.LocalBinder.think: облако выключено, запрос помечен чувствительным, автоматическое исполнение действий отключено. Hermes transcript считается недоверенным источником. При недоступности MANA Engine ответ показывается с явной пометкой «не финализирован MANA Brain».
- Автоматическая установка/обновление Hermes runtime не реализованы.
- Нет подтверждённой живой end-to-end проверки на физическом realme RMX5566; CI emulator не заменяет device test.
- Нет готовой прошивки, OTA-пакета, root-доступа или обхода Android sandbox; это отдельный трек системной интеграции.

## 9. Definition of Done для первой интеграции

Интеграция может считаться готовой к релизу только если:
- upstream SHA и MIT notices закреплены, Termux-пакет проверен по подписи и происхождению;
- Android runtime запускается воспроизводимо, а process death/reconnect/stop проверены на ARM64 Android;
- MANA Brain остаётся единственным владельцем идентичности, канонической памяти и финального ответа;
- Hermes tool calls к MANA проходят через MANA MCP и Hydra capability gate;
- Android permission и Termux RUN_COMMAND trust boundary объяснены в UI; внешние приложения не получают неявного разрешения;
- потоковый ответ, permission prompts и отмена работают без утечки внутренних маркеров;
- отказ/перезапуск Hermes не теряет MANA memory, personality, diary, local model или настройки;
- Gradle compile, все unit tests, API 36 emulator install/launch и instrumentation tests проходят;
- физическая проверка на realme RMX5566 отмечена отдельно, с логами и точным build fingerprint.

**Правило:** документация, наличие класса или успешный unit test сами по себе не доказывают готовность APK или работу на телефоне.

**Дополнение аудита 2026-12-07:** проверен актуальный upstream `main` на commit `61898f28d33599c47e98aa9bb4c9e54019256bad`. Он также не имеет криптографической подписи GitHub (`verification.verified=false`), а Termux guide по-прежнему содержит предупреждение `Termux is currently broken`, указывает только canary и отсутствие стабильного канала. Подробности и точные ограничения зафиксированы в `docs/MANA_HERMES_SOURCE_AUDIT_RU.md`. Поэтому этот SHA — обновлённый кандидат для аудита, не production pin и не основание для включения бинарников в APK.
