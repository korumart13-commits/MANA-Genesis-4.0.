"""Deterministic record-level dataset splitting without ML dependencies."""

from __future__ import annotations

import random
from collections.abc import Sequence


def split_records(records: Sequence[str], *, seed: int) -> tuple[list[str], list[str]]:
    """Shuffle whole records with a local seeded RNG, then split 90/10.

    At least two records are required. The caller remains responsible for
    checking that both resulting byte-token streams fit the model context.
    """
    cleaned = [record for record in records if record and record.strip()]
    if len(cleaned) < 2:
        raise ValueError("corpus must contain at least two non-empty records for a record-level train/validation split")
    shuffled = list(cleaned)
    random.Random(seed).shuffle(shuffled)
    train_count = max(1, int(len(shuffled) * 0.9))
    train_count = min(train_count, len(shuffled) - 1)
    return shuffled[:train_count], shuffled[train_count:]


def split_train_validation_test(
    records: Sequence[str], *, seed: int,
    train_fraction: float = 0.8,
    validation_fraction: float = 0.1,
) -> tuple[list[str], list[str], list[str]]:
    """Deterministically split whole records into disjoint train/validation/test sets.

    Each set receives at least one record. Fractions describe train and validation;
    the remainder is test. Input order is not mutated.
    """
    if not (0.0 < train_fraction < 1.0):
        raise ValueError("train_fraction must be between 0 and 1")
    if not (0.0 < validation_fraction < 1.0):
        raise ValueError("validation_fraction must be between 0 and 1")
    if train_fraction + validation_fraction >= 1.0:
        raise ValueError("train_fraction + validation_fraction must be less than 1")

    cleaned = [record for record in records if record and record.strip()]
    if len(cleaned) < 3:
        raise ValueError("corpus must contain at least three non-empty records for train/validation/test split")
    if len(set(cleaned)) != len(cleaned):
        raise ValueError("corpus contains exact duplicate records; deduplicate before splitting to prevent leakage")

    shuffled = list(cleaned)
    random.Random(seed).shuffle(shuffled)
    train_count = max(1, int(len(shuffled) * train_fraction))
    validation_count = max(1, int(len(shuffled) * validation_fraction))
    # Preserve at least one held-out test record.
    if train_count + validation_count >= len(shuffled):
        validation_count = max(1, len(shuffled) - train_count - 1)
    if train_count + validation_count >= len(shuffled):
        train_count = len(shuffled) - 2
        validation_count = 1

    train = shuffled[:train_count]
    validation = shuffled[train_count:train_count + validation_count]
    test = shuffled[train_count + validation_count:]
    if not train or not validation or not test:
        raise ValueError("unable to create non-empty train/validation/test splits")
    return train, validation, test
