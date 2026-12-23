# MANA Genesis 4.0 — карта заимствования готовых компонентов

Дата проверки: 2026-12-23  
Базовая ветка: `main`  
Назначение: ускорить сборку единой MANA за счёт готовых проектов, не создавать конкурирующие ядра и не объявлять неподключённые библиотеки готовыми.

## Главный принцип интеграции

MANA остаётся одним продуктом, одной идентичностью и одним владельцем канонической памяти/состояния. Внешние проекты подключаются только как библиотеки, движки, протоколы или необязательные сервисы. Они не становятся отдельными личностями MANA.

Точки подключения, уже присутствующие в репозитории:

- `LocalInferenceRuntime` — общий контракт локального инференса в Android-приложении.
- `ManaShogun` и `ManaHydraRegistry` — планирование и реестр разрешённых возможностей.
- `ManaConnectorRegistry` / `ManaServiceConnector` — единый каталог внешних сервисов и провайдеров.
- `ManaBackgroundJobStore` — контракт очереди фоновых задач.
- `ManaSecurityService` — тестируемая политика разрешений; не заменяет Android permissions, Binder caller checks или SELinux.
- `ManaEngineProcessOwner` и Binder-границы — единственное владение жизненным циклом Brain/Engine.

## Отобранные компоненты

| Приоритет | Проект | Что взять | Как подключать | Статус |
|---|---|---|---|---|
| P0 | [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) | Локальный inference на Android, GPU/CPU backends, tool calling и модельный runtime | Уже подключён в `launcher/app`; сохранить за `LocalInferenceRuntime` | READY — зависимость присутствует; фактическая работа модели на RMX5566 ещё не подтверждена |
| P0 | [llama.cpp](https://github.com/ggml-org/llama.cpp) | Второй локальный backend для GGUF, ARM64 CPU-first | Существующий `ManaLlamaCppConnector` оставить адаптером; JNI .so и Android binding подключать только после сборки и parity-тестов | PARTIAL — Kotlin-контракт есть, наличие рабочего JNI-бинарника не подтверждено |
| P1 | [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | Offline ASR/TTS/VAD и голосовые модели | Отдельный голосовой адаптер за текущим Voice API; не заменять Android SpeechRecognizer до сравнения качества, размера и расхода ресурсов | PLANNED |
| P1 | [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk) | Стандартный протокол подключения внешних инструментов/серверов | MCP-клиент как один из адаптеров Hydra; каждое действие проходит MANA permission gate и отдельную авторизацию | PLANNED — требуется зафиксировать ревизию и проверить лицензии файлов из-за перехода проекта с MIT на Apache-2.0 |
| P1 | [libp2p JVM](https://github.com/libp2p/jvm-libp2p) | Peer identity, защищённые каналы, мультиплексирование, discovery/relay как транспортная основа | Изолированный транспортный модуль для «Интернета волос»; только после проверки Android-сборки, API, relay/NAT и расхода батареи | PLANNED / EXPERIMENTAL — Android совместимость заявлена, но production-использование Android не подтверждено |
| P1 | [P2pKit](https://github.com/p2pKit/P2pKit) | Аутентифицированное обнаружение устройств, защищённые LAN-сессии и передача файлов | Использовать как возможный первый локальный канал «телефон ↔ доверенное устройство»; не считать глобальной mesh-сетью | PLANNED — версия 0.7.0-rc3; LAN-only, без internet signaling, NAT traversal и relay |
| P2 | [Cognee](https://github.com/topoteretes/cognee) | Граф знаний, извлечение сущностей и связей, retrieval поверх источников | Только необязательный серверный/облачный индекс знаний; каноническая личная память MANA остаётся локальной и под контролем владельца | PLANNED — Apache-2.0; Python/server stack не встраивать в Android APK |
| P2 | [OpenHands SDK](https://github.com/All-Hands-AI/OpenHands) | Разделение agent core / tools / workspace, события и воспроизводимость задач | Применить как архитектурный образец для MANA Engineering Lab и удалённых build workers; не включать серверный SDK в телефон | PLANNED — использовать только подходящие серверные пакеты после проверки конкретной ревизии |
| P2 | [LightAgent](https://github.com/wanxingai/LightAgent) | Идеи workflows, memory hooks, tracing и MCP-интеграции | Только сравнение архитектуры; не ставить поверх Shogun и не создавать второй оркестратор | NOT ADOPTED — Python framework дублирует роли уже существующих MANA-модулей |
| P2 | [LocalHarness](https://github.com/ahwurm/localharness) | Идея единого permission gate перед каждым tool call и плагинной архитектуры | Перенести требования в Hydra contract/tests; не переносить Linux/Python runtime в Android | NOT ADOPTED — дублирует MANA Engine/Hydra |

## Что не копировать

1. Полные приложения-ассистенты и вторые agent runtimes: они создадут конкурирующее управление идентичностью, памятью и планированием.
2. OpenHands/LightAgent/LocalHarness целиком в APK: серверные Python/Linux-компоненты не являются Android-модулями.
3. Cognee как единственную память: удалённый граф знаний не должен становиться единственным источником личности или приватной памяти MANA.
4. P2pKit как решение всей распределённой сети: он покрывает локально достижимые устройства, но не обеспечивает relay/NAT traversal и глобальную маршрутизацию.
5. Одновременное включение LiteRT-LM и llama.cpp как двух независимых мозгов: оба должны быть взаимозаменяемыми backend-ами одного MANA Engine.

## План интеграции

### Этап 1 — локальное ядро

1. Сохранить LiteRT-LM как текущий рабочий путь приложения.
2. Довести llama.cpp до единого `LocalInferenceRuntime` контракта: load/unload, generate, cancellation, timeout, memory limits и health.
3. Прогнать одинаковые тесты обеих реализаций: корректность ответа, first-token latency, tokens/sec, peak RAM, нагрев, батарея и стабильность на RMX5566.
4. Не выбирать default backend по названию или размеру модели — решение только по результатам реального устройства.

### Этап 2 — инструменты и голос

1. Создать MCP adapter внутри Hydra, не открывая инструменты напрямую модели.
2. Добавить тесты default-deny, отзыва доступа, истечения grant, чувствительных данных и подтверждения consequential actions.
3. Сравнить sherpa-onnx с системным on-device SpeechRecognizer на русском, английском и японском.
4. Добавлять voice runtime только при измеримом преимуществе и приемлемом размере APK/моделей.

### Этап 3 — «Интернет волос»

1. P2pKit — кандидат для первоначального доверенного LAN pairing.
2. libp2p JVM — кандидат для более широкого transport/discovery/relay слоя, но его Android production readiness нужно отдельно доказать.
3. Любой вычислительный узел подключается только по явному согласию владельца, с взаимной аутентификацией, минимальными правами, журналом, лимитами и кнопкой отзыва.
4. Узлы предоставляют ресурсы MANA, но не создают собственные независимые личности или конкурирующие канонические памяти.
5. До проверки transport/security/energy нельзя включать фоновое mesh-подключение по умолчанию.

### Этап 4 — память и разработка

1. Сохранить локальную зашифрованную память MANA как canonical state.
2. Cognee рассматривать только как индекс/граф знаний с provenance и возможностью полного отключения.
3. Перенести в Engineering Lab проверяемые идеи OpenHands: изолированные workspaces, журнал событий, повторяемость и разделение core/tools/workspace.
4. Изменения ядра и памяти проходят тесты, checkpoint и owner approval.

## Лицензии и происхождение

- LiteRT-LM: Apache-2.0. Upstream repository currently lists v0.21.0; MANA remains pinned to 0.17.1 until a deliberate compatibility and device test.
- llama.cpp: MIT.
- sherpa-onnx: Apache-2.0. Android package 2.0.4 is published; its native libraries and model assets must be budgeted separately.
- libp2p JVM 1.4.0: dual MIT / Apache-2.0 (Permissive License Stack); Android sample exists, but upstream says production Android use is not known.
- P2pKit: Apache-2.0; опубликованный RC должен быть зафиксирован по tag/commit и checksum.
- Cognee: Apache-2.0.
- MCP Kotlin SDK: проект переходит с MIT на Apache-2.0; отдельные ранее внесённые файлы могут сохранять MIT. Нужна проверка конкретной ревизии и notices.
- OpenHands: SDK описан как MIT в опубликованной работе; перед копированием исходников проверить актуальные license files и notices выбранной ревизии.

В корневом списке репозитория на дату аудита отдельный LICENSE не обнаружен. До копирования исходного кода необходимо определить лицензию самого MANA и вести `THIRD_PARTY_NOTICES` с точными ревизиями, лицензиями и изменениями. Простое использование библиотеки как зависимости не означает, что её исходники можно переименовать или убрать авторские notices.

## Проверка текущего состояния MANA

- В Android-модуле уже объявлена зависимость `com.google.ai.edge.litertlm:litertlm-android:0.17.1`.
- `LocalInferenceRuntime` уже задаёт backend-neutral контракт.
- В `os/core` присутствуют `ManaLlamaCppConnector`, `ManaShogunHydra`, `ManaIntegrationHub`, `ManaSecurityService` и контракт фоновой очереди.
- `ManaLlamaCppConnector` вызывает `System.loadLibrary("mana_llama_jni")`; это не доказывает, что соответствующая нативная библиотека уже собрана и поставляется.
- В PR #93 Android launcher compile, release APK assembly, Brain/Core tests и source-contract checks прошли в проверенных CI jobs. Два emulator release-gate jobs завершились тайм-аутом на шаге локального inference/lifecycle после 90 минут; это не подтверждает успешный inference на эмуляторе или RMX5566.
- PR #93 остаётся открытым; его нельзя считать интегрированным в `main`.

## Критерий READY

Компонент получает статус READY только после того, как:
1. Зафиксированы upstream URL, commit/tag, лицензия и notices.
2. Есть реальный код интеграции через существующий MANA interface.
3. Пройдены compile и unit/contract tests.
4. Проверены отключение, отказ, потеря сети/процесса и отзыв разрешения.
5. Для device/runtime-функций есть измерения на целевом устройстве.
6. Нет второй личности, второго источника canonical memory или обхода Hydra/Android permission boundary.

До выполнения этих пунктов компонент остаётся PARTIAL, PLANNED или EXPERIMENTAL.


## Fresh compatibility checks (2026-12-23)

- Google AI Edge currently documents LiteRT-LM Android 0.20.0 and upstream README reports v0.21.0. MANA's app currently pins 0.17.1. Keep the existing pin until a controlled upgrade build and RMX5566 inference comparison pass; do not equate upstream latest with device-ready.
- The current LiteRT-LM Android guidance requires Engine initialization off the UI thread, a single-thread owner for Engine/Conversation operations, exactly-once close semantics, and model files outside the APK. The existing `LocalModelRuntime` already uses a dedicated single-thread executor and keeps weights outside the APK; the cancellation/lifecycle behavior still needs more tests.
- MCP Kotlin SDK 0.16.0 is published to Maven Central. Maven metadata reports MIT for that artifact; the upstream repository states new contributions are Apache-2.0 while existing code remains MIT. Its published metadata declares Kotlin stdlib 2.4.21; the MANA Gradle build currently uses Kotlin plugin 2.4.0. Keep MCP in compatibility hold rather than forcing a dependency update through the app.
- sherpa-onnx Android 2.0.4 has an Android artifact, but its model assets and native ABI payload need a separate size/performance trial before adoption.
- libp2p JVM 1.4.0 has an Android example; upstream notes no known production Android use. Treat it as experimental transport, not a proven phone mesh stack.
