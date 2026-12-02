#!/usr/bin/env python3
"""Evaluate a MANA MANAMDL1 checkpoint on a held-out corpus and fixed prompts."""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import struct
import tempfile
from pathlib import Path

import torch
import torch.nn.functional as F

from train_micro import (
    BYTE_OFFSET, CONTEXT, FFN, HEADS, LAYERS, VOCAB_SIZE, WIDTH,
    ManaMicroTransformer, encode_corpus, tensor_order,
)

MAGIC = b"MANAMDL1"
MAX_CHECKPOINT_BYTES = 16 * 1024 * 1024
HEADER = struct.Struct("<11I2f")


def read_exact(stream, size: int) -> bytes:
    data = stream.read(size)
    if len(data) != size:
        raise ValueError("truncated MANAMDL1 checkpoint")
    return data


def load_checkpoint(path: Path) -> tuple[ManaMicroTransformer, dict]:
    size = path.stat().st_size
    if size < len(MAGIC) + HEADER.size or size > MAX_CHECKPOINT_BYTES:
        raise ValueError(f"checkpoint size outside allowed range: {size}")
    model = ManaMicroTransformer().cpu()
    expected_names = tensor_order()
    expected_state = model.state_dict()
    parameter_total = 0

    with path.open("rb") as stream:
        if read_exact(stream, len(MAGIC)) != MAGIC:
            raise ValueError("invalid MANAMDL1 magic")
        header = HEADER.unpack(read_exact(stream, HEADER.size))
        (version, vocab, context, width, heads, layers, ffn, tensor_count,
         parameter_count, training_steps, seed, train_loss, validation_loss) = header
        expected_config = (1, VOCAB_SIZE, CONTEXT, WIDTH, HEADS, LAYERS, FFN, len(expected_names))
        if (version, vocab, context, width, heads, layers, ffn, tensor_count) != expected_config:
            raise ValueError("checkpoint architecture does not match evaluator")
        if training_steps < 1 or not (
            math.isfinite(train_loss) and train_loss >= 0.0
            and math.isfinite(validation_loss) and validation_loss >= 0.0
        ):
            raise ValueError("invalid checkpoint training metadata")

        loaded = {}
        for expected_name in expected_names:
            name_len = struct.unpack("<H", read_exact(stream, 2))[0]
            if name_len == 0 or name_len > 128:
                raise ValueError("invalid tensor name length")
            name = read_exact(stream, name_len).decode("utf-8", errors="strict")
            if name != expected_name:
                raise ValueError(f"unexpected tensor order/name: {name!r}, expected {expected_name!r}")
            rank = struct.unpack("<B", read_exact(stream, 1))[0]
            if rank < 1 or rank > 4:
                raise ValueError(f"invalid rank for {name}")
            shape = struct.unpack("<" + "I" * rank, read_exact(stream, 4 * rank))
            expected_shape = tuple(expected_state[name].shape)
            if shape != expected_shape:
                raise ValueError(f"shape mismatch for {name}: {shape} != {expected_shape}")
            count = math.prod(shape)
            raw = read_exact(stream, count * 4)
            values = struct.unpack("<" + "f" * count, raw)
            if not all(math.isfinite(value) for value in values):
                raise ValueError(f"non-finite weight in {name}")
            loaded[name] = torch.tensor(values, dtype=torch.float32).reshape(shape)
            parameter_total += count

        if stream.read(1):
            raise ValueError("trailing bytes after MANAMDL1 tensors")

    if parameter_total != parameter_count:
        raise ValueError(f"parameter count mismatch: {parameter_total} != {parameter_count}")
    model.load_state_dict(loaded, strict=True)
    model.eval()
    metadata = {
        "format_version": version,
        "training_steps": training_steps,
        "seed": seed,
        "training_loss": train_loss,
        "validation_loss": validation_loss,
        "parameter_count": parameter_total,
        "checkpoint_sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
    }
    return model, metadata


@torch.no_grad()
def score_corpus(model: ManaMicroTransformer, text: str) -> float:
    tokens = encode_corpus(text)
    if len(tokens) <= CONTEXT + 1:
        raise ValueError(f"test corpus must contain more than {CONTEXT + 1} byte tokens")
    data = torch.tensor(tokens, dtype=torch.long)
    starts = list(range(0, data.numel() - CONTEXT, CONTEXT))
    losses = []
    for offset in range(0, len(starts), 8):
        batch_starts = starts[offset:offset + 8]
        x = torch.stack([data[i:i + CONTEXT] for i in batch_starts])
        y = torch.stack([data[i + 1:i + CONTEXT + 1] for i in batch_starts])
        logits, _ = model(x)
        losses.append(F.cross_entropy(logits.reshape(-1, VOCAB_SIZE), y.reshape(-1), reduction="sum"))
    total_tokens = len(starts) * CONTEXT
    return float(torch.stack(losses).sum().item() / total_tokens)


@torch.no_grad()
def generate(model: ManaMicroTransformer, prompt: str, *, seed: int,
             max_new_tokens: int, temperature: float, top_k: int) -> str:
    if max_new_tokens < 1 or not math.isfinite(temperature) or temperature <= 0:
        raise ValueError("generation length and temperature must be positive")
    if top_k < 1 or top_k > VOCAB_SIZE:
        raise ValueError(f"top-k must be between 1 and {VOCAB_SIZE}")
    tokens = [1] + [BYTE_OFFSET + value for value in prompt.encode("utf-8")]
    generator = torch.Generator(device="cpu")
    generator.manual_seed(seed)
    generated = []
    for _ in range(max_new_tokens):
        context = torch.tensor([tokens[-CONTEXT:]], dtype=torch.long)
        logits, _ = model(context)
        next_logits = logits[0, -1] / temperature
        next_logits[[0, 1, 3]] = float("-inf")
        values, indices = torch.topk(next_logits, top_k)
        probabilities = torch.softmax(values, dim=-1)
        selected = int(indices[torch.multinomial(probabilities, 1, generator=generator)].item())
        if selected == 2:
            break
        if selected >= BYTE_OFFSET:
            generated.append(selected - BYTE_OFFSET)
        tokens.append(selected)
    return bytes(generated).decode("utf-8", errors="replace")


def atomic_json(path: Path, payload: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, temporary = tempfile.mkstemp(prefix=f".{path.name}.", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as stream:
            json.dump(payload, stream, ensure_ascii=False, indent=2, sort_keys=True)
            stream.write("\n")
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    except Exception:
        try:
            os.unlink(temporary)
        except OSError:
            pass
        raise


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkpoint", required=True, type=Path)
    parser.add_argument("--test", required=True, type=Path, help="held-out UTF-8 test corpus; never used for training")
    parser.add_argument("--prompt", action="append", default=[], help="fixed prompt; may be supplied more than once")
    parser.add_argument("--max-new-tokens", type=int, default=128)
    parser.add_argument("--temperature", type=float, default=0.8)
    parser.add_argument("--top-k", type=int, default=20)
    parser.add_argument("--seed", type=int, default=20261202)
    parser.add_argument("--report", type=Path)
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    if not (0 <= args.seed <= 0xFFFFFFFF):
        parser.error("seed must fit an unsigned 32-bit integer")
    if args.report and args.report.resolve() in {args.checkpoint.resolve(), args.test.resolve()}:
        parser.error("report must not overwrite checkpoint or test corpus")
    if args.report and args.report.exists() and not args.force:
        parser.error(f"refusing to overwrite {args.report}; use --force")

    model, metadata = load_checkpoint(args.checkpoint)
    test_bytes = args.test.read_bytes()
    test_text = test_bytes.decode("utf-8", errors="strict")
    test_loss = score_corpus(model, test_text)
    prompts = args.prompt or ["Привет! Расскажи о себе.", "What can you do?"]
    generations = [
        {
            "prompt": prompt,
            "seed": args.seed + index,
            "text": generate(
                model, prompt, seed=args.seed + index,
                max_new_tokens=args.max_new_tokens,
                temperature=args.temperature, top_k=args.top_k,
            ),
        }
        for index, prompt in enumerate(prompts)
    ]
    report = {
        "format": "MANA-EVALUATION-REPORT-1",
        "checkpoint": metadata,
        "test_corpus_sha256": hashlib.sha256(test_bytes).hexdigest(),
        "test_corpus_bytes": len(test_bytes),
        "test_loss": test_loss,
        "test_perplexity": math.exp(min(test_loss, 80.0)),
        "generation": {
            "max_new_tokens": args.max_new_tokens,
            "temperature": args.temperature,
            "top_k": args.top_k,
            "samples": generations,
        },
        "limitations": [
            "This micro-model score is not a measure of general assistant quality.",
            "The report is meaningful only with a fixed, held-out test corpus.",
            "No test corpus or trained checkpoint is bundled with the source tree.",
        ],
    }
    if args.report:
        atomic_json(args.report, report)
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
