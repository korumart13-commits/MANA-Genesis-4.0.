# MANA Model v2 — архитектура и ресурсный контракт

## Статус

- Собственный BPE tokenizer с byte fallback — реализован.
- Python reference Transformer (RoPE, RMSNorm, GQA, SwiGLU, causal mask) — реализован.
- Собственный MANAMDL2 checkpoint с tokenizer SHA-256 и строгой проверкой — реализован в Python.
- Собственный v2 training loop — реализован; проверяется на маленьком синтетическом smoke-наборе.
- Kotlin runtime v2 — не реализован.
- Реальные веса и разрешённый обучающий корпус — отсутствуют.

Это не готовая языковая модель и не Android runtime. V1 остаётся единственной архитектурой, которую текущий Kotlin runtime умеет загружать.

## V2 training loop

Файл: `train_model_v2.py`.

- Принимает только train, validation и tokenizer; test path в CLI отсутствует.
- Проверяет непересечение train/validation, дубли, длину контекста и совпадение vocabulary с tokenizer.
- Проверяет ресурсный бюджет до создания модели.
- Воспроизводимый seed, AdamW, gradient clipping, периодическая train/validation оценка.
- Сохраняет MANAMDL2 с SHA-256 tokenizer и JSON отчёт с хешами train/validation/checkpoint.
- Выбор CPU/CUDA/MPS; без сетевых обращений и автоматической отправки данных.

Ограничения: точный optimizer-state resume пока не реализован; evaluator отдельного test набора v2 ещё не создан. Короткий синтетический CI-тест проверяет только работу цикла, а не качество модели.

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

1. Kotlin CPU runtime v2 с точным чтением MANAMDL2.
2. Независимые parity tests против Python logits.
3. Отдельный v2 evaluator на неизменяемом test corpus.
4. Optimizer-state resume, KV-cache, streaming, cancellation, ограничение RAM и контроль времени inference.
5. Тесты на целевом Realme: скорость, пиковая память, температура и устойчивость.
6. Получение лицензированного корпуса и обучение реальных весов.

## Совместимость и безопасность

- MANAMDL1 и Kotlin v1 не переписываются.
- MANAMDL2 получает отдельный loader/runtime и явный version dispatch.
- Неподдерживаемый checkpoint отклоняется до замены активной модели.
- Checkpoint не активируется до Python tests, Kotlin parity, validation и device tests.
- Никаких внешних pretrained weights или автоматической отправки личных данных.
