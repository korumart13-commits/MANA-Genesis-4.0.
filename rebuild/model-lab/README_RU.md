# MANA Model Lab — первая обучаемая модель

Это первый экспериментальный учебный конвейер собственной модели MANA. Он не использует готовые веса или готовую LLM. PyTorch используется только как вычислительная среда для обучения; архитектура decoder-only Transformer, токенизация, формат экспортируемого checkpoint и Android inference runtime принадлежат проекту MANA.

## Что реализовано

- Собственная маленькая decoder-only Transformer v1: byte-token embeddings, positional embeddings, causal self-attention, residual blocks, LayerNorm и GELU MLP.
- Byte tokenizer v1: PAD=0, BOS=1, EOS=2, UNK=3, byte IDs 4..259.
- Собственный BPE tokenizer v2 с UTF-8 byte fallback, детерминированным обучением словаря, строгой JSON-схемой, SHA-256 и round-trip тестами русского, английского и emoji.
- Python reference Transformer v2: RoPE, RMSNorm, Grouped-Query Attention, SwiGLU и causal mask; это архитектурный прототип, не обученная модель.
- Обучение next-token prediction v1 на текстовом корпусе, который пользователь предоставляет сам.
- Разделение train/validation по целым записям, детерминированные окна оценки, loss и perplexity.
- JSON-отчёт обучения с конфигурацией модели, количеством записей/токенов, SHA-256 исходного корпуса и checkpoint; атомарная запись checkpoint.
- Экспорт параметров v1 в собственный бинарный формат MANAMDL1.

## Ограничения

Модель v1 размером 2 слоя / ширина 32 / контекст 128 — тестовый прототип полного цикла, а не полезный универсальный ассистент. BPE tokenizer обучает только словарь и правила слияния токенов. Python reference v2 проверяет вычислительный граф, но не содержит готовых весов, trainer, MANAMDL2 или Android runtime. Ни один из этих компонентов сам по себе не создаёт знания. Не обучайте модель на приватной памяти, дневнике, контактах или файлах без отдельного согласия и проверки прав на данные.

## Запуск

Нужны Python 3.10+ и PyTorch 2.x на машине обучения:

```bash
python -m pip install -r requirements.txt
python train_micro.py --data ./train.txt --validation-data ./validation.txt --out ./mana-micro-v1.mana --steps 2000 --report ./training-report.json
```

## Собственный BPE tokenizer v2

```bash
python train_bpe_tokenizer.py --data ./train.txt --out ./mana-tokenizer-v2.json --vocab-size 8192 --report ./tokenizer-report.json
```

ID 0..3 зарезервированы под PAD/BOS/EOS/UNK, ID 4..259 — все 256 байтов, новые BPE-токены начинаются с ID 260. Незнакомые строки остаются обратимо кодируемыми через байтовый fallback. Повторное обучение на том же тексте с теми же параметрами даёт идентичный файл и SHA-256. Токенизатор пока не подключён к v1 runtime или checkpoint.

## Python reference модель v2

Файл `model_v2.py` реализует исходный decoder-only Transformer с RoPE, RMSNorm, GQA и SwiGLU. В reference-версии KV-головы временно расширяются до query-heads для простоты и проверяемости; это не оптимизированный Android kernel. Запуск тестов:

```bash
PYTHONPATH=. python -m unittest discover -s tests -v
```

## Подготовка корпуса и оценка

Перед обучением подготовьте JSONL-файл записей и JSON-манифест источников. Каждый источник обязан явно разрешать `model_training`, иметь происхождение, лицензию, URL лицензии, дату получения и SHA-256 исходного файла. Личные записи исключаются без отдельного `training_consent: true`. Ограниченный фильтр секретов не является полноценным PII/DLP-фильтром, поэтому корпус требует ручной проверки.

```bash
python model-lab/prepare_corpus.py --records ./records.jsonl --sources ./sources.json --out ./corpus.txt --report ./corpus-report.json
python model-lab/make_dataset_splits.py --input ./corpus.txt --train-out ./train.txt --validation-out ./validation.txt --test-out ./held-out-test.txt --report ./split-report.json --seed 20261202
python evaluate_micro.py --checkpoint ./mana-micro-v1.mana --test ./held-out-test.txt --report ./evaluation-report.json --prompt "Привет! Кто ты?"
```

Test-набор не должен участвовать в обучении или подборе параметров. Оценка v1 не доказывает качество универсального ассистента.

## Следующие этапы

1. Добавить численные тесты Python v2 и проверить их CI.
2. Создать собственный training loop v2 с раздельными train/validation/test, gradient clipping, checkpoints и воспроизводимыми отчётами.
3. Разработать MANAMDL2 с обязательным tokenizer hash и строгой проверкой тензоров.
4. Реализовать Kotlin CPU runtime v2 и независимые parity tests.
5. Измерить скорость, RAM и нагрев на целевом Realme.
6. Получить реальный лицензированный корпус, обучить модель и оценить её на отдельном test-наборе.
