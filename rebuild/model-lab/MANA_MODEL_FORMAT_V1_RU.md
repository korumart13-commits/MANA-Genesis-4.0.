# MANA Model Format v1

Статус: проектный бинарный формат первой экспериментальной модели.

Все целые числа — little-endian uint32. Все float — IEEE-754 Float32 little-endian. Файл проверяется до выделения больших буферов.

## Заголовок

Фиксированный заголовок длиной 60 байт:
1. magic: 8 bytes ASCII `MANAMDL1`
2. version: uint32 = 1
3. vocab_size: uint32 = 260
4. context_length: uint32 = 128
5. d_model: uint32 = 32
6. n_heads: uint32 = 4
7. n_layers: uint32 = 2
8. d_ff: uint32 = 64
9. tensor_count: uint32 = 29
10. parameter_count: uint32 = общее число Float32 параметров
11. training_steps: uint32
12. seed: uint32
13. train_loss: Float32
14. validation_loss: Float32

## Записи тензоров

Записи следуют в фиксированном порядке из `train_micro.py`. Каждая запись:

1. `name_length`: uint16 little-endian
2. `name`: UTF-8 bytes (ASCII имена в v1)
3. `rank`: uint8
4. `dimensions`: rank элементов uint32 little-endian
5. `values`: произведение dimensions элементов Float32 little-endian

Порядок значений row-major, соответствует PyTorch contiguous tensor. Имена, порядок и формы — часть контракта; неизвестные, отсутствующие, повторные или несовпадающие тензоры отклоняются.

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

Всего: 29 tensor records. Сериализация содержит только параметры модели и фиксированные метаданные; optimizer state и обучающий корпус не включаются.

## Безопасность

- Ограничивать размер файла, число записей, rank, размеры и общее число параметров до чтения payload.
- Отклонять NaN и Infinity.
- Не использовать pickle, Java serialization или исполняемые payload.
- Проверять SHA-256 внешним manifest перед установкой/обновлением модели. Хэш сам по себе не доказывает доверенность издателя; production release должен иметь подпись.
