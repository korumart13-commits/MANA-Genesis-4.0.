#!/usr/bin/env python3
"""Train MANA's tiny byte-level decoder Transformer and export MANAMDL1."""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import random
import struct
import tempfile
from pathlib import Path

from split_corpus import split_records

import torch
import torch.nn as nn
import torch.nn.functional as F

PAD, BOS, EOS = 0, 1, 2
BYTE_OFFSET = 4
VOCAB_SIZE = 260
CONTEXT = 128
WIDTH = 32
HEADS = 4
LAYERS = 2
FFN = 64
SEED_DEFAULT = 20261202

class CausalSelfAttention(nn.Module):
    def __init__(self):
        super().__init__()
        self.qkv = nn.Linear(WIDTH, WIDTH * 3)
        self.proj = nn.Linear(WIDTH, WIDTH)

    def forward(self, x):
        batch, length, _ = x.shape
        qkv = self.qkv(x).view(batch, length, 3, HEADS, WIDTH // HEADS)
        q, k, v = qkv.unbind(dim=2)
        q = q.transpose(1, 2)
        k = k.transpose(1, 2)
        v = v.transpose(1, 2)
        scores = (q @ k.transpose(-2, -1)) / math.sqrt(WIDTH // HEADS)
        causal = torch.triu(torch.ones(length, length, device=x.device, dtype=torch.bool), diagonal=1)
        scores = scores.masked_fill(causal, torch.finfo(scores.dtype).min)
        weights = F.softmax(scores, dim=-1)
        result = (weights @ v).transpose(1, 2).contiguous().view(batch, length, WIDTH)
        return self.proj(result)

class Block(nn.Module):
    def __init__(self):
        super().__init__()
        self.ln1 = nn.LayerNorm(WIDTH, eps=1e-5)
        self.attn = CausalSelfAttention()
        self.ln2 = nn.LayerNorm(WIDTH, eps=1e-5)
        self.fc1 = nn.Linear(WIDTH, FFN)
        self.fc2 = nn.Linear(FFN, WIDTH)

    def forward(self, x):
        x = x + self.attn(self.ln1(x))
        x = x + self.fc2(F.gelu(self.fc1(self.ln2(x)), approximate="tanh"))
        return x

class ManaMicroTransformer(nn.Module):
    def __init__(self):
        super().__init__()
        self.tok_emb = nn.Embedding(VOCAB_SIZE, WIDTH)
        self.pos_emb = nn.Embedding(CONTEXT, WIDTH)
        self.blocks = nn.ModuleList([Block() for _ in range(LAYERS)])
        self.ln_f = nn.LayerNorm(WIDTH, eps=1e-5)
        self.lm_head = nn.Linear(WIDTH, VOCAB_SIZE, bias=False)

    def forward(self, tokens, targets=None):
        batch, length = tokens.shape
        if length > CONTEXT:
            raise ValueError(f"sequence length {length} exceeds context {CONTEXT}")
        positions = torch.arange(length, device=tokens.device)
        x = self.tok_emb(tokens) + self.pos_emb(positions)[None, :, :]
        for block in self.blocks:
            x = block(x)
        logits = self.lm_head(self.ln_f(x))
        loss = None if targets is None else F.cross_entropy(
            logits.reshape(-1, VOCAB_SIZE), targets.reshape(-1)
        )
        return logits, loss

def encode_corpus(text: str) -> list[int]:
    stream: list[int] = []
    for line in text.splitlines():
        if not line.strip():
            continue
        stream.append(BOS)
        stream.extend(BYTE_OFFSET + byte for byte in line.encode("utf-8"))
        stream.append(EOS)
    return stream

def batchify(data: torch.Tensor, batch_size: int, device: torch.device):
    if data.numel() <= CONTEXT + 1:
        raise ValueError("dataset split is too short for one context window")
    # Include the final valid window: start + CONTEXT must remain <= len(data) - 1.
    starts = torch.randint(0, data.numel() - CONTEXT, (batch_size,))
    x = torch.stack([data[int(i):int(i) + CONTEXT] for i in starts])
    y = torch.stack([data[int(i) + 1:int(i) + CONTEXT + 1] for i in starts])
    return x.to(device), y.to(device)

def tensor_order():
    names = ["tok_emb.weight", "pos_emb.weight"]
    for i in range(LAYERS):
        p = f"blocks.{i}."
        names += [
            p+"ln1.weight", p+"ln1.bias",
            p+"attn.qkv.weight", p+"attn.qkv.bias",
            p+"attn.proj.weight", p+"attn.proj.bias",
            p+"ln2.weight", p+"ln2.bias",
            p+"fc1.weight", p+"fc1.bias",
            p+"fc2.weight", p+"fc2.bias",
        ]
    names += ["ln_f.weight", "ln_f.bias", "lm_head.weight"]
    return names

def export_mana(model, path: Path, metrics: dict):
    state = model.state_dict()
    names = tensor_order()
    expected = set(state.keys())
    if set(names) != expected:
        raise RuntimeError(f"export schema mismatch; missing={expected-set(names)}, extra={set(names)-expected}")
    tensors = []
    parameter_count = 0
    for name in names:
        tensor = state[name].detach().to(device="cpu", dtype=torch.float32).contiguous()
        values = tensor.view(-1).tolist()
        tensors.append((name, tuple(tensor.shape), values))
        parameter_count += len(values)

    if not (0 <= metrics["seed"] <= 0xFFFFFFFF):
        raise ValueError("seed must fit uint32")
    with path.open("wb") as out:
        out.write(b"MANAMDL1")
        out.write(struct.pack(
            "<11I2f",
            1, VOCAB_SIZE, CONTEXT, WIDTH, HEADS, LAYERS, FFN,
            len(tensors), parameter_count, metrics["training_steps"], metrics["seed"],
            metrics["train_loss"], metrics["validation_loss"]
        ))
        for name, shape, values in tensors:
            encoded_name = name.encode("utf-8")
            out.write(struct.pack("<H", len(encoded_name)))
            out.write(encoded_name)
            out.write(struct.pack("<B", len(shape)))
            out.write(struct.pack("<" + "I" * len(shape), *shape))
            out.write(struct.pack("<" + "f" * len(values), *values))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", required=True, type=Path, help="UTF-8 TRAIN-only corpus; one record per line")
    parser.add_argument("--validation-data", type=Path, help="separate UTF-8 validation corpus; when supplied, no automatic split is performed")
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--steps", type=int, default=2000)
    parser.add_argument("--batch-size", type=int, default=16)
    parser.add_argument("--learning-rate", type=float, default=3e-4)
    parser.add_argument("--seed", type=int, default=SEED_DEFAULT)
    parser.add_argument("--eval-interval", type=int, default=100)
    parser.add_argument("--report", type=Path, help="optional JSON training and checkpoint audit report")
    parser.add_argument("--force", action="store_true", help="allow replacing existing checkpoint/report files")
    args = parser.parse_args()
    if args.steps < 1 or args.batch_size < 1 or args.eval_interval < 1:
        parser.error("steps, batch-size and eval-interval must be positive")
    if not math.isfinite(args.learning_rate) or args.learning_rate <= 0:
        parser.error("learning-rate must be a finite positive number")
    if not (0 <= args.seed <= 0xFFFFFFFF):
        parser.error("seed must fit an unsigned 32-bit integer")
    resolved_data = args.data.resolve()
    resolved_out = args.out.resolve()
    resolved_report = args.report.resolve() if args.report else None
    if resolved_report is not None and resolved_report == resolved_out:
        parser.error("--report and --out must be different files")
    resolved_validation = args.validation_data.resolve() if args.validation_data else None
    if resolved_out == resolved_data or resolved_report == resolved_data or resolved_validation == resolved_data:
        parser.error("train corpus, validation corpus, checkpoint and report must be different files")
    if resolved_validation is not None and (resolved_validation == resolved_out or resolved_validation == resolved_report):
        parser.error("validation corpus, checkpoint and report must be different files")
    if not args.force:
        existing = [str(path) for path in (args.out, args.report) if path is not None and path.exists()]
        if existing:
            parser.error("refusing to overwrite existing output(s): " + ", ".join(existing) + " (use --force)")

    random.seed(args.seed)
    torch.manual_seed(args.seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(args.seed)
        device = torch.device("cuda")
    elif hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        device = torch.device("mps")
    else:
        device = torch.device("cpu")

    text = args.data.read_text(encoding="utf-8")
    lines = [line for line in text.splitlines() if line.strip()]
    if args.validation_data is not None:
        train_records = lines
        validation_text = args.validation_data.read_text(encoding="utf-8")
        validation_records = [line for line in validation_text.splitlines() if line.strip()]
        if not train_records or not validation_records:
            parser.error("explicit train and validation files must both contain records")
        if set(train_records) & set(validation_records):
            parser.error("train and validation files contain duplicate records; split leakage detected")
        split_strategy = "explicit_pre_split_train_validation"
    else:
        try:
            train_records, validation_records = split_records(lines, seed=args.seed)
        except ValueError as exc:
            parser.error(str(exc))
        validation_text = "\\n".join(validation_records)
        split_strategy = "legacy_seeded_record_level_90_10"
    split_lines = len(train_records)
    train_ids = encode_corpus("\n".join(train_records))
    val_ids = encode_corpus("\n".join(validation_records))
    if len(train_ids) <= CONTEXT + 1 or len(val_ids) <= CONTEXT + 1:
        parser.error(
            f"each train/validation split needs more than {CONTEXT + 1} byte tokens; "
            f"got train={len(train_ids)} validation={len(val_ids)}"
        )
    train_data = torch.tensor(train_ids, dtype=torch.long)
    val_data = torch.tensor(val_ids, dtype=torch.long)
    if val_data.numel() <= CONTEXT + 1:
        parser.error("validation split is too short; provide a larger corpus")

    model = ManaMicroTransformer().to(device)
    optimizer = torch.optim.AdamW(model.parameters(), lr=args.learning_rate)
    @torch.no_grad()
    def evaluate_split(source):
        model.eval()
        max_start = source.numel() - CONTEXT - 1
        count = min(8, max_start + 1)
        starts = sorted({round(i * max_start / max(1, count - 1)) for i in range(count)})
        x = torch.stack([source[start:start + CONTEXT] for start in starts]).to(device)
        y = torch.stack([source[start + 1:start + CONTEXT + 1] for start in starts]).to(device)
        logits, _ = model(x)
        loss = F.cross_entropy(logits.reshape(-1, VOCAB_SIZE), y.reshape(-1))
        return float(loss.item())

    @torch.no_grad()
    def evaluate():
        train_loss = evaluate_split(train_data)
        validation_loss = evaluate_split(val_data)
        model.train()
        return train_loss, validation_loss

    model.train()
    last_train, last_val = float("nan"), float("nan")
    for step in range(1, args.steps + 1):
        x, y = batchify(train_data, args.batch_size, device)
        _, loss = model(x, y)
        optimizer.zero_grad(set_to_none=True)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        optimizer.step()
        if step == 1 or step % args.eval_interval == 0 or step == args.steps:
            last_train, last_val = evaluate()
            print(f"step={step} train_loss={last_train:.4f} val_loss={last_val:.4f}", flush=True)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    checkpoint_fd, checkpoint_temp_name = tempfile.mkstemp(
        prefix=f".{args.out.name}.", dir=args.out.parent
    )
    os.close(checkpoint_fd)
    checkpoint_temp = Path(checkpoint_temp_name)
    try:
        export_mana(model, checkpoint_temp, {
            "training_steps": args.steps,
            "seed": args.seed,
            "train_loss": round(last_train, 8),
            "validation_loss": round(last_val, 8),
        })
        with checkpoint_temp.open("rb") as checkpoint_stream:
            os.fsync(checkpoint_stream.fileno())
        os.replace(checkpoint_temp, args.out)
    except Exception:
        try:
            checkpoint_temp.unlink()
        except OSError:
            pass
        raise
    parameter_count = sum(p.numel() for p in model.parameters())
    checkpoint_hash = hashlib.sha256(args.out.read_bytes()).hexdigest()
    report = {
        "format": "MANA-TRAINING-REPORT-1",
        "seed": args.seed,
        "device": str(device),
        "architecture": {
            "vocab_size": VOCAB_SIZE, "context": CONTEXT, "width": WIDTH,
            "heads": HEADS, "layers": LAYERS, "ffn": FFN,
            "parameters": parameter_count,
        },
        "training": {
            "steps": args.steps, "batch_size": args.batch_size,
            "learning_rate": args.learning_rate,
            "split_strategy": split_strategy,
            "train_records": split_lines, "validation_records": len(validation_records),
            "train_tokens": int(train_data.numel()), "validation_tokens": int(val_data.numel()),
            "train_loss": last_train, "validation_loss": last_val,
            "train_perplexity": math.exp(min(last_train, 80.0)),
            "validation_perplexity": math.exp(min(last_val, 80.0)),
        },
        "corpus_sha256": hashlib.sha256(args.data.read_bytes()).hexdigest(),\n        "validation_corpus_sha256": hashlib.sha256((args.validation_data.read_bytes() if args.validation_data else validation_text.encode("utf-8"))).hexdigest(),
        "checkpoint_sha256": checkpoint_hash,
        "checkpoint_bytes": args.out.stat().st_size,
    }
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        fd, temporary = tempfile.mkstemp(prefix=f".{args.report.name}.", dir=args.report.parent)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as stream:
                json.dump(report, stream, ensure_ascii=False, indent=2, sort_keys=True)
                stream.write("\n")
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, args.report)
        except Exception:
            try:
                os.unlink(temporary)
            except OSError:
                pass
            raise
    print(f"device={device} parameters={parameter_count}")
    print(f"checkpoint={args.out.resolve()} bytes={args.out.stat().st_size} sha256={checkpoint_hash}")
    if args.report:
        print(f"report={args.report.resolve()}")

if __name__ == "__main__":
    main()
