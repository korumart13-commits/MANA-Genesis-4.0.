# MANA XZ — игровой пакет «Живая квартира»

Отдельный исходный проект Godot 4.x для игрового представления Маны. Использует те же
glTF-файлы персонажа, что и Android-приложение, сохраняя одну личность и варианты одежды.

## Файлы

- project.godot — проект Godot.
- scenes/mana_apartment.tscn — главная сцена.
- scripts/mana_apartment.gd — процедурная спальня и гостиная: металлическая кровать,
  шкаф, диван, ТВ, компьютер, окно и освещение.
- scripts/mana_companion.gd — перемещение по точкам, mood-cycle, смена одежды и анимаций.
- scripts/mana_voice_bridge.gd — контракт подключения к нативному голосу.
- assets/characters/ — шесть glTF-вариантов одной MANA-модели.

## Анимации

Каждый вариант glTF включает клипы Idle, Speaking, Happy, Playful, Listening, Thinking,
Wave, Walk, Run, Nod, Laugh, Dance, Sit и Surprised. Весь персонаж связан в одно дерево
с корнем upper_body и 22 дочерними узлами корпуса/конечностей; у head есть 26 дочерних
узлов лица и волос. Повороты головы и движения корпуса передаются соответствующим
частям персонажа; координаты и ключи анимации пересчитаны с сохранением исходной позы.

Персонаж использует Walk, пока перемещается между точками квартиры. Когда он достигает
точки, запускается текущая idle/mood-анимация. Скрипт также предоставляет публичные
хуки react_to_user(), set_listening_state() и set_thinking_state() для будущего
подключения к нативному событийному мосту.

## Запуск

Открой папку game/mana-xz-world в Godot 4.x и запусти главную сцену.

## Важные ограничения

Это самостоятельный исходный проект; он ещё не встроен в Android APK. Квартира собрана
из процедурных блоков, а не из финальных текстур. Движение персонажа идёт по заданным
точкам без запечённой navmesh. Клип Walk — цикл движения конечностей на месте, а
перемещение выполняет родительская иерархия upper_body. Повороты конечностей в Dance
пересчитаны в локальные quaternion относительно вращающегося корпуса. Персонаж не имеет
полноценного production weighted skeletal rig, IK или facial blendshape rig; части
связаны иерархией glTF, но клипы всё ещё используют жёсткие keyframe-преобразования мешей. Голос приложения использует установленный
Android TextToSpeech-движок; отдельный голосовой пакет не включён.


## Weighted skeleton status

The six Android and Godot glTF variants now carry 49 animated joint nodes, 49 separate skinned-mesh nodes and 49 skin bindings. Each mesh part has normalized JOINTS_0/WEIGHTS_0 data rigidly bound to its matching joint. This establishes actual glTF skeletal skinning while preserving the existing 14 animation clips. It does not yet provide blended deformation across joints, inverse kinematics, facial blendshapes or phoneme-driven lip sync; these remain explicit release gates.


## Android build pipeline

The ARM64 Android debug package is exported by the repository GitHub Actions workflow `MANA Virtual World Android APK`. The pipeline validates the Godot project import, exports the Android preset and checks the APK archive before publishing the build artifact. A successful export is not a substitute for on-device gameplay and LAN testing.

CI note: Android SDK package names are configured as comma-separated identifiers for setup-android.

CI setup-android package list uses the action's space-delimited format.

Android CI installs the Godot Android Gradle build template before exporting the APK.

CI template installation is non-interactive and exits after installing the Android Gradle template.

CI now runs a headless 30-frame gameplay smoke test before Android packaging.

Android template installation now runs together with the Godot export operation.


## MANA World — прогрессивный открытый мир

Игровая сцена `scenes/world.tscn` сохраняет отдельную домашнюю область MANA размером 180 м
и постепенно создаёт вокруг неё процедурную сушу общей шириной 190 000 м (190 км).
Мир не строится одним гигантским мешем: активные квадраты 180×180 м генерируются при
приближении игрока и выгружаются вдали. Рельеф использует сохранённый seed, поэтому
повторно посещённые квадраты воспроизводятся детерминированно. В чанках создаются
лесные массивы и наборы собираемых ресурсов; на стартовой территории есть река, озеро,
трава, лес, ресурсы и свободная зона с домами.

MANA — центральный персонаж игрового мира, а не декоративный спутник. Её текущая игровая
логика включает самостоятельные цели (исследование, сбор, строительство, отдых и общение),
энергию, настроение, социальный показатель, собственный инвентарь и сохраняемую ленту
воспоминаний. «Дневник MANA» показывает её текущее состояние и последние события.
Её действия пока управляются локальной игровой логикой; подключение полноценной LLM/MANA
Brain к игровому циклу ещё не заявлено как готовое.

В стартовой области добавлены перемещающиеся животные. В игре есть консоль чит-кодов
(`MANA_FREEBUILD`, `MANA_RESOURCES`, `MANA_ENERGY`, `MANA_HOME`, `MANA_WORLD`).

### Связь устройств

Пункт «Устройства» открывает LAN-соединение по Wi-Fi на порту 7777: одно устройство
создаёт сервер, остальные вводят его локальный IP. Игровая сцена передаёт позиции
подключённых игроков и отображает их капсулами. Это базовая синхронизация присутствия,
а не завершённый сетевой sandbox: синхронизация построек, инвентарей, животных и
совместное сохранение мира ещё требуют реализации и проверки на реальных телефонах.

### Ограничения текущей сборки

Процедурный мир и простые геометрические модели — рабочая основа, а не финальный
визуальный уровень MiSide/Call of Duty. Чанки и ресурсы за пределами домашней зоны
перегенерируются из seed; сохранение изменений построек в дальних чанках ещё не добавлено.
Животные пока живут в стартовой области. Полноценная синхронизация всего состояния мира,
подключение реального MANA Brain/голоса, устройства Bluetooth и финальные наборы
высококачественных 3D-ассетов остаются отдельными этапами.
