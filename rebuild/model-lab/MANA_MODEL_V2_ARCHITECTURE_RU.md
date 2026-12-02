# MANA Model v2 — архитектура и ресурсный контракт

## Статус

- Собственный BPE tokenizer с byte fallback — реализован.
- Python reference Transformer (RoPE, RMSNorm, GQA, SwiGLU, causal mask) — реализован.
- Собственный MANAMDL2 checkpoint с tokenizer SHA-256 и строгой проверкой — реализован в Python.
- V2 training loop — не реализован.
- Kotlin runtime v2 — не реализован.
- Реальные веса и разрешённый обучающий корпус — отсутствуют.

Это не готовая языковая модель и не Android runtime. V1 остаётся единственной архитектурой, которую текущий Kotlin runtime умеет загружать.

## MANAMDL2

Файл: `mana_model_v2_checkpoint.py`.

Формат содержит восьмибайтовую сигнатуру, длину JSON header, версию, конфигурацию, dtype, SHA-256 tokenizer, число параметров и тензоров, SHA-256 payload, а также таблицу имён/форм/смещений тензоров. Payload — последовательность FP32 little-endian. Loader проверяет схему, размер файла и header, бюджет весов, tokenizer hash, checksum, порядок/формы/размеры тензоров, конечность значений и отсутствие лишних байтов. Он создаёт отдельную candidate model и не заменяет активную модель вызывающей стороны.

На этом этапе checkpoint поддерживает только FP32. FP16 в конфигураторе — оценка объёма хранения, а не поддерживаемый тип MANAMDL2.

Пример API:

```python
from mana_model_v2_checkpoint import export_checkpoint, load_checkpoint

export_checkpoint(model, tokenizer.sha256, "./candidate.manamdl2")
candidate = load_checkpoint(
    "./candidate.manamdl2",
    expected_tokenizer_sha256=tokenizer.sha256,
)
```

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

1. V2 training loop: train/validation отдельно, test только для итоговой оценки, reproducible seed, gradient clipping, checkpoint/resume, loss/perplexity и отчёты.
2. Kotlin CPU runtime v2 с точным чтением MANAMDL2.
3. Независимые parity tests против Python logits.
4. KV-cache, streaming, cancellation, ограничение RAM и контроль времени inference.
5. Тесты на целевом Realme: скорость, пиковая память, температура и устойчивость.
6. Получение лицензированного корпуса и обучение реальных весов.

## Совместимость и безопасность

- MANAMDL1 и Kotlin v1 не переписываются.
- MANAMDL2 получает отдельный loader/runtime и явный version dispatch.
- Неподдерживаемый checkpoint отклоняется до замены активной модели.
- Checkpoint не активируется до Python tests, Kotlin parity, validation и device tests.
- Никаких внешних pretrained weights или автоматической отправки личных данных.
