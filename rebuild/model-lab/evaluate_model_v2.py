#!/usr/bin/env python3
"""Evaluate a MANAMDL2 checkpoint on a disjoint, held-out test corpus."""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import tempfile
from pathlib import Path

import torch
import torch.nn.functional as F

from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import load_checkpoint


def _read_corpus(path: Path) -> tuple[bytes, list[str]]:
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


def _sha256(raw: bytes) -> str:
    return hashlib.sha256(raw).hexdigest()


def _device(name: str) -> torch.device:
    if name == "cpu":
        return torch.device("cpu")
    if name == "cuda":
        if not torch.cuda.is_available():
            raise ValueError("CUDA requested but unavailable")
        return torch.device("cuda")
    if name == "mps":
        if not (hasattr(torch.backends, "mps") and torch.backends.mps.is_available()):
            raise ValueError("MPS requested but unavailable")
        return torch.device("mps")
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


@torch.no_grad()
def evaluate_model_v2(
    checkpoint_path: Path,
    tokenizer_path: Path,
    train_path: Path,
    validation_path: Path,
    test_path: Path,
    training_report_path: Path,
    output_path: Path | None = None,
    device_name: str = "auto",
    force: bool = False,
) -> dict:
    inputs = {
        checkpoint_path.resolve(), tokenizer_path.resolve(), train_path.resolve(),
        validation_path.resolve(), test_path.resolve(), training_report_path.resolve()
    }
    if len(inputs) != 6 or (output_path is not None and output_path.resolve() in inputs):
        raise ValueError("all evaluation input and output paths must be different")
    if output_path is not None and output_path.exists() and not force:
        raise FileExistsError(f"refusing to overwrite {output_path}")

    train_raw, train_records = _read_corpus(train_path)
    validation_raw, validation_records = _read_corpus(validation_path)
    test_raw, test_records = _read_corpus(test_path)
    if set(train_records) & set(validation_records):
        raise ValueError("train and validation corpora overlap")
    if set(test_records) & (set(train_records) | set(validation_records)):
        raise ValueError("held-out test corpus overlaps train or validation records")

    training_report_raw = training_report_path.read_bytes()
    try:
        training_report = json.loads(training_report_raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError("training report is not valid UTF-8 JSON") from exc
    if not isinstance(training_report, dict):
        raise ValueError("training report must be a JSON object")
    if training_report.get("format") != "MANA-MODEL-V2-TRAINING-REPORT-1":
        raise ValueError("unsupported MANA v2 training report")
    if training_report.get("status") != "TRAINED_NOT_DEVICE_VERIFIED":
        raise ValueError("training report status is not eligible for held-out evaluation")
    if training_report.get("train_corpus_sha256") != _sha256(train_raw):
        raise ValueError("train corpus hash does not match training report")
    if training_report.get("validation_corpus_sha256") != _sha256(validation_raw):
        raise ValueError("validation corpus hash does not match training report")

    tokenizer = ManaBPETokenizer.load(tokenizer_path)
    model = load_checkpoint(
        checkpoint_path, expected_tokenizer_sha256=tokenizer.sha256
    )
    device = _device(device_name)
    model = model.to(device).eval()
    context = model.config.context_length
    target_block = max(1, context // 2)
    total_nll = 0.0
    total_tokens = 0

    for record in test_records:
        token_ids = tokenizer.encode(record, add_bos=True, add_eos=True)
        if len(token_ids) < 2:
            continue
        for target_start in range(1, len(token_ids), target_block):
            target_end = min(len(token_ids), target_start + target_block)
            input_end = target_end - 1
            input_start = max(0, input_end - context)
            input_ids = token_ids[input_start:input_end]
            first_logit = target_start - 1 - input_start
            inputs_tensor = torch.tensor(
                [input_ids], dtype=torch.long, device=device
            )
            targets_tensor = torch.tensor(
                token_ids[target_start:target_end], dtype=torch.long, device=device
            )
            logits = model(inputs_tensor)[0, first_logit:first_logit + len(targets_tensor)]
            if logits.shape[0] != targets_tensor.numel():
                raise RuntimeError("internal evaluator window alignment error")
            loss_sum = F.cross_entropy(logits.float(), targets_tensor, reduction="sum")
            total_nll += float(loss_sum.item())
            total_tokens += int(targets_tensor.numel())

    if total_tokens == 0:
        raise ValueError("held-out corpus contains no scoreable tokens")
    mean_loss = total_nll / total_tokens
    report = {
        "format": "MANA-MODEL-V2-HELD-OUT-EVALUATION-1",
        "status": "TEST_EVALUATED_NOT_QUALITY_CERTIFIED",
        "device": str(device),
        "checkpoint_sha256": _sha256(checkpoint_path.read_bytes()),
        "tokenizer_sha256": tokenizer.sha256,
        "training_report_sha256": _sha256(training_report_raw),
        "train_corpus_sha256": _sha256(train_raw),
        "validation_corpus_sha256": _sha256(validation_raw),
        "test_corpus_sha256": _sha256(test_raw),
        "test_records": len(test_records),
        "test_tokens_scored": total_tokens,
        "mean_cross_entropy_nats": mean_loss,
        "perplexity": math.exp(min(mean_loss, 80.0)),
        "model_config": model.config.__dict__,
        "limitations": [
            "this report measures next-token loss only, not dialogue quality or factuality",
            "test records are checked for exact line overlap with train and validation",
            "a held-out score does not establish safety, usefulness or target-device performance",
            "the model is only as representative as the supplied licensed test corpus",
        ],
    }
    if output_path is not None:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        fd, temporary = tempfile.mkstemp(
            prefix=f".{output_path.name}.", dir=output_path.parent
        )
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as stream:
                json.dump(report, stream, ensure_ascii=False, indent=2, sort_keys=True)
                stream.write("\n")
                stream.flush()
                os.fsync(stream.fileno())
            if output_path.exists() and not force:
                raise FileExistsError(f"refusing to overwrite {output_path}")
            os.replace(temporary, output_path)
        except Exception:
            try:
                os.unlink(temporary)
            except OSError:
                pass
            raise
    return report


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkpoint", required=True, type=Path)
    parser.add_argument("--tokenizer", required=True, type=Path)
    parser.add_argument("--train-data", required=True, type=Path)
    parser.add_argument("--validation-data", required=True, type=Path)
    parser.add_argument("--test-data", required=True, type=Path)
    parser.add_argument("--training-report", required=True, type=Path)
    parser.add_argument("--out", type=Path)
    parser.add_argument("--device", choices=("auto", "cpu", "cuda", "mps"), default="auto")
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    report = evaluate_model_v2(
        args.checkpoint, args.tokenizer, args.train_data, args.validation_data,
        args.test_data, args.training_report, args.out, args.device, args.force
    )
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
