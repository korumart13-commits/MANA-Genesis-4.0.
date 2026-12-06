# Реальный протокол Hermes для MANA: ACP + MCP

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
- Первые engine capabilities в Hydra: `memory.search_public`, `memory.public_stats`, `skills.find`, `skills.execute`, `engine.status`, плюс существующие Android device tools.
- `memory.search_public` выдаёт только элементы с явно заданной классификацией `PUBLIC`. Личная, чувствительная и секретная память, Diary и сырые шаблоны навыков в Hermes MCP по умолчанию не экспортируются. `skills.execute` запускает сохранённый проверенный навык через Shogun; каждая нижележащая команда отдельно проверяется Hydra.

## Что ещё не подключено и не проверено

- Нет готового Hermes runtime/process launcher в Android APK. ACP transport и session client — реализованный слой протокола, но он не запускает сам Hermes Python runtime.
- Поэтому MCP endpoint и конфигурация ACP готовы как компоненты интеграции, но end-to-end сеанс с живым Hermes на RMX5566 ещё не подтверждён.
- HTTP transport реализует JSON request/response path Streamable HTTP; server-sent events и long-lived MCP sessions пока не реализованы. Клиент должен использовать stateless HTTP request/response совместимость.
- Текущий MANA Hydra catalog расширен, но это ещё не все запланированные модули. Diary, приватная память, контакты, Life Manager и другие персональные модули требуют отдельного permission-aware экспонирования.
- Текущие Android capabilities не создают root, не обходят Android runtime/special permissions и не заменяют системные проверки.
- На проверенном upstream snapshot Hermes Python требует `>=3.11,<3.15`; upstream на том snapshot документировал Android/Termux runtime как нестабильный/canary. Ограничения фонового исполнения Android сохраняются.
- Ни одна сборка APK, физическая установка или проверка на realme RMX5566 не считается пройденной только по наличию исходников или unit tests.

## Следующая реализация

- Подключить проверенный Hermes ACP process/runtime к Android lifecycle (embedded ARM64 runtime или явно включаемый companion); обеспечить надёжный start/stop, process death recovery, foreground/service constraints и отсутствие зависаний UI.
- Проверить MCP HTTP протокол с официальным MCP SDK Hermes, включая negotiated protocol version, request headers, tool discovery/calls, error responses, notification acknowledgements и reconnect.
- Добавлять Diary, Life Manager, personality и приватную память только с точной политикой consent: allow once/session/always, persistent encrypted grants и аудит. Личные данные не должны попадать в облачную модель без отдельного согласия.
- Дополнить тесты duplicate IDs, malformed JSON-RPC, invalid headers, body limits, connection saturation, cancellation и endpoint shutdown.
- Только затем запускать полный Android build, emulator install/launch и отдельное тестирование на RMX5566. Не объявлять интеграцию полностью готовой до этого этапа.

## Источники upstream

- ACP entry: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/acp_adapter/entry.py
- ACP server: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/acp_adapter/server.py
- ACP internals: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/website/docs/developer-guide/acp-internals.md
- ACP feature guide: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/website/docs/user-guide/features/acp.md
