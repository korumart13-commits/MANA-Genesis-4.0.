# MANA Model v2 — архитектура и ресурсный контракт

## Статус

- Собственный BPE tokenizer с byte fallback: реализован; CI-тесты добавлены.
- Python reference Transformer: реализован как вычислительный граф; CI-тесты добавлены.
- Training loop v2, MANAMDL2, Kotlin runtime v2: не реализованы.
- Реальные веса и разрешённый обучающий корпус: отсутствуют.

Это не готовая языковая модель и не Android runtime. V1 остаётся единственной архитектурой, которую текущий Kotlin runtime умеет загружать.

## Цели v2

- Полностью собственные веса, tokenizer, checkpoint и runtime MANA; PyTorch — только вычислительный framework для обучения.
- Контекст 2048 токенов как начальная цель.
- Собственный BPE subword tokenizer с byte fallback.
- Decoder-only Transformer с RoPE, RMSNorm, SwiGLU и Grouped-Query Attention.
- Строгие лимиты ресурсов, контрольные суммы, staging, атомарная активация и откат.

## Собственный tokenizer v2

Файлы: `mana_bpe_tokenizer.py`, `train_bpe_tokenizer.py`.

- ID 0..3: PAD, BOS, EOS, UNK.
- ID 4..259: все 256 байтов.
- Обученные BPE-слияния: ID от 260.
- Детерминированный выбор самой частой пары; при равной частоте выбирается лексикографически меньшая пара ID.
- Проверяемая версия JSON, размер словаря и SHA-256.
- Обратимое кодирование неизвестного русского/английского текста и emoji через byte fallback.

## Python reference Transformer v2

Файл: `model_v2.py`.

- Token embeddings и untied LM head.
- RoPE с чётной шириной головы.
- RMSNorm с FP32 вычислением статистики.
- GQA с раздельными Q и KV проекциями.
- Causal attention mask.
- SwiGLU feed-forward блок.
- Проверка длины контекста и диапазона token IDs.
- Тесты формы logits, causal property, конечности loss/градиентов, RMSNorm и отклонения некорректных входов.

Это reference реализация для проверки математики и будущего parity. Она не включает KV-cache, streaming, optimized kernels, обучение, сериализацию весов или Android runtime. Для reference GQA KV головы разворачиваются до query heads, что увеличивает временную память; это не целевая оптимизация устройства.

## Начальная конфигурация-кандидат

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
| Веса FP16 (оценка) | 61,096,960 байт |
| KV cache FP32 (оценка) | 16,777,216 байт |

Это оценка структуры весов и KV cache, не измерение на Realme. Она не включает runtime, tokenizer, активации, рабочую память, allocator, Android UI и накладные расходы процесса. FP16 указан только как размер хранения; точность и производительность на устройстве ещё не подтверждены.

## Валидация конфигурации

`model_v2_config.py` проверяет положительные размеры, делимость model width/query heads и query heads/KV heads, safety ceilings, FP16/FP32 storage estimate и бюджеты веса/KV cache до создания модели.

```bash
python model-lab/model_v2_config.py
python model-lab/model_v2_config.py --fp16
```

## Следующие обязательные этапы

1. Python reference Transformer и tokenizer — реализованы; дождаться CI и исправить возможные ошибки.
2. Собственный v2 training loop с checkpoint/resume, gradient clipping и отчётами.
3. MANAMDL2: config, tokenizer SHA-256, dtype, именованные тензоры, строгие лимиты и checksum.
4. Kotlin CPU runtime v2 и независимые parity tests против Python logits.
5. Streaming/long-context, KV-cache, cancellation, ограничение RAM и контроль времени inference.
6. Тесты на целевом Realme: скорость, пиковая память, температура и устойчивость.

## Правила совместимости

- MANAMDL1 и Kotlin v1 не переписываются.
- MANAMDL2 получает отдельный loader/runtime и явный version dispatch.
- Неподдерживаемый checkpoint отклоняется до замены активной модели.
- Модель v2 не активируется до Python tests, Kotlin parity, checkpoint validation и device tests.
- Никаких внешних pretrained weights.

## Известные ограничения

- Реальный разрешённый обучающий корпус отсутствует.
- V2 training loop, MANAMDL2 и Kotlin runtime ещё не реализованы.
- 30.5 млн параметров — инженерный стартовый кандидат, не подтверждённая оптимальная модель для телефона.
- Качественный ассистент требует крупного, законно используемого корпуса, нескольких этапов обучения и независимой оценки.
