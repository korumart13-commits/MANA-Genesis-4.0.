# MANA Voice — единый APK и самостоятельное приложение

## Текущее подключение

- Исходники клавиатуры `mana-voice/app/src/main/java` компилируются непосредственно в `com.mana.launcher`.
- Ресурсы IME подключаются из `mana-voice/app/src/main/res`.
- Launcher manifest регистрирует `com.mana.voice.ManaImeService` как Android Input Method и `ManaStickerProvider` как приватный provider с выдачей временных URI-разрешений.
- Разрешение микрофона уже объявлено в основном launcher manifest.
- Workflow MANA Launcher запускается при изменениях `mana-voice/**`; отдельный workflow продолжает выпускать самостоятельный APK MANA Voice.

## Почему оставлены два варианта

1. Единый MANA XZ/Launcher APK включает клавиатуру как системный модуль приложения. Это устраняет необходимость ставить отдельную клавиатуру, если пользователь использует основной пакет MANA.
2. Самостоятельный MANA Voice APK остаётся доступен для установки отдельно и использует те же исходники. Это сохраняет совместимость с отдельной установкой и обновлением.

## Граница интеграции ИИ

На этом этапе подтверждается включение IME и sticker provider в единый пакет, но не заявляется, что standalone-процесс клавиатуры уже использует общий MANA Engine Binder. Существующий backend защищён signature permission и предназначен для доверенных подписанных клиентов. Следующий этап — отдельный клиентский контракт с явным разрешением пользователя и проверкой подписи; обходить эту защиту через экспортированный открытый сервис нельзя.

## Проверка

- Gradle compile launcher и unit tests.
- Отдельная сборка standalone MANA Voice APK.
- Проверка manifest declarations и package metadata.
- Android emulator / AVD / connectedAndroidTest не используются.
