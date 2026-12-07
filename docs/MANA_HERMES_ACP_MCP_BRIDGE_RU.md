# Реальный протокол Hermes для MANA: ACP + MCP

> **Фактическое состояние PR #68 на 7 декабря 2026 года.**  
> Реализован Android-side ACP-клиент и Termux companion launcher: MANA запускает фиксированный Python shim через Termux RUN_COMMAND, shim запускает установленный hermes-acp/hermes acp, а двусторонний ACP stdio передаётся по одноразовому loopback TCP каналу с временным 256-битным токеном. При закрытии MANA-канала shim завершает дочерний Hermes-процесс; при transport failure MANA сбрасывает stale connection state. Это не embedded Python runtime в APK.  
>  
> MANA MCP endpoint подключается к ACP session/new. Реализованы stateless HTTP POST JSON requests, JSON-RPC notifications (HTTP 202 без JSON-RPC body), initialize, ping, tools/list, tools/call, auth token, Host/Origin checks и транспортные лимиты. В ACP stdio добавлена проверка JSON-RPC 2.0 envelope, type ID, result/error exclusivity и object params/results.  
>  
> **Новый CI после последнего изменения тестов выполняется.** Предыдущие Gradle/Emulator прогоны были отменены при следующих pushes, поэтому не считать их подтверждением. Физический realme RMX5566 пока не проверен.  


**Проверенный upstream snapshot:** `61898f28d33599c47e98aa9bb4c9e54019256bad`.

## Что выяснилось при аудите исходников

Hermes Agent умеет запускаться как ACP-сервер командой `hermes acp` (или `hermes-acp`). Это JSON-RPC по stdio. Реализация находится в `acp_adapter/entry.py` и `acp_adapter/server.py`; сервер оборачивает Hermes AIAgent, ведёт сессии, принимает prompt/cancel, отправляет `session/update` события и поддерживает permission requests.

Важное уточнение: ACP tool activity — это в основном события отображения уже исполняемых Hermes инструментов. Это **не** универсальный канал, через который MANA перехватывает каждое внутреннее действие Hermes. Поэтому нельзя считать абстрактный `HermesToolProposal` непосредственным wire-format ACP.

## Правильная граница интеграции

1. **MANA ↔ Hermes:** нативный ACP JSON-RPC клиент. Он управляет `initialize`, `session/new`, `session/prompt`, `session/cancel`, принимает `session/update` и переводит их в события MANA UI/Brain.
2. **Hermes ↔ MANA capabilities:** MANA-owned MCP server. Hermes подключает его как MCP tool server через ACP `session/new`. Каждый вызов приходит на MANA dispatcher и проходит Hydra capability gate до доступа к Android API или функциям ядра.
3. **Hermes built-in tools:** сохраняются все штатные возможности Hermes, включая `terminal`, `code_execution`, browser, web research, files, skills, subagents, automations и подключаемые MCP servers. Не вводить искусственный запрет или урезанный toolset. MANA подключает полный набор возможностей, который поддерживает зафиксированная версия Hermes и среда исполнения. Внешние действия, доступ к приватным данным и изменения устройства используют прозрачные штатные разрешения/подтверждения и аудит; эти механизмы не скрывают инструменты и не выключают их.
4. **MANA Brain:** единственный владелец личности, канонической памяти и финального ответа. Hermes session history остаётся журналом выполнения/техническим transcript, а не второй конкурирующей личной памятью.

## Что уже добавлено в MANA

- ACP stdio JSON-RPC transport: correlation IDs, bounded frame size, timeout, cancellation, out-of-order responses и server request handling.
- ACP client: `initialize`, `session/new`, `session/prompt`, `session/cancel`, разбор основных `session/update` событий и обработка permission requests.
- `HermesAcpClient.newSession(..., mcpServers)` передаёт серверы в ACP `session/new`; `newManaSession(cwd)` получает действующую конфигурацию MCP от process-owned MANA Engine и прикрепляет её к новой Hermes-сессии.
- MCP dispatcher: `initialize`, `ping`, `tools/list`, `tools/call`; динамически использует полный зарегистрированный Hydra tool catalog и исполняет вызовы через MANA Engine/Hydra.
- MCP Streamable HTTP transport: слушает только `127.0.0.1`, использует случайный временный порт и bearer token, проверяет Host/Origin, ограничивает заголовки и размер тела, обрабатывает JSON-RPC requests и уведомления. Endpoint автоматически закрывается вместе с MANA Engine.
- MANA grants и явные запреты сохраняются отдельным AES-GCM-файлом с Android Keystore. Они загружаются при старте и переживают перезапуск; истёкшие grants удаляются из сохранённой политики. Отзыв создаёт постоянный tombstone, а регистрация базовых инструментов использует `ensureGrant`: она не может отменить явный запрет или отзыв после перезапуска. Владелец может явно выдать grant повторно. Повреждённая база сначала сохраняется для восстановления, а не заменяется пустым списком разрешений. Это host-side capability policy, а не обход runtime permissions, Android sandbox или SELinux.
- Engine capabilities в Hydra: `memory.search_public`, `memory.public_stats`, `skills.find`, `skills.execute`, `engine.status`; четыре инструмента устойчивого self-model; четыре инструмента личной/чувствительной памяти; три инструмента Diary; `contacts.lookup_phone`; три инструмента Life Manager; два инструмента Smart Receptionist policy; плюс существующие Android device tools.
- `memory.search_public` выдаёт только элементы с явно заданной классификацией `PUBLIC`. `memory.search_personal` и `memory.search_sensitive` имеют разные точные Hydra grants; секретные записи не выдаются никаким Hermes MCP инструментом. `memory.remember_personal` и `memory.remember_sensitive` записывают только свой фиксированный класс чувствительности и не позволяют вызывающей модели выбрать `PUBLIC` или `SECRET`.
- `diary.search`, `diary.entry.create` и `diary.entry.update` работают с отдельным AES-GCM файлом `mana/diary.bin` и ключом Android Keystore `mana.diary.v1`; Diary не переиспользует файл/ключ общей памяти или personality state. Read и write используют отдельный grant `diary.entries.read` / `diary.entries.write`. Удаление Diary entries намеренно не экспортируется в Hermes MCP: `ManaDiaryService.delete` по-прежнему требует явного `approvedByUser=true`.
- Инструменты private memory, sensitive memory и Diary не получают default grant. Владелец включает каждый scope отдельно на экране разрешений; повторная регистрация инструментов не сбрасывает отказ или отзыв.
- `contacts.lookup_phone` сопоставляет только один переданный номер через Android `ContactsContract.PhoneLookup`; адресная книга целиком не перечисляется. Инструмент возвращает только имя совпавшего контакта, не возвращает внутренний contact ID или номер из Contacts Provider. Для вызова одновременно нужны отдельный Hydra grant `contacts.lookup` (READ) и Android runtime permission `READ_CONTACTS`; экран разрешений MANA содержит явную кнопку системного запроса.
- Результат contact lookup передаётся активной Hermes-сессии. Поэтому MANA показывает отдельное предупреждение о возможной обработке имени контакта выбранным облачным провайдером; выдавать этот grant следует только для доверенной конфигурации Hermes. Все вызовы помечаются `SENSITIVE` в MANA audit/policy layer.
- `life.tasks.list`, `life.task.add` и `life.task.complete` работают с отдельным AES-GCM-файлом `mana/life-manager.bin` и Android Keystore alias `mana.life-manager.v1`. List требует `life.tasks.read`, write операции — `life.tasks.write`; grants не выдаются по умолчанию. Все вызовы помечаются `SENSITIVE`, так как список задач может раскрывать личные планы.
- `life.task.complete` всегда передаёт `approvedByUser=false`; если задача создана с `requiresConfirmation=true`, сервис отклоняет завершение. Hermes не может подделать подтверждение владельца. Отдельный delete tool не зарегистрирован.
- `receptionist.policy` возвращает текущие настройки (`playful`, задержка 10 секунд, сводки включены, неизвестные номера учитываются). `receptionist.assess_incoming_call` оценивает один номер через вложенный Hydra `contacts.lookup_phone` и сообщает только `callerKnown`/`unknownCaller`, задержку, наличие сводки и обязательность согласия владельца. Tool требует отдельный `receptionist.assessment.read`, а вложенный контактный lookup дополнительно требует `contacts.lookup` и Android `READ_CONTACTS`.
- Smart Receptionist пока работает только как policy/assessment. `callScreeningActive`, `autoAnswerEnabled`, `recordingEnabled` и `automationPerformed` возвращаются как `false`; бот не принимает/не отклоняет вызов, не записывает звук и не отправляет сообщение.
- `skills.execute` запускает сохранённый проверенный навык через Shogun; каждая нижележащая команда отдельно проверяется Hydra.

## Что ещё не подключено и не проверено

- Нет embedded Hermes Python runtime в APK. Используется отдельный companion-процесс в Termux через официальный RUN_COMMAND API; Hermes должен быть установлен владельцем отдельно.
- Upstream Hermes Termux APT package в проверенном руководстве помечен как нестабильный canary, без опубликованного stable-канала. Поэтому этот способ запуска остаётся экспериментальным до проверки upstream пакета, подписи и поведения на ARM64 Android.
- MANA MCP предоставляет consent-gated инструменты private/sensitive memory, Diary, personality, Contact Intelligence, Life Manager и policy-only Smart Receptionist. Фактическое call screening/answering требует отдельной интеграции с Android role/OEM и пока не подключено.
- HTTP реализация stateless; SSE и long-lived MCP sessions не реализованы. Совместимость с используемым Hermes MCP-клиентом должна подтверждаться live end-to-end тестом, а не только тестами нашего HTTP сервера.
- Закреплённый Hermes использует MCP Python SDK v2.3.0 с auto negotiation: сначала server/discover, затем fallback на initialize при -32601. MANA HTTP server реализует legacy initialize version 2025-03-26; этот handshake sequence покрыт regression test, но фактическое соединение с установленным Hermes ещё должно быть проверено live.
- В MANA Hermes-чате клиент захватывает только assistant_message chunks активной ACP-сессии; MANA Brain синтезирует локальный финальный ответ через Engine (allowCloud=false, sensitive=true, executeActions=false). Thought chunks не попадают в ответ пользователя. При ошибке синтеза Hermes draft показывается с явной пометкой, что MANA Brain его не финализировал.
- Встроенные Hermes tools не перехватываются MANA универсально через ACP. MANA-owned MCP tool calls проходят Hydra gate; штатные Hermes tools выполняются в Termux и подчиняются его sandbox и системе разрешений Hermes.
- Android runtime/special permissions, системные роли, sandbox и SELinux остаются под контролем Android. MANA не создаёт root и не обходит системные проверки.
- Нет подтверждённой live проверки на физическом realme RMX5566. Успешная Gradle-сборка или emulator запуск не заменяет тест на целевом устройстве.

## Следующая реализация

- Завершить и подтвердить Gradle unit tests, API 36 emulator install/launch и instrumentation tests на актуальной вершине PR.
- Подтвердить wire compatibility с установленным Hermes через официальную MCP/ACP реализацию, включая negotiated protocol version, server config, auth headers, tools/list/call, errors, notification acknowledgements и reconnect.
- Подключить MANA Brain в качестве единственного финального synthesizer для Hermes chat mode, сохранив потоковый ответ и прозрачную provenance.
- Следующие этапы: реальная Android CallScreeningService/OEM role integration только с явным согласием владельца; отдельная настройка/сохранение receptionist policy; live wire compatibility всех новых инструментов с установленным Hermes и выбранным провайдером.
- Проверить подписанный upstream Termux package и фактическую установку Hermes на ARM64; только после этого решать, можно ли сделать сопровождаемый runtime installer.
- После CI — отдельная проверка на realme RMX5566 с точным build fingerprint, process restart, cancellation и Android permission flow.

## Источники upstream

- ACP entry: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/acp_adapter/entry.py
- ACP server: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/acp_adapter/server.py
- ACP internals: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/website/docs/developer-guide/acp-internals.md
- ACP feature guide: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/website/docs/user-guide/features/acp.md
