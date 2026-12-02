# MANA Model Lab — собственная модель MANA

PyTorch используется как вычислительная среда для обучения и reference-тестов. Архитектура, tokenizer, checkpoint и Android inference принадлежат MANA. В проект не загружаются чужие pretrained weights.

## Реализовано

- v1 byte-level decoder Transformer и MANAMDL1 pipeline для первого тестового цикла.
- Собственный BPE tokenizer v2 с UTF-8 byte fallback и детерминированным словарём; Python и Kotlin реализации.
- Python reference Transformer v2: RoPE, RMSNorm, GQA, SwiGLU и causal mask.
- Собственный MANAMDL2 checkpoint: версия, конфигурация, tokenizer SHA-256, именованные тензоры, FP32 payload, SHA-256, строгие размеры и проверка trailing bytes; Python exporter/loader и Kotlin loader.
- Kotlin Float32 CPU inference v2 без сетевых вызовов.
- Собственный v2 training loop с train/validation separation, deterministic seed, gradient clipping, отчётом и экспортом MANAMDL2.
- Формат единого установочного пакета MANAPKG2: tokenizer + checkpoint + контрольные суммы в одном файле.
- Versioned installer v2: checkpoint/tokenizer валидируются как пара, сохраняются в отдельный каталог, переключение active pointer атомарное, предыдущая версия сохраняется для rollback.
- MANA Brain Service умеет установить пакет, загрузить и откатить v2; при старте приложение предпочитает установленную v2 и иначе пробует v1.
- Python → Kotlin parity для MANAMDL2 и BPE token IDs прошёл CI на небольшом fixture.

Это всё ещё не готовая языковая модель: реальный корпус и полезные обученные веса отсутствуют. Kotlin runtime пока reference-реализация без KV-cache и оптимизированных Android kernels; производительность на реальном телефоне не измерена.

## BPE tokenizer v2

```bash
python train_bpe_tokenizer.py --data ./train.txt --out ./mana-tokenizer-v2.json --vocab-size 8192 --report ./tokenizer-report.json
```

ID 0..3 зарезервированы под PAD/BOS/EOS/UNK, ID 4..259 — все 256 байтов, новые BPE-токены начинаются с ID 260. Незнакомые строки обратимо кодируются байтовым fallback. Kotlin tokenizer загружает тот же JSON-файл и проверяет SHA-256 исходных байтов.

## Обучение и упаковка модели v2

Сначала отдельно подготовь train/validation/test, обучи tokenizer только на train, затем запусти:

```bash
python train_bpe_tokenizer.py --data ./train.txt --out ./mana-tokenizer-v2.json --vocab-size 8192
python train_model_v2.py --train-data ./train.txt --validation-data ./validation.txt --tokenizer ./mana-tokenizer-v2.json --out ./mana-v2-candidate.manamdl2 --report ./mana-v2-training.json --steps 1000
python package_model_v2.py --tokenizer ./mana-tokenizer-v2.json --checkpoint ./mana-v2-candidate.manamdl2 --out ./MANA-v2.manapack
```

Один файл `.manapack` содержит и tokenizer, и веса. Android service принимает этот пакет одним InputStream, проверяет контрольные суммы и активирует версионированную пару. В приложении добавлен экран выбора одного файла .manapack через системный Android document picker. После выбора сервис проверяет пакет, устанавливает пару в app-private каталог и загружает v2; статус и ошибки показываются на экране.

Test-файл не принимается обучающим скриптом. Для отдельной оценки используй evaluator: он сверяет SHA-256 train/validation с training report, запрещает пересечение test-записей с train/validation, считает next-token cross-entropy и perplexity и сохраняет отдельный отчёт. Пример: `python model-lab/evaluate_model_v2.py --checkpoint ./mana-v2-candidate.manamdl2 --tokenizer ./mana-tokenizer-v2.json --train-data ./train.txt --validation-data ./validation.txt --test-data ./held-out-test.txt --training-report ./mana-v2-training.json --out ./mana-v2-test-report.json`. Evaluator не обучает модель и не меняет checkpoint. Текущий trainer не сохраняет состояние optimizer для точного resume. Для smoke-теста можно уменьшить context/width/layers и vocabulary; конфигурация проверяется до выделения памяти.

## Python reference модель и checkpoint

```bash
PYTHONPATH=. python -m unittest discover -s tests_torch -v
```

Reference GQA пока расширяет KV-головы до query-heads; это упрощает проверку математики, но не является оптимизированным Android kernel. MANAMDL2 не использует pickle, привязывает веса к SHA-256 tokenizer и пока поддерживает только FP32.

## Корпус и безопасность

Каждый источник обязан явно разрешать `model_training`, иметь происхождение, лицензию и SHA-256 исходника. Личные записи требуют отдельного согласия на обучение каждой записи. Ограниченный фильтр секретов не является полноценным PII/DLP-фильтром, поэтому корпус требует ручной проверки.

```bash
python model-lab/prepare_corpus.py --records ./records.jsonl --sources ./sources.json --out ./corpus.txt --report ./corpus-report.json
python model-lab/make_dataset_splits.py --input ./corpus.txt --train-out ./train.txt --validation-out ./validation.txt --test-out ./held-out-test.txt --report ./split-report.json --seed 20261202
```

Реального разрешённого корпуса пока нет, поэтому реальное обучение MANA не выполнялось.
