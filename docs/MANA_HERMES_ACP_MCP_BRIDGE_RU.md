# Реальный протокол Hermes для MANA: ACP + MCP

**Проверенный upstream snapshot:** `61898f28d33599c47e98aa9bb4c9e54019256bad`.

## Что выяснилось при аудите исходников

Hermes Agent умеет запускаться как ACP-сервер командой `hermes acp` (или `hermes-acp`). Это JSON-RPC по stdio. Реализация находится в `acp_adapter/entry.py` и `acp_adapter/server.py`; сервер оборачивает Hermes AIAgent, ведёт сессии, принимает prompt/cancel, отправляет `session/update` события и поддерживает permission requests.

Важное уточнение: ACP tool activity — это в основном события отображения уже исполняемых Hermes инструментов. Это **не** универсальный канал, через который MANA перехватывает каждое внутреннее действие Hermes. Поэтому нельзя считать предыдущий абстрактный `HermesToolProposal` непосредственным wire-format ACP.

## Правильная граница интеграции

1. **MANA ↔ Hermes:** нативный ACP JSON-RPC клиент. Он управляет `initialize`, `session/new`, `session/prompt`, `session/cancel`, принимает `session/update` и переводит их в события MANA UI/Brain.
2. **Hermes ↔ MANA capabilities:** отдельный MANA-owned MCP server. Hermes подключает его как MCP tool server; каждый вызов приходит на MANA dispatcher и проходит MANA capability gate до доступа к Android API, памяти, контактам, Diary или другим данным.
3. **Hermes built-in tools:** сохраняются все штатные возможности Hermes, включая `terminal`, `code_execution`, browser, web research, files, skills, subagents, automations и подключаемые MCP servers. Не вводить искусственный запрет или урезанный toolset. MANA подключает полный набор возможностей, который поддерживает зафиксированная версия Hermes и среда исполнения. Внешние действия, доступ к приватным данным и изменения устройства используют прозрачные штатные разрешения/подтверждения и аудит; эти механизмы не скрывают инструменты и не выключают их.
4. **MANA Brain:** единственный владелец личности, канонической памяти и финального ответа. Hermes session history остаётся журналом выполнения/техническим transcript, а не второй конкурирующей личной памятью.

## Протокол и ограничения

- ACP transport использует stdio JSON-RPC; stdout должен быть зарезервирован под протокол, логи — stderr.
- ACP server принимает prompt и возвращает потоковые session updates; tool progress отображается как структурированная активность.
- ACP permission requests обрабатываются MANA Host явно и последовательно: запрос показывает инструмент, действие и контекст; MANA возвращает корректное решение. Для повторяющихся доверенных действий пользователь может задать постоянное разрешение. Политика не удаляет инструмент из Hermes и не подменяет его фиктивным отказом. Все MANA-owned MCP инструменты регистрируются в общей capability registry, с одинаковыми правилами для UI, голосового управления и агента.
- Адаптер MANA не задаёт скрытый лимит количества вызовов инструментов или фиксированный предел объявленных capabilities. Бюджет на запрос применяется только если владелец явно задаст его; потоковый текст передаётся частями без потери остатка.
- Hermes ACP использует обычный Hermes provider/configuration; credentials должны находиться в защищённом runtime storage и не попадать в логи/события.
- Для Android пока нет доказанного способа безопасно и надёжно встроить Hermes runtime внутрь MANA APK. Termux package на проверенном snapshot помечен upstream как currently broken, только canary; ограничения фоновой работы Android сохраняются.

- Реализован in-process MCP dispatcher: `initialize`, `ping`, `tools/list`, `tools/call`; список строится из полного зарегистрированного Hydra tool catalog без фильтрации, а вызовы проходят через канонический MANA Engine/Hydra и его аудит. Это пока не отдельный stdio-процесс и не подключено к живому Hermes runtime.

## Следующая реализация

- Реализовать line-delimited JSON-RPC ACP transport с correlation IDs, bounded frame size, stderr-only diagnostics, timeout и process-death recovery.
- Реализовать ACP lifecycle/session/prompt/cancel и отображение `agent_message_chunk`, `tool_call`, `tool_call_update`, usage/warning/terminal outcome.
- Подключить MCP dispatcher к устойчивому stdio/IPC transport и ACP `session/new`, затем расширить catalog на все MANA модули (память, Diary, skills, personality, Life Manager и другие), не ограничиваясь текущими Hydra Android tools.
- Добавить tests на protocol framing, out-of-order responses, duplicate IDs, malformed frames, cancellation, process death, ACP permission request/response, MCP discovery/call/result и сохранение полного набора инструментов.
- Только затем выбирать способ запуска процесса: embedded Android ARM64 runtime или явно включаемый Termux companion. Не выдавать ни один путь за готовый до реального теста на RMX5566.

## Источники upstream

- ACP entry: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/acp_adapter/entry.py
- ACP server: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/acp_adapter/server.py
- ACP internals: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/website/docs/developer-guide/acp-internals.md
- ACP feature guide: https://github.com/NousResearch/hermes-agent/blob/61898f28d33599c47e98aa9bb4c9e54019256bad/website/docs/user-guide/features/acp.md