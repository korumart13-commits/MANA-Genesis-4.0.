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
