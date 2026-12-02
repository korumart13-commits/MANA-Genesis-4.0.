# MANA Model v2 — архитектура и ресурсный контракт

## Статус

- Собственный BPE tokenizer с byte fallback — Python и Kotlin реализации добавлены.
- Python reference Transformer (RoPE, RMSNorm, GQA, SwiGLU, causal mask) — реализован и протестирован.
- Собственный MANAMDL2 checkpoint с tokenizer SHA-256 — Python exporter/loader и Kotlin strict loader реализованы.
- Собственный v2 training loop — реализован; короткое синтетическое обучение прошло CI.
- Kotlin Float32 CPU inference v2 — реализован; Python → Kotlin logits parity прошёл CI для checkpoint fixture.
- Формат единого пакета MANAPKG2 — Python packager и Kotlin package installer реализованы. Android installer читает header и payload потоково во временные файлы, сверяет отдельные и общий SHA-256, отклоняет усечение/лишние байты и не держит целый пакет в RAM. После staging MANAMDL2 также разбирается потоково: в памяти остаются header, один небольшой буфер и итоговые массивы весов, без дополнительной копии всего checkpoint/payload.
- Versioned v2 installer с атомарным active pointer и rollback — реализован.
- Brain Service поддерживает v2 package install/load/rollback; MainActivity сначала проверяет v2, затем fallback на v1.
- Реальные веса и разрешённый обучающий корпус — отсутствуют; target-device performance не измерена.

Это вычислительный прототип, не готовая языковая модель. Ни одна реальная MANA v2 модель ещё не обучена.

## Kotlin runtime и Brain integration

Файлы: `ManaBPETokenizer.kt`, `ManaModelV2Checkpoint.kt`, `ManaModelV2.kt`, `ManaModelV2Installer.kt`, `ManaBrainEngine.kt`, `ManaBrainService.kt`.

- Kotlin BPE tokenizer читает тот же версионированный JSON и вычисляет SHA-256 файла.
- MANAMDL2 loader проверяет версию, схему header, конфигурацию, бюджеты весов/KV-cache, tokenizer hash, checksum, имена/порядок/формы тензоров, конечность значений и отсутствие trailing bytes. Payload читается небольшими блоками непосредственно в массивы FP32; весь файл и отдельная копия payload не материализуются в RAM.
- CPU runtime реализует RoPE, RMSNorm, GQA, causal attention и SwiGLU; генерация локальная и BPE-tokenized.
- MANAPKG2 содержит оба файла и хеши в одном install-файле; package loader проверяет длины, payload hash, tokenizer hash и checkpoint hash до установки.
- Versioned installer валидирует tokenizer/checkpoint как пару, записывает их в immutable каталог и переключает один active pointer атомарно. Предыдущая версия сохраняется, rollback проверяет её файлы перед переключением.
- Brain Engine загружает v1/v2 как изолированные candidate runtimes; неудачная загрузка не заменяет активную модель.
- Brain Service использует сериализованный worker для install/load/rollback/inference. Memory context builder ограничивает контекст UTF-8-байтами, что консервативно ограничивает число BPE tokens.
- Python-generated checkpoint/logits и BPE token IDs сравниваются с Kotlin в CI.

Ограничения: только FP32; inference пока без KV-cache, streaming-генерации и оптимизированных kernels. Потоковое чтение checkpoint при установке не означает потоковую генерацию токенов. MainActivity содержит системный file-picker и кнопку для одного .manapack файла; после выбора выполняются проверка, установка и загрузка v2. Это не установка всей MANA OS и не firmware/OTA installer. Пиковая память и производительность на RMX5566 не измерены.

## V2 training loop

Файл: `train_model_v2.py`.

- Принимает только train, validation и tokenizer; test path в CLI отсутствует.
- Проверяет непересечение train/validation, дубли, длину контекста и совпадение vocabulary с tokenizer.
- Проверяет ресурсный бюджет до создания модели.
- Воспроизводимый seed, AdamW, gradient clipping, периодическая train/validation оценка.
- Сохраняет MANAMDL2 с SHA-256 tokenizer и JSON отчёт с хешами train/validation/checkpoint.
- Выбор CPU/CUDA/MPS; без сетевых обращений и автоматической отправки данных.

Ограничения: точный optimizer-state resume пока не реализован; evaluator отдельного test набора v2 добавлен; он требует исходные train/validation файлы и training report, чтобы сверить хеши и обнаружить утечку записей. Короткий синтетический CI-тест проверяет только работу цикла, а не качество модели.

## MANAMDL2

Файл: `mana_model_v2_checkpoint.py`.

Формат содержит восьмибайтовую сигнатуру, длину JSON header, версию, конфигурацию, dtype, SHA-256 tokenizer, число параметров и тензоров, SHA-256 payload, а также таблицу имён/форм/смещений тензоров. Payload — последовательность FP32 little-endian. Loader проверяет схему, размер файла и header, бюджет весов, tokenizer hash, checksum, порядок/формы/размеры тензоров, конечность значений и отсутствие лишних байтов. Он создаёт отдельную candidate model и не заменяет активную модель вызывающей стороны.

На этом этапе checkpoint поддерживает только FP32. FP16 в конфигураторе — оценка объёма хранения, а не поддерживаемый тип MANAMDL2.

## Ресурсная конфигурация-кандидат

| Параметр | Значение |
|---|---:|
| Vocabulary | 8192 |
| Context | 2048 |
| Width | 512 |
| Layers | 8 |
| Query heads | 8 |
| KV heads | 2 |
| SwiGLU hidden width | 1376 |
| Параметры (оценка) | 30,548,480 |
| Веса FP32 (оценка) | 122,193,920 байт |
| KV cache FP32 (оценка) | 16,777,216 байт |

Это оценка, не измерение на Realme. Она не включает runtime, tokenizer, активации, рабочую память и Android process overhead. Конфигурация-кандидат ещё не доказана на телефоне.

## Обязательные следующие этапы

1. Довести CI для потокового MANAMDL2 parser/installer, включая API 29, 33 и 36; проверить сборку APK.
2. Добавить тесты отказа/восстановления при обрыве потока и нехватке места на диске.
3. Optimizer-state resume, KV-cache, потоковую генерацию, отмену inference и измерение временных буферов.
4. Измерить скорость, пиковую память, температуру и устойчивость на целевом Realme.
5. Получить лицензированный корпус, обучить реальные веса и проверить их на независимом test corpus.

## Совместимость и безопасность

- MANAMDL1 и Kotlin v1 не переписываются.
- MANAMDL2 получает отдельный loader/runtime и явный version dispatch.
- Неподдерживаемый checkpoint отклоняется до замены активной модели.
- Checkpoint не активируется до Python tests, Kotlin parity, validation и device tests.
- Никаких внешних pretrained weights или автоматической отправки личных данных.
