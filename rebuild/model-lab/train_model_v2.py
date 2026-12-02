#!/usr/bin/env python3
"""Train MANA Model v2 from approved local text files and export MANAMDL2."""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import random
import tempfile
from pathlib import Path

import torch

from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import export_checkpoint
from model_v2 import ManaModelV2
from model_v2_config import ModelV2Config


def _read_records(path: Path) -> tuple[bytes, list[str]]:
    raw = path.read_bytes()
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise ValueError(f"{path} is not valid UTF-8") from exc
    records = [line for line in text.splitlines() if line.strip()]
    if not records:
        raise ValueError(f"{path} contains no non-empty records")
    if len(set(records)) != len(records):
        raise ValueError(f"{path} contains duplicate records")
    return raw, records


def _encode_records(tokenizer: ManaBPETokenizer, records: list[str]) -> torch.Tensor:
    stream: list[int] = []
    for record in records:
        stream.extend(tokenizer.encode(record, add_bos=True, add_eos=True))
    return torch.tensor(stream, dtype=torch.long)


def _select_device(requested: str) -> torch.device:
    if requested == "cpu":
        return torch.device("cpu")
    if requested == "cuda":
        if not torch.cuda.is_available():
            raise ValueError("CUDA was requested but is unavailable")
        return torch.device("cuda")
    if requested == "mps":
        if not (hasattr(torch.backends, "mps") and torch.backends.mps.is_available()):
            raise ValueError("MPS was requested but is unavailable")
        return torch.device("mps")
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def _batch(source: torch.Tensor, context: int, batch_size: int,
           rng: random.Random, device: torch.device):
    max_start = source.numel() - context - 1
    starts = [rng.randrange(max_start + 1) for _ in range(batch_size)]
    inputs = torch.stack([source[start:start + context] for start in starts])
    targets = torch.stack([source[start + 1:start + context + 1] for start in starts])
    return inputs.to(device), targets.to(device)


@torch.no_grad()
def _evaluate(model: ManaModelV2, source: torch.Tensor,
              context: int, device: torch.device) -> float:
    model.eval()
    max_start = source.numel() - context - 1
    count = min(8, max_start + 1)
    if count == 1:
        starts = [0]
    else:
        starts = sorted({round(i * max_start / (count - 1)) for i in range(count)})
    inputs = torch.stack([source[start:start + context] for start in starts]).to(device)
    targets = torch.stack([source[start + 1:start + context + 1] for start in starts]).to(device)
    logits = model(inputs)
    return float(model.loss(logits, targets).item())


def train_model_v2(
    train_path: Path,
    validation_path: Path,
    tokenizer_path: Path,
    output_path: Path,
    config: ModelV2Config,
    steps: int = 1000,
    batch_size: int = 2,
    learning_rate: float = 3e-4,
    seed: int = 20261202,
    eval_interval: int = 100,
    device_name: str = "auto",
    report_path: Path | None = None,
    force: bool = False,
) -> dict:
    if steps < 1 or batch_size < 1 or eval_interval < 1:
        raise ValueError("steps, batch_size and eval_interval must be positive")
    if not math.isfinite(learning_rate) or learning_rate <= 0:
        raise ValueError("learning_rate must be finite and positive")
    if not 0 <= seed <= 0xFFFFFFFF:
        raise ValueError("seed must fit uint32")
    config.resource_report()
    resolved_inputs = {
        train_path.resolve(), validation_path.resolve(), tokenizer_path.resolve()
    }
    if len(resolved_inputs) != 3:
        raise ValueError("train, validation and tokenizer inputs must be different files")
    resolved_outputs = {output_path.resolve()}
    if report_path is not None:
        resolved_outputs.add(report_path.resolve())
    if resolved_inputs & resolved_outputs or len(resolved_outputs) != (2 if report_path else 1):
        raise ValueError("input, checkpoint and report paths must be different")
    existing = [str(path) for path in (output_path, report_path)
                if path is not None and path.exists()]
    if existing and not force:
        raise FileExistsError("refusing to overwrite: " + ", ".join(existing))

    train_raw, train_records = _read_records(train_path)
    validation_raw, validation_records = _read_records(validation_path)
    overlap = set(train_records) & set(validation_records)
    if overlap:
        raise ValueError("train and validation corpora overlap; split leakage detected")
    tokenizer = ManaBPETokenizer.load(tokenizer_path)
    if config.vocab_size != tokenizer.vocab_size:
        raise ValueError(
            f"model vocab_size {config.vocab_size} does not match tokenizer "
            f"vocab_size {tokenizer.vocab_size}"
        )
    train_data = _encode_records(tokenizer, train_records)
    validation_data = _encode_records(tokenizer, validation_records)
    if train_data.numel() <= config.context_length + 1:
        raise ValueError("train corpus is too short for configured context")
    if validation_data.numel() <= config.context_length + 1:
        raise ValueError("validation corpus is too short for configured context")

    random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)
    rng = random.Random(seed)
    device = _select_device(device_name)
    model = ManaModelV2(config).to(device)
    optimizer = torch.optim.AdamW(model.parameters(), lr=learning_rate)
    last_train_loss = float("nan")
    last_validation_loss = float("nan")
    model.train()
    for step in range(1, steps + 1):
        inputs, targets = _batch(
            train_data, config.context_length, batch_size, rng, device
        )
        logits = model(inputs)
        loss = model.loss(logits, targets)
        optimizer.zero_grad(set_to_none=True)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        optimizer.step()
        if step == 1 or step % eval_interval == 0 or step == steps:
            last_train_loss = _evaluate(model, train_data, config.context_length, device)
            last_validation_loss = _evaluate(
                model, validation_data, config.context_length, device
            )
            model.train()
            print(
                f"step={step} train_loss={last_train_loss:.6f} "
                f"validation_loss={last_validation_loss:.6f}",
                flush=True,
            )

    model = model.to("cpu").eval()
    checkpoint_info = export_checkpoint(
        model, tokenizer.sha256, output_path, force=force
    )
    report = {
        "format": "MANA-MODEL-V2-TRAINING-REPORT-1",
        "status": "TRAINED_NOT_DEVICE_VERIFIED",
        "seed": seed,
        "device": str(device),
        "config": config.__dict__,
        "tokenizer_sha256": tokenizer.sha256,
        "training": {
            "steps": steps,
            "batch_size": batch_size,
            "learning_rate": learning_rate,
            "train_records": len(train_records),
            "validation_records": len(validation_records),
            "train_tokens": int(train_data.numel()),
            "validation_tokens": int(validation_data.numel()),
            "train_loss": last_train_loss,
            "validation_loss": last_validation_loss,
            "train_perplexity": math.exp(min(last_train_loss, 80.0)),
            "validation_perplexity": math.exp(min(last_validation_loss, 80.0)),
        },
        "train_corpus_sha256": hashlib.sha256(train_raw).hexdigest(),
        "validation_corpus_sha256": hashlib.sha256(validation_raw).hexdigest(),
        "checkpoint": checkpoint_info,
        "limitations": [
            "validation is used for monitoring only; test corpus is not accepted by this trainer",
            "no optimizer-state resume is implemented",
            "real-world model quality requires a large approved corpus and held-out evaluation",
            "Android runtime and target-device performance are not verified by this training run",
        ],
    }
    if report_path is not None:
        report_path.parent.mkdir(parents=True, exist_ok=True)
        fd, temporary = tempfile.mkstemp(
            prefix=f".{report_path.name}.", dir=report_path.parent
        )
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as stream:
                json.dump(report, stream, ensure_ascii=False, indent=2, sort_keys=True)
                stream.write("\n")
                stream.flush()
                os.fsync(stream.fileno())
            if report_path.exists() and not force:
                raise FileExistsError(f"refusing to overwrite {report_path}")
            os.replace(temporary, report_path)
        except Exception:
            try:
                os.unlink(temporary)
            except OSError:
                pass
            raise
    return report


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--train-data", required=True, type=Path)
    parser.add_argument("--validation-data", required=True, type=Path)
    parser.add_argument("--tokenizer", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--report", type=Path)
    parser.add_argument("--steps", type=int, default=1000)
    parser.add_argument("--batch-size", type=int, default=2)
    parser.add_argument("--learning-rate", type=float, default=3e-4)
    parser.add_argument("--seed", type=int, default=20261202)
    parser.add_argument("--eval-interval", type=int, default=100)
    parser.add_argument("--context", type=int, default=2048)
    parser.add_argument("--width", type=int, default=512)
    parser.add_argument("--layers", type=int, default=8)
    parser.add_argument("--query-heads", type=int, default=8)
    parser.add_argument("--kv-heads", type=int, default=2)
    parser.add_argument("--ffn-width", type=int, default=1376)
    parser.add_argument("--max-weight-mib", type=int, default=512)
    parser.add_argument("--device", choices=("auto", "cpu", "cuda", "mps"), default="auto")
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    tokenizer = ManaBPETokenizer.load(args.tokenizer)
    config = ModelV2Config(
        vocab_size=tokenizer.vocab_size,
        context_length=args.context,
        model_width=args.width,
        layer_count=args.layers,
        query_heads=args.query_heads,
        key_value_heads=args.kv_heads,
        feed_forward_width=args.ffn_width,
        bytes_per_weight=4,
        max_weight_bytes=args.max_weight_mib * 1024 * 1024,
    )
    report = train_model_v2(
        args.train_data, args.validation_data, args.tokenizer, args.out,
        config, steps=args.steps, batch_size=args.batch_size,
        learning_rate=args.learning_rate, seed=args.seed,
        eval_interval=args.eval_interval, device_name=args.device,
        report_path=args.report, force=args.force,
    )
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
