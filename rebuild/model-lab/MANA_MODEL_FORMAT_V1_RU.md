# MANA Model Format v1

Статус: проектный бинарный формат первой экспериментальной модели.

Все целые числа — little-endian. Все float — IEEE-754 Float32 little-endian. Файлы должны проверяться до выделения больших буферов.

## Заголовок

| Поле | Тип | Значение |
|---|---|---|
| magic | 8 bytes | ASCII `MANAMDL1` |
| version | uint32 | 1 |
| metadata_length | uint32 | UTF-8 JSON, 1..65536 байт |
| metadata | bytes | конфигурация и описание параметров |

Metadata v1 содержит:
- `format`: `mana.micro.transformer`
- `format_version`: 1
- `tokenizer`: `mana.byte.v1`
- `vocab_size`: 260
- `context_length`: 128
- `d_model`: 32
- `n_heads`: 4
- `n_layers`: 2
- `d_ff`: 64
- `tensor_count`: точное число записей
- `parameter_count`: общее число float-параметров
- `training_steps`, `seed`, `train_loss`, `validation_loss`

## Записи тензоров

Записи следуют в фиксированном порядке из `train_micro.py`. Каждая запись:

1. `name_length`: uint16
2. `name`: UTF-8 bytes
3. `rank`: uint8
4. `dimensions`: rank элементов uint32
5. `values`: произведение dimensions элементов Float32

Порядок значений row-major, соответствует PyTorch contiguous tensor. Имена и формы являются частью контракта; неизвестные, отсутствующие, повторные или несовпадающие тензоры должны отклоняться.

## Параметры v1

- `tok_emb.weight` [260,32]
- `pos_emb.weight` [128,32]
- Для каждого блока `blocks.i`:
  - `ln1.weight` [32], `ln1.bias` [32]
  - `attn.qkv.weight` [96,32], `attn.qkv.bias` [96]
  - `attn.proj.weight` [32,32], `attn.proj.bias` [32]
  - `ln2.weight` [32], `ln2.bias` [32]
  - `fc1.weight` [64,32], `fc1.bias` [64]
  - `fc2.weight` [32,64], `fc2.bias` [32]
- `ln_f.weight` [32], `ln_f.bias` [32]
- `lm_head.weight` [260,32]

Всего: 29 tensor records. Сериализация содержит только параметры модели и metadata; optimizer state и обучающий корпус не включаются.

## Безопасность

- Ограничивать размер файла, metadata, число записей, rank, размеры и общее число параметров до чтения payload.
- Отклонять NaN и Infinity.
- Не использовать pickle, Java serialization или исполняемые payload.
- Проверять SHA-256 внешним manifest перед установкой/обновлением модели. Хэш сам по себе не доказывает доверенность издателя; production release должен иметь подпись.
