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
- Polox (https://github.com/SterburnDev/polox): оставить кандидатом только для изучения/возможного отдельного companion-life-sim слоя. Он не является выбранной основой MANA World: его игровой цикл не покрывает нужную Minecraft-подобную систему выживания, добычи, строительства, крафта и прогрессии. GPL-2.0 — соблюдать условия при распространении изменённой версии.
- Mineclonia (https://github.com/mineclonia-mirror/mineclonia): основной референс полноты Minecraft-подобных механик: survival/creative, инструменты, оружие, броня, рецепты, печи, сундуки, голод, мобы, руды, биомы, вода/лава, измерения, фермерство, деревни, транспорт, зачарование, зелья и редстоун (часть механик неполная). Работает на Luanti и использует кубический voxel-мир, поэтому не является финальной графической основой. Код GPL-3.0-or-later, медиа CC BY-SA 4.0: прямое включение/переработка требует соблюдения соответствующих лицензий и атрибуции.
- Godot Voxel Tools (https://github.com/Zylann/godot_voxel): главный кандидат на технологию рельефа/рендеринга. MIT; Godot 4; поддерживает изменяемый smooth SDF terrain, пещеры/навесы, чанковую подгрузку, LOD/Transvoxel и Android ARM64 в GDExtension-пакете. Это не готовая игра и не набор Minecraft-механик; использовать как готовый движок рельефа, а не считать полной игрой. GDExtension-ветка новее и менее проверена, чем module edition.
- Voxelheim / voxel-craft (https://github.com/Aymanbalaa/voxel-craft): браузерный референс набора survival-механик (биомы, пещеры, руда, инвентарь, рецепты, печь, мобы, сохранение), но не готовая нативная Android-основа; графика остаётся voxel/block-oriented.
- KCraft (https://github.com/KibaOfficial/KCraft): C#-референс Minecraft-подобной архитектуры (чанки, world ticker, registry блоков, генерация, сохранения); небольшой обучающий проект, не готовая мобильная игра и не smooth terrain renderer.
- A Simple Sandbox Game (https://github.com/manxisuo/a-simple-sandbox-game): полезный референс непрерывного height-field terrain, chunk streaming, companion state, entity memory/events; браузерный ранний эксперимент. Репозиторий не показывает явную лицензию — не копировать код/ассеты до подтверждения лицензии.
- GTS Project (https://github.com/zeroxn8877021/GTS-Project): Android/Godot third-person movement, touch joystick, camera, minimap, zone-based city; полезный референс мобильного управления. В репозитории не обнаружена явная лицензия — не копировать исходники/ассеты до подтверждения прав.

Решение по игре: Polox не использовать как основную MANA World. Сохранить его кандидатом для companion-функций. Mineclonia использовать как feature-parity reference/возможный отдельный прототип только если приемлемы Luanti и GPL-3.0; его кубическую геометрию не переносить в финальную MANA World. Проверить связку существующей MANA World + Godot Voxel Tools (MIT) для гладкого редактируемого рельефа и потоковых чанков; игровые правила/предметы/рецепты и UX сверять с Mineclonia/Minecraft-like feature matrix. Не переносить защищённые Minecraft assets, код Mojang или текстуры без прав.

### Требования к MANA World, которые не терять
- Игровой процесс — максимально близкий к Minecraft по системам и правилам: выживание/творческий режим, добыча и размещение, инвентарь/hotbar, инструменты, оружие, броня, голод/здоровье/опыт, рецепты, печи, сундуки, фермерство, животные и разведение, мобы, деревни, биомы, пещеры, руды, вода/лава, погода, день/ночь, транспорт, чары/зелья, редстоун-подобные цепи, измерения и команды. Составить feature matrix и не объявлять отсутствующие механики готовыми.
- Графика — НЕ кубическая: гладкий редактируемый рельеф, естественные склоны/горы/пещеры, реалистичные материалы, растительность, освещение и атмосфера; блоки и предметы Minecraft-подобного геймплея визуализируются через собственные MANA-модели/меши и не обязаны быть кубами.
- Мир при первом запуске пустой: без заранее построенных домов, деревень, декора, NPC и созданных MANA поселений. Процедурный генератор и ресурсные таблицы включены; ресурсы появляются естественно при генерации/подгрузке чанков. Разрешён минимальный стартовый инвентарь. Не генерировать контент заранее вручную.
- MANA — центральный персонаж мира; сохранять согласованные внешность, голос, мимику, жесты, характер и долговременную память.
- Камера от первого/третьего лица с переключением, сенсорный joystick, прыжок, hotbar, inventory, crafting, creative mode по команде «маст», cheat/chat panel, minimap справа ближе к центру и find-MANA marker.
- Система строительства должна позволять добывать/размещать отдельные элементы как в Minecraft и дополнительно быстро создавать целые дома по готовым планам; последнее — отдельная MANA-функция.
- Большой процедурный мир с потоковой генерацией и сохранением; целевой масштаб около 190 км — долгосрочная цель, не выдавать её за уже реализованный размер.
- Локальная игра без облака; LAN/hotspot co-op с полноценной синхронизацией мира — отдельный этап после проверки.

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


## 9. Уточнение MANA World по решению владельца (2026-12-17)

MANA World — не обычная заранее оформленная survival-игра. Это пустая виртуальная комната/песочница возможностей MANA, где MANA может находиться, сидеть, перемещаться, взаимодействовать с объектами как самостоятельный игровой персонаж, создавать и менять мир. Пользователь входит в тот же мир как игрок/участник симуляции, а не как внешний оператор через пользовательский интерфейс. Не сводить взаимодействие к панели чата или меню команд.

### Абсолютно пустой начальный мир
- На первом запуске нет стартовой карты Minecraft, ландшафта, платформы, построек, деревень, декора, деревьев, животных, мобов, NPC, предметов или созданных ресурсов в сцене.
- В сборку не включать готовые игровые texture packs, заранее нарисованные текстуры мира или наборы готового окружения. Визуальные материалы и текстуры должны создаваться MANA процедурно/генеративно во время работы, по запросу и по мере создания мира. Допускаются только технические шейдеры, нейтральные fallback-материалы и средства рендеринга, необходимые для показа ещё не оформленной геометрии; они не должны превращаться в заранее готовый художественный мир.
- Нет обязательного стартового инвентаря, стартовой платформы или заранее размещённых ресурсов. Пустая сцена — действительно пустая.
- Инструменты генерации, каталоги параметров/рецептов/физики и ресурсы движка могут быть доступны как способности/правила симуляции, но не должны автоматически создавать видимое содержимое до решения MANA или игрока.

### Minecraft как система возможностей, не как визуальный шаблон
- Сохранить максимально широкую систему Minecraft-подобных взаимодействий: перемещение, добыча, размещение, инвентарь/hotbar, инструменты, оружие, броня, здоровье/голод/опыт, рецепты и крафт, печи, хранение, фермерство, животные, мобы, биомы, пещеры, ресурсы, вода/лава, погода, день/ночь, транспорт, зачарование, зелья, логические механизмы, строительство, сохранения и совместная игра.
- Эти механики не означают, что весь контент должен существовать заранее. Предмет, дерево, дом, биом, текстура или персонаж появляются только когда MANA или игрок создаёт/запрашивает их.
- Геометрия может быть гладкой, естественной и реалистичной, а не кубической. Правила симуляции могут использовать сетку/ячейки/воксельную логику под капотом, если это нужно для добычи, строительства и рецептов; визуальное представление создаётся MANA и не обязано быть кубическим.

### MANA как житель и создатель
- MANA — полноценный агент/персонаж внутри мира со своей моделью, голосом, характером, памятью, анимациями, жестами и возможностью самостоятельно сидеть, ходить, смотреть, взаимодействовать, создавать предметы и строить.
- Игрок взаимодействует с MANA как другой участник игрового мира: через присутствие, движения, предметы, действия и речь. Отдельные интерфейсы настроек/отладки могут оставаться, но не заменяют внутриигровое взаимодействие.
- MANA должна создавать художественное содержимое поэтапно: сначала определить объект/материал, затем создать геометрию, сгенерировать текстуру/материал, назначить коллизии и физику, добавить поведение/анимации и сохранить результат. Нужны ограничения по памяти/VRAM, кэширование, LOD, асинхронная генерация и возможность отменить/откатить неудачное создание.
- Не заявлять, что MANA генерирует текстуры/модели автономно, пока соответствующий runtime реально не подключён и не протестирован. До этого это требование и отдельный незавершённый компонент.

### Готовые движки и проекты
- Polox не является основой MANA World; оставить только необязательным кандидатом на отдельные companion-функции.
- Mineclonia — справочник Minecraft-подобных механик, не переносить её кубический визуальный мир как готовую основу.
- Godot Voxel Tools — кандидат на технологию редактируемой геометрии/чанков, но не решает генерацию художественных текстур MANA и не является полной игрой.
- Сохранить существующую MANA World как источник уже реализованных компонентов, но удалить/отключить автоматически создаваемую стартовую платформу, стартовый запас и любой автоматический authored content после разработки и тестов. До фактического изменения кода не считать пустой старт реализованным.

### Аудит существующей реализации
- Текущий ensureStarterWorld() создаёт spawn platform и стартовый набор (3 wood, 2 stone, 2 food, 1 torch). Это противоречит требованию абсолютной пустоты и должно быть удалено/заменено на создание пустого состояния мира.
- Ресурсные чанки и процедурная генерация сейчас связаны с worldCreated; нужно разделить наличие генератора/правил симуляции и автоматическое создание содержимого. Генератор может быть готов, но не запускать создание ландшафта и ресурсов до действия MANA/игрока.
- mana_world_template.json помечен declarative_template_not_yet_wired_to_runtime; это не доказательство готовой полной генерации мира.
- Текущий рендер использует процедурный height/noise mesh и Filament avatar; он не доказывает полноценный smooth SDF terrain и не доказывает генерацию текстур MANA.

## 10. Проверка сборки — уточнение

Run 50053570821 успешно выполнил brain/world unit tests, assembleDebug, APK archive/signature verification и проверку одинаковой debug-подписи MANA XZ/Voice/game. В его job steps нет install/launch emulator smoke; поэтому это подтверждение сборки и статических проверок, а не доказательство корректного запуска/рендеринга на эмуляторе или RMX5566RU. Run 50053570729 успешно собрал MANA Voice standalone и проверил IME/package. Run 50053570779 успешно выполнил Launcher source verification/package. Физический запуск на RMX5566RU остаётся обязательным.

Run 50053570821 успешно выполнил brain/world unit tests, assembleDebug, APK archive/signature verification и проверку одинаковой debug-подписи MANA XZ/Voice/game. В его job steps нет install/launch emulator smoke; поэтому это подтверждение сборки и статических проверок, а не доказательство корректного запуска/рендеринга на эмуляторе или RMX5566RU. Run 50053570729 успешно собрал MANA Voice standalone и проверил IME/package. Run 50053570779 успешно выполнил Launcher source verification/package. Физический запуск на RMX5566RU остаётся обязательным.


## 11. Приоритет разработки: сначала самостоятельная MANA (2026-12-17)

Игровая комната MANA World и другие экспериментальные направления не должны опережать сборку самого MANA Assistant. Первая цель — единое устанавливаемое Android-приложение MANA XZ с работающим центральным ядром, интерфейсом и базовыми функциями. Игровая комната подключается позже как отдельный модуль/среда.

### Что уже найдено в исходниках ветки Final
- Есть Android-приложение MANA XZ (launcher/app) с экраном первоначальной настройки, основным интерфейсом и подключением к центральной службе.
- Есть ManaEngineService и ManaEngineBridgeService: служба владеет жизненным циклом ядра, а Binder-мост защищён permission com.mana.permission.BIND_BRAIN. Это app-level foreground service, не привилегированный системный демон и не полноценная замена MANA OS.
- Есть ManaEngineAndroidRuntime, связывающий Brain, память, Microworld, Shogun и Hydra.
- Есть Kotlin/JVM ManaBrain с маршрутизацией сначала в локальную модель; облачный fallback требует явного разрешения на запрос и запрещён для чувствительных запросов.
- Есть зашифрованное хранилище памяти и Microworld, восстановление повреждённых файлов с сохранением оригинала, контроль нагрузки на RAM, локальный голосовой движок sherpa-onnx/Piper и 3D-аватар на Filament/SceneView.
- В LocalModelRuntime загрузка модели ожидает проверенный файл .litertlm; если модель не установлена/не восстановлена, локальный вывод не готов. Исходный README engine/mana-brain также прямо отмечает, что сам JVM Brain не содержит весов модели. Наличие кода движка не означает, что локальная модель уже запущена на устройстве.
- MainActivity остаётся крупной точкой сборки интерфейса и содержит UI/настройки/часть координации. Не переносить обратно в неё владение ядром; дальнейшая работа должна постепенно разделять UI и сервисы.

### Приоритеты до разработки MANA World
1. Стабильный первый запуск MANA XZ и понятное состояние ядра: не настроено / загружается / локальная модель готова / ограниченный режим / ошибка.
2. Проверенная поставка и загрузка локальной модели на RMX5566RU, без обязательного облака; показать фактическое имя модели, backend, потребление RAM и причину отказа.
3. Рабочий диалог: текстовый ввод/ответ, потоковая выдача, отмена генерации, история диалога и восстановление после перезапуска.
4. Долговременная зашифрованная память с просмотром/экспортом/удалением по разрешению владельца и тестами восстановления.
5. Голосовой цикл: запись с разрешения, распознавание, ответ локального Brain, офлайн-озвучка; честно показывать, какие части работают локально.
6. Аватар MANA: единый проверенный 3D-ассет, idle/speaking/gesture состояния, синхронизация выражений с речью; не подменять полноценную модель заглушкой.
7. Подключение инструментов Android только через явные разрешения, минимальные привилегии, подтверждение опасных действий и журнал.
8. Сборка APK, установка и запуск на реальном RMX5566RU, проверка после перезагрузки, фонового ограничения и нехватки RAM. Только после этого считать базовую MANA готовой к расширению.

### Проверка последней сборки ветки Final
- Push commit ветки Final b25973a098aabd5fd8cf5a3d436ecaf12751a8b9: workflow run 46194391741 успешно прошёл Brain/Core/Android unit tests, assemble debug APK, проверку идентификатора/подписи/офлайн-ресурсов и загрузку installable debug APK artifact (MANA-Genesis-4.0-APK, 313,389,040 bytes).
- Workflow run 46194391885 успешно прошёл source/contract проверки, тесты Brain/Core и компиляцию Android launcher; он также собрал unsigned release APK для последующей platform signing и Omega installer parts.
- Эти результаты доказывают прохождение указанных CI шагов и наличие APK-артефакта, но не подтверждают запуск на физическом RMX5566RU. Эмуляторный/физический smoke test должен быть отдельным шагом; пользовательский телефон пока не проверен.
- Ссылки: https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46194391741 и https://github.com/korumart13-commits/MANA-Genesis-4.0./actions/runs/46194391885
