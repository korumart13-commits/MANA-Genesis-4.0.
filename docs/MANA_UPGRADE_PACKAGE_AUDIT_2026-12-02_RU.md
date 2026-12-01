# MANA — аудит предоставленного комплекта для безопасного обновления

Дата проверки: 2026-12-02

## Полученные архивы
- Debug prototype ZIP: содержит `app-debug.apk`.
- Unsigned release ZIP: содержит `app-release-unsigned.apk` и SHA256SUMS.
- Source ZIP: содержит исходный проект, зеркало полного комплекта и build kit.
- Pixel 6 release-gate logs: logcat, crash buffer, exit info, meminfo.

## Проверенные факты
- Debug APK SHA-256: `4e11f2be37d7c3baa802346c7619236df5b6abcb9b1d4fd0845753bb53296eda`.
- Unsigned release APK SHA-256: `c6dda756004a95abeb68786c70b74d0aaa2c0171c7921b6614ad176a4e9e93df`; совпадает с SHA256SUMS.
- Оба APK содержат `liblitertlm_jni.so` и ресурсы 3D-аватара.
- Веса Gemma в этих APK не обнаружены.
- В архивах не найден отдельный файл ключа подписи: JKS, keystore, P12, PFX, PEM или приватный signing key.
- Release APK прямо обозначен как unsigned и не готов к установке.
- В исходном AOSP-проекте `app/build.gradle.kts`: applicationId `com.mana.os`, minSdk 29, versionCode 40, versionName 4.0.0; debug variant добавляет суффикс `.debug`.
- Pixel 6 logs показывают успешную установку/обновление `com.mana.launcher` и PackageManager `Retain data and using new`. Это тестовый Pixel 6, не доказательство совпадения подписи на realme RMX5566RU.
- В meminfo: `No process found for: com.mana.launcher` в момент снимка.
- Crash buffer содержит повторные SIGABRT в Bluetooth-процессе `droid.bluetooth`; имеющихся данных недостаточно, чтобы связать их с MANA.

## Не подтверждено
- Совпадение сертификата новой сборки с установленной на realme MANA.
- Полная идентичность package/version/signature всех APK: Android SDK apkanalyzer/apksigner недоступны в среде анализа.
- Успешная сборка исходников здесь.
- Повторное использование Gemma, уже лежащей на телефоне.
- Завершённость всех заявленных модулей.

## Безопасный вывод
Не устанавливать unsigned APK, не удалять приложение и не очищать данные. Для in-place update требуются тот же package ID, более высокий versionCode и совместимый сертификат подписи. Новый ключ не заменяет старый. Если старый release key утрачен, нужно сначала разработать и проверить резервное копирование/миграцию данных; нельзя обещать обновление поверх установленной версии.

## Следующий шаг
Сверить сертификат APK, реально установленного на realme, с кандидатом на обновление. Если ключ подписи недоступен, перейти к отдельному плану миграции данных, не затрагивая текущую установку.
