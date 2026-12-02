# MANA Model v2 — архитектура и ресурсный контракт

## Статус

`DESIGN + CONFIG VALIDATOR IMPLEMENTED`. Это не обученная модель, не checkpoint и не Android runtime. V1 остаётся единственной архитектурой, которую текущий Kotlin runtime умеет загружать.

## Цели v2

- Сохранить полностью собственные веса, tokenizer, checkpoint и runtime MANA; PyTorch — только вычислительный framework для обучения.
- Увеличить контекст с 128 byte tokens до конфигурируемого контекста, начальная цель — 2048 токенов.
- Уйти от byte-only токенизации к собственному subword tokenizer с byte fallback, чтобы русский и английский текст не занимали по одному токену на каждый UTF-8 байт.
- Использовать decoder-only Transformer с RoPE, RMSNorm, SwiGLU и Grouped-Query Attention (GQA).
- Сделать размеры слоёв и головы конфигурируемыми, но ограничить их валидатором ресурсов до выделения памяти.
- Сохранить строгую проверку формата, контрольные суммы, staging, атомарную активацию и откат.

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

Модуль `model_v2_config.py` проверяет:
- положительные размеры и лимиты;
- делимость model width на число query heads;
- делимость query heads на KV heads;
- safety ceilings для context/width/layers;
- поддержку storage estimate FP16/FP32;
- лимиты веса и KV cache до создания модели.

Команда:

```bash
python model-lab/model_v2_config.py
python model-lab/model_v2_config.py --fp16
```

Проверка конфигурации не означает, что такой размер уже работает на целевом телефоне.

## Обязательные этапы до v2 checkpoint

1. Собственный tokenizer: версия словаря, byte fallback, deterministic encode/decode, тесты round-trip и Unicode.
2. Python reference implementation RoPE + RMSNorm + GQA + SwiGLU с causal mask и тестами форм/численной стабильности.
3. Собственный MANAMDL2 формат: архитектурная конфигурация, tokenizer hash, dtype, именованные тензоры, строгие лимиты, checksum и отказ от trailing bytes.
4. Kotlin CPU runtime v2 и независимые parity tests против Python logits на фиксированных входах.
5. Тесты streaming/long-context, ограничение RAM, cancellation и контроль времени inference.
6. Тесты на целевом Realme: скорость, пиковая память, температура и устойчивость; лишь затем выбирать окончательные параметры.

## Правила совместимости

- MANAMDL1 и Kotlin v1 не переписываются и не переинтерпретируются.
- MANAMDL2 получает отдельный loader/runtime и явный version dispatch.
- Неподдерживаемый checkpoint отклоняется до замены активной модели.
- Модель v2 не активируется, пока не пройдены Python tests, Kotlin parity, checkpoint validation и device tests.
- Никакой автоматической загрузки чужих pretrained weights.

## Известные ограничения

- Реальный разрешённый обучающий корпус отсутствует.
- V2 training graph, tokenizer, MANAMDL2 и Kotlin runtime ещё не реализованы.
- 30.5 млн параметров — инженерный стартовый кандидат, не подтверждённая оптимальная модель для телефона.
- Качественный ассистент требует крупного, законно используемого корпуса, нескольких этапов обучения и независимой оценки; архитектура сама по себе не создаёт знания.
