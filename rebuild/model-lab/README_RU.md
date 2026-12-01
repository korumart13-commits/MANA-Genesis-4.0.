# MANA Model Lab — первая обучаемая модель

Это первый экспериментальный учебный конвейер собственной модели MANA. Он не использует готовые веса или готовую LLM. PyTorch используется только как вычислительная среда для обучения; архитектура decoder-only Transformer, токенизация, формат экспортируемого checkpoint и Android inference runtime принадлежат проекту MANA.

## Что реализовано

- Собственная маленькая decoder-only Transformer: byte-token embeddings, positional embeddings, causal self-attention, residual blocks, LayerNorm и GELU MLP.
- Byte tokenizer, совместимый с начальным `ManaTokenizer`: PAD=0, BOS=1, EOS=2, UNK=3, byte IDs 4..259.
- Обучение next-token prediction на текстовом корпусе, который пользователь предоставляет сам.
- Разделение train/validation, фиксируемый seed, loss и perplexity.
- Экспорт параметров в бинарный формат `MANAMDL1`, описанный в `MANA_MODEL_FORMAT_V1_RU.md`.

## Ограничения

Модель размером 2 слоя / ширина 32 / контекст 128 — тестовый прототип полного цикла, а не полезный универсальный ассистент. Маленький корпус покажет, что обучение и экспорт работают, но не даст широких знаний. Нельзя обучать её на приватной памяти, дневнике, контактах или файлах без отдельного согласия. Не загружайте в датасет чужие материалы без проверки лицензии.

## Запуск

Нужны Python 3.10+ и PyTorch 2.x на машине обучения:

```bash
python -m pip install -r requirements.txt
python train_micro.py --data ./corpus.txt --out ./mana-micro-v1.mana --steps 2000
```

Скрипт выбирает CUDA, затем Apple MPS, затем CPU. Для первой проверки достаточно короткого собственного корпуса, но он должен содержать не менее нескольких тысяч UTF-8 байтов. Веса экспортируются в собственном формате MANA, не в pickle и не в PyTorch checkpoint.

## Следующий этап

Реализовать строгий Kotlin loader для `MANAMDL1`, затем независимый CPU inference в MANA Runtime и сравнить logits с эталонной PyTorch моделью на фиксированных входах. Только после parity-тестов переходить к запуску на телефоне и измерению RAM/скорости.
