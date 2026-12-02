#!/usr/bin/env python3
"""Create a tiny deterministic MANAMDL2 checkpoint and Python logits for Kotlin parity."""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path

import torch

from mana_model_v2_checkpoint import export_checkpoint
from model_v2 import ManaModelV2
from model_v2_config import ModelV2Config


def main() -> None:
    output_dir = Path(os.environ.get("MANA_V2_ARTIFACT_DIR", "/tmp/mana-v2-parity"))
    output_dir.mkdir(parents=True, exist_ok=True)
    checkpoint_path = output_dir / "mana-v2-parity.manamdl2"
    reference_path = output_dir / "mana-v2-reference.json"

    torch.manual_seed(20261202)
    config = ModelV2Config(
        vocab_size=300,
        context_length=16,
        model_width=16,
        layer_count=2,
        query_heads=4,
        key_value_heads=2,
        feed_forward_width=32,
        bytes_per_weight=4,
        max_weight_bytes=10 * 1024 * 1024,
        max_kv_cache_bytes=1024 * 1024,
    )
    model = ManaModelV2(config).eval()
    tokens = [1, 4, 105, 106, 259]
    with torch.no_grad():
        logits = model(torch.tensor([tokens], dtype=torch.long))[0, -1].tolist()
    tokenizer_hash = hashlib.sha256(b"MANA v2 parity fixture tokenizer v1").hexdigest()
    checkpoint_info = export_checkpoint(model, tokenizer_hash, checkpoint_path)
    reference = {
        "format": "MANA-V2-PYTHON-LOGITS-1",
        "tokenizer_sha256": tokenizer_hash,
        "token_ids": tokens,
        "logits": logits,
        "checkpoint_sha256": checkpoint_info["checkpoint_sha256"],
    }
    reference_path.write_text(
        json.dumps(reference, ensure_ascii=False, separators=(",", ":")) + "\n",
        encoding="utf-8",
    )
    print(json.dumps({
        "checkpoint": str(checkpoint_path),
        "reference": str(reference_path),
        "checkpoint_sha256": checkpoint_info["checkpoint_sha256"],
        "tokenizer_sha256": tokenizer_hash,
        "logit_count": len(logits),
    }, indent=2))


if __name__ == "__main__":
    main()
