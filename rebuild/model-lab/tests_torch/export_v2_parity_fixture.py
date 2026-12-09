#!/usr/bin/env python3
"""Create deterministic MANAMDL2 and BPE tokenizer fixtures for Kotlin parity."""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path

import torch

from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import export_checkpoint
from model_v2 import ManaModelV2
from model_v2_config import ModelV2Config


def main() -> None:
    output_dir = Path(os.environ.get("MANA_V2_ARTIFACT_DIR", "/tmp/mana-v2-parity"))
    output_dir.mkdir(parents=True, exist_ok=True)
    checkpoint_path = output_dir / "mana-v2-parity.manamdl2"
    reference_path = output_dir / "mana-v2-reference.json"
    tokenizer_path = output_dir / "mana-tokenizer-v2.json"

    tokenizer_corpus = [
        "MANA model tokenizer parity test",
        "MANA model tokenizer parity test",
        "локальная модель MANA",
    ]
    tokenizer = ManaBPETokenizer.train(tokenizer_corpus, vocab_size=300)
    tokenizer.save(tokenizer_path)
    tokenizer_text = "Привет MANA! 🧠"
    tokenizer_ids = tokenizer.encode(tokenizer_text, add_bos=True, add_eos=True)

    torch.manual_seed(20261202)
    config = ModelV2Config(
        vocab_size=tokenizer.vocab_size,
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
    checkpoint_info = export_checkpoint(model, tokenizer.sha256, checkpoint_path)
    reference = {
        "format": "MANA-V2-PYTHON-LOGITS-1",
        "tokenizer_sha256": tokenizer.sha256,
        "token_ids": tokens,
        "logits": logits,
        "tokenizer_text": tokenizer_text,
        "tokenizer_token_ids": tokenizer_ids,
        "checkpoint_sha256": checkpoint_info["checkpoint_sha256"],
    }
    reference_path.write_text(
        json.dumps(reference, ensure_ascii=False, separators=(",", ":")) + "\n",
        encoding="utf-8",
    )
    print(json.dumps({
        "checkpoint": str(checkpoint_path),
        "tokenizer": str(tokenizer_path),
        "reference": str(reference_path),
        "checkpoint_sha256": checkpoint_info["checkpoint_sha256"],
        "tokenizer_sha256": tokenizer.sha256,
        "logit_count": len(logits),
        "tokenizer_vocab_size": tokenizer.vocab_size,
    }, indent=2))


if __name__ == "__main__":
    main()
