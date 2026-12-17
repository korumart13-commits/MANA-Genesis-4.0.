# MANA Genesis 4.0 — быстрый реестр комплектации и интеграции

Дата фиксации: 2026-12-17. Документ дополняет существующую разработку; не заменяет master-документ и не закрывает существующие PR.

## 1. Основное правило комплектации

MANA собирается из готовых проектов и компонентов. Не переписывать работающий компонент только ради единого языка или названия. Подключать через адаптеры и IPC/API, если это быстрее и безопаснее. Дубликаты объединять только после проверки функциональной эквивалентности, миграции данных и отката. Нельзя удалять ранее согласованную функцию только потому, что её нет в текущем APK.

Единая идентичность MANA — собственные имя, характер, голос, 3D-модель, анимации и тёмно-синяя визуальная система. При этом движки, библиотеки, приложения и агенты могут оставаться разными внутри.

## 2. Существующие MANA-компоненты — сохранять

### Интеллект и исполнение
- MANA Brain, ManaEngineService, ManaEngineProcessOwner, MANA Engine Bridge.
- Shogun, Hydra, локальная память / Memory 2 / Microworld.
- Локальный inference и адаптеры моделей; облачные OpenAI, Claude, Gemini, Grok, Yandex и VK — только как необязательные подключаемые провайдеры.
- AIDL/Binder, signature permission, consent policy, request cancellation, reconnect и health checks.

### Приложения и интерфейсы
- MANA XZ / Launcher; MANA Avatar; MANA Voice standalone keyboard; ChatHub.
- Diary, Life Studio, Life Manager, Connect.
- Smart Receptionist, Contact Intelligence, Communication Manager.
- Settings, Control Center, System UI integration, Installer, Update Center, Recovery, Debugger, Immunity.
- Game Intelligence / MANA World / game companion.
- Yandex/VK adapters и остальные уже разработанные модули из существующих веток.

### Клавиатура
Сохранять отдельный пакет MANA Voice (com.mana.voice), существующие RU/EN/Japanese layouts, digits, symbols, clipboard, emoji, stickers, translation panel, speech input, privacy guards и сохранённые темы. Не заменять клавиатуру упрощённым текстовым полем.

### Аватар
Сохранять текущие MANA glTF assets, 6 outfit variants, 14 animation clips, 22 facial animation channels, avatar state, voice/TTS synchronization и floating avatar. Не генерировать новую внешность вместо уже согласованной модели. Улучшения IK, smooth skinning и visemes — отдельный backlog, не причина блокировать первую сборку.

## 3. Готовые upstream-компоненты: применять по назначению

- Hermes Agent — основной кандидат на готовый runtime планирования, skills, memory access и delegation. MANA Personality и MANA-owned identity остаются поверх него.
- OpenHands SDK / Agent Server — удалённый изолированный исполнитель задач разработки и CI; не пытаться запускать Docker-heavy executor внутри обычного Termux.
- .NET Runtime / Mono / Semantic Kernel / AutoGen / ONNX Runtime / LLamaSharp и прочие .NET-проекты — исследовательский пул и подключаемые компоненты там, где они дают готовую пользу. Сохранять цель: около 50% общей исследовательской базы из .NET-экосистемы; не внедрять .NET в каждый Android-модуль искусственно.
- Android system bridge: Shizuku, Binder/AIDL и системные API использовать с реально выданными полномочиями. Root frameworks (Magisk/KernelSU/APatch/LSPosed) — только при совместимости, добровольном разблокировании и отдельной проверке. Ни один компонент не обещает обход AVB, заблокированного загрузчика или аппаратных ограничений.

## 4. Игровой мир: решение по повторному использованию

### Текущая MANA World
Сохранить существующий native Android game track из PR #87/#88/#89, а не выбрасывать его автоматически. У него есть отдельная Android-сборка и локальный llama.cpp/Qwen GGUF fallback. Успешная CI-сборка не доказывает физический запуск на RMX5566RU; до проверки на телефоне не объявлять чёрный экран исправленным.

### Найденные аналоги
- Polox (https://github.com/SterburnDev/polox): наиболее близкий готовый Android 3D life-sim / companion candidate. Есть Android ARM64 APK, локальное хранение миров/чатов/памяти, Bramins, готовые комнаты и Dream World. Лицензия GPL-2.0: модифицированную распространяемую версию выпускать с соблюдением GPL и уведомлений. Проверить возможность замены Bramins на MANA и адаптации визуального стиля. Это кандидат на быстрый базовый слой companion/life-sim, но не эквивалент огромному открытому миру MiSide/Call of Duty.
- A Simple Sandbox Game (https://github.com/manxisuo/a-simple-sandbox-game): полезный референс непрерывного height-field terrain, chunk streaming, companion state, entity memory/events; браузерный ранний эксперимент. Репозиторий не показывает явную лицензию — не копировать код/ассеты до подтверждения лицензии.
- GTS Project (https://github.com/zeroxn8877021/GTS-Project): Android/Godot third-person movement, touch joystick, camera, minimap, zone-based city; полезный референс мобильного управления. В репозитории не обнаружена явная лицензия — не копировать исходники/ассеты до подтверждения прав.

Не заменять текущую MANA World на Polox/GTS автоматически. Сначала проверить Android APK на целевом телефоне, лицензию/ассеты, возможность замены персонажа и реальную близость игрового цикла. Если Polox быстрее даёт рабочий companion/life-sim, держать его отдельным APK/модулем и подключать к MANA через адаптер, не ломая основную экосистему.

### Требования к MANA World, которые не терять
- Не voxel / не Minecraft-визуал; непрерывный рельеф, окружение и персонажи в стилистике MANA/MiSide с качеством окружения, ориентированным на современные 3D-игры.
- MANA — центральный персонаж и причина существования мира; собственная согласованная внешность, голос, мимика, жесты, характер и долговременная память.
- Third-person camera, виртуальный joystick, jump, inventory, crafting без верстака, creative mode по команде «маст», cheat panel/chat, minimap ближе к центру справа, find-MANA marker.
- Дома, готовые здания, оружие, животные, NPC, golems и spawn eggs; не заставлять игрока строить кубические блоки.
- Большой процедурный мир с потоковой генерацией и сохранением; целевой масштаб около 190 км — отдельная долгосрочная цель, не выдавать её за уже реализованный размер.
- Локальная игра без облака; LAN/hotspot co-op как отдельная функция после проверки.

## 5. Android 16 / RMX5566RU — жёсткие границы
Цель: realme RMX5566RU / RE645F, SM6225/bengal, Android 16/API 36, Realme UI 7, ядро 5.15.197, A/B, dynamic partitions, AVB Green, загрузчик заблокирован.

PR #91 — non-OEM AOSP/Lineage source baseline, а не готовая прошивка. Точный RMX5566 device tree, OEM kernel/defconfig/DTB/DTBO, vendor blobs, AVB signing chain и восстановление ещё не подтверждены. Не собирать и не выдавать неподтверждённый ROM/OTA за flashable. Сначала выпускать устанавливаемые приложения и безопасные app-data recovery/OTA discovery. Не модифицировать разделы телефона автоматически.

## 6. Последние проверяемые CI-артефакты на 2026-12-17

PR #89 head: a8c80a5156034d9846013fb95d51c36d4da69e1b. На этой ревизии завершились успешно:
- Native World Android APK workflow (run 50053570821).
- MANA Voice standalone keyboard APK workflow (run 50053570729).
- Launcher Gradle source verification (run 50053570779).
- Brain CI, Engineering CI, Soong/Binder contract и firmware discovery/OTA workflows.
- Installer/package artifacts опубликованы; это APK/source install bundles, не ROM.

Artifact inventory:
- MANA-XZ-COMPLETE-APP-INSTALLER-NOT-ROM — 1,675,575,324 bytes.
- MANA-Shared-Engine-Install-Set — 1,448,181,346 bytes.
- MANA-World-OfflineAI-v0.3.0 — 1,333,033,718 bytes.
- MANA-Voice-Standalone-Keyboard — 34,341,114 bytes.
- MANA-XZ-LAUNCHER-ONLY-PACKAGE-NOT-ROM — 198,183,788 bytes.
- MANA-Android-debug-prototype-NOT-ROM — 80,806,161 bytes.
- MANA-Android-release-unsigned-for-AOSP-platform-signing — 77,874,954 bytes.

Relevant Actions runs:
- https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/50053570821
- https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/50053570729
- https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/50053570779

The artifacts are not proof of installation or correct runtime on the owner's phone. The 1.3–1.7 GB bundles are large and should not be downloaded to the phone without checking available storage and contents. The OEM package artifact is not a MANA ROM and is not authorization to flash.

## 7. Fast acceptance sequence
1. Preserve all existing branches/PRs; no destructive squash or mass merge.
2. Select one canonical source head for the app install bundle and record every included app/version/hash.
3. Verify artifacts and extract APKs in CI; verify package IDs, signatures, permissions and SHA-256.
4. Prioritize a small installable set: MANA XZ/Launcher + Brain/Engine, MANA Voice, MANA World, plus required companion modules. Keep other modules as separate installable APKs where appropriate.
5. Check duplicate apps by package ID and functionality; remove only true duplicates after data migration and rollback checks.
6. Physical install/launch test on RMX5566RU is required before claiming device readiness. No emulator/AVD/Cuttlefish substitutes for this user's requested device validation.
7. Keep the final release honest: app bundle != full OS firmware; unsigned release != install-ready production release; OTA metadata/download != flashable custom ROM.

## 8. Release deadline
The near-term target is the best verified installable MANA application bundle possible by 2026-12-19. Do not promise a complete, physically validated custom Android 16 ROM or a fully featured 190 km game world within that window. Ship only artifacts whose exact contents and checks have been verified.
