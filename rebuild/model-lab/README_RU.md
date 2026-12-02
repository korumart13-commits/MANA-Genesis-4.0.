# MANA Model Lab — собственная модель MANA

PyTorch используется как вычислительная среда для обучения и reference-тестов. Архитектура, tokenizer, checkpoint и Android inference принадлежат MANA. В проект не загружаются чужие pretrained weights.

## Реализовано

- v1 byte-level decoder Transformer и MANAMDL1 pipeline для первого тестового цикла.
- Собственный BPE tokenizer v2 с UTF-8 byte fallback и детерминированным словарём.
- Python reference Transformer v2: RoPE, RMSNorm, GQA, SwiGLU и causal mask.
- Собственный MANAMDL2 checkpoint: версия, конфигурация, tokenizer SHA-256, именованные тензоры, FP32 payload, SHA-256, строгие размеры и проверка trailing bytes.
- Тесты round-trip токенизатора, causal attention, loss/градиентов, checkpoint round-trip, несовпадения tokenizer hash и повреждения payload.

Это всё ещё не готовая языковая модель: реальный корпус, v2 training loop, Kotlin runtime и полезные обученные веса отсутствуют.

## BPE tokenizer v2

```bash
python train_bpe_tokenizer.py --data ./train.txt --out ./mana-tokenizer-v2.json --vocab-size 8192 --report ./tokenizer-report.json
```

ID 0..3 зарезервированы под PAD/BOS/EOS/UNK, ID 4..259 — все 256 байтов, новые BPE-токены начинаются с ID 260. Незнакомые строки обратимо кодируются байтовым fallback.

## Python reference модель v2

```bash
PYTHONPATH=. python -m unittest discover -s tests_torch -v
```

Reference GQA пока расширяет KV-головы до query-heads; это упрощает проверку математики, но не является оптимизированным Android kernel.

## MANAMDL2 checkpoint

API модуля `mana_model_v2_checkpoint.py`:

```python
from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import export_checkpoint, load_checkpoint
```

Сохранение требует SHA-256 файла tokenizer; загрузка может проверить ожидаемый хеш. Формат не использует pickle. На текущем этапе поддерживаются только FP32 веса; FP16 — лишь отдельная оценка размера в конфигураторе, не поддержка checkpoint/runtime.

## Корпус и обучение v1

Перед обучением подготовьте манифест источников с явным разрешением `model_training`, происхождением, лицензией и SHA-256 исходника. Личные записи требуют отдельного согласия на обучение каждой записи. Ограниченный фильтр секретов не является полноценным PII/DLP-фильтром, поэтому корпус требует ручной проверки.

```bash
python model-lab/prepare_corpus.py --records ./records.jsonl --sources ./sources.json --out ./corpus.txt --report ./corpus-report.json
python model-lab/make_dataset_splits.py --input ./corpus.txt --train-out ./train.txt --validation-out ./validation.txt --test-out ./held-out-test.txt --report ./split-report.json --seed 20261202
python train_micro.py --data ./train.txt --validation-data ./validation.txt --out ./mana-micro-v1.mana --steps 2000 --report ./training-report.json
python evaluate_micro.py --checkpoint ./mana-micro-v1.mana --test ./held-out-test.txt --report ./evaluation-report.json
```

Test-набор не должен участвовать в обучении или подборе параметров.

## Следующие этапы

1. Собственный v2 training loop с resume и раздельными train/validation/test.
2. Kotlin CPU runtime v2, строгий MANAMDL2 loader и parity tests.
3. KV-cache, streaming, cancellation и контроль RAM.
4. Реальный лицензированный корпус, обучение и независимая оценка.
5. Измерения скорости, RAM и нагрева на целевом Realme.
