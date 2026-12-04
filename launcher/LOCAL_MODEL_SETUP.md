# MANA XZ — офлайн Qwen3 и llama.cpp

## Единственная обязательная локальная модель

Основной локальный inference в этой конфигурации — **Qwen3 1.7B Q4_K_M GGUF через llama.cpp/GGML JNI**.

- Файл: `Qwen_Qwen3-1.7B-Q4_K_M.gguf`
- Размер: около 1,28 ГБ.
- SHA-256: `72c5c3cb38fa32d5256e2fe30d03e7a64c6c79e668ad84057e3bd66e250b24fb`
- Источник: `bartowski/Qwen_Qwen3-1.7B-GGUF` на Hugging Face.
- Лицензия: Apache-2.0.
- Runtime: репозиторный JNI bridge к llama.cpp/GGML.

Gemma не входит в целевую конфигурацию и не является обязательной зависимостью MANA XZ.

## Один APK без загрузки модели после установки

Gradle task `prepareManaOfflineQwen` скачивает pinned GGUF только во время CI/build, проверяет SHA-256 и добавляет файл в APK как uncompressed asset `assets/mana/models/Qwen_Qwen3-1.7B-Q4_K_M.gguf`.

На первом запуске `ManaGgufModelStore.installBundledQwen3()`:
1. проверяет, не установлен ли уже валидный Qwen3;
2. если нет — копирует GGUF из APK assets в приватную папку приложения;
3. проверяет длину и SHA-256 через атомарный менеджер моделей;
4. активирует только прошедшую проверку модель.

После установки APK сетевой запрос для получения весов не выполняется. Нужен запас внутреннего хранилища под копию GGUF и временный файл безопасной установки.

`ManaEngineProcessOwner.ensureSavedModelLoaded()` выполняет проверку локального llama.cpp provider и короткую генерацию. Ошибка запуска не должна выдавать локальный inference за готовый: она фиксируется в журнале, при этом MANA Engine Core остаётся доступен.

## Состав APK

- MANA Brain и MANA Engine;
- llama.cpp/GGML JNI библиотеки;
- встроенная Qwen3 GGUF;
- русский офлайн Piper voice;
- 3D-аватар и UI;
- остальные Android-модули проекта.

## CI и проверки

Workflow `.github/workflows/mana-xz-one-apk.yml`:
- собирает APK;
- проверяет подпись APK;
- проверяет package id;
- проверяет наличие llama.cpp/GGML библиотек и Qwen3 asset;
- повторно сверяет SHA-256 встроенного файла;
- публикует единый артефакт `MANA-XZ-single-APK`.

Debug APK остаётся тестовой сборкой. Для постоянных обновлений требуется production signing key. Физическая проверка на Realme RMX5566RU (первый запуск, свободное место, RAM, скорость генерации, нагрев и длительная стабильность) должна быть выполнена отдельно.
