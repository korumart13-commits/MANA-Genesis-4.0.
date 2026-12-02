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
