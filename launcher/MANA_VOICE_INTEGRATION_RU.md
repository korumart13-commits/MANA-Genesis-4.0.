# MANA Voice — единый APK и самостоятельное приложение

## Текущее подключение

- Исходники клавиатуры `mana-voice/app/src/main/java` компилируются непосредственно в `com.mana.launcher`.
- Ресурсы IME подключаются из `mana-voice/app/src/main/res`.
- Launcher manifest регистрирует `com.mana.voice.ManaImeService` как Android Input Method и `ManaStickerProvider` как приватный provider с выдачей временных URI-разрешений.
- Разрешение микрофона уже объявлено в основном launcher manifest.
- Workflow MANA Launcher запускается при изменениях `mana-voice/**`; отдельный workflow продолжает выпускать самостоятельный APK MANA Voice.

## Два способа установки

1. Единый MANA XZ/Launcher APK включает клавиатуру как модуль основного приложения.
2. Самостоятельный MANA Voice APK остаётся доступен для отдельной установки и использует те же исходники.

## Связь с MANA Engine

В едином MANA XZ пакете добавлена кнопка AI на панели клавиатуры:

- пользователь сам выделяет текст и нажимает AI;
- запрос поступает в локальный `ManaEngineAndroidRuntime` через `ManaApplication`;
- принудительно отключены облачные провайдеры и передача личной памяти;
- запрос помечается как чувствительный и обрабатывается локально;
- результат сначала показывается в панели клавиатуры, а вставляется только после нажатия «Вставить».

Standalone APK сохраняет все функции клавиатуры, голосового ввода, стикеров и перевода. Его отдельный процесс пока не подключён к общему Engine: для этого потребуется защищённый межприложенческий контракт и единая подпись пакетов. Открытый незащищённый Binder endpoint не используется.

## Проверка

- Gradle compile launcher и unit tests.
- Отдельная сборка standalone MANA Voice APK.
- Проверка manifest declarations и package metadata.
- Android emulator / AVD / connectedAndroidTest не используются.


## Последняя проверка standalone APK

- Workflow run: `50023474925` — SUCCESS.
- Artifact: `MANA-Voice-Standalone-Keyboard`, размер 34,328,085 bytes.
- SHA-256 архива: `e96724a9eb06af22f203fc0d51f6d346f086cdbf31f92c06bd27714840f71e41`.
- Launcher APK с включённым IME и локальным AI-панелем ожидает отдельного успешного Gradle compile; его сборка ещё не подтверждена.
