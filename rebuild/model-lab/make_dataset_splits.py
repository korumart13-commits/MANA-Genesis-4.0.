#!/usr/bin/env python3
"""Create deterministic, disjoint train/validation/test text files from record-per-line input."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import tempfile
from pathlib import Path

from split_corpus import split_train_validation_test


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def atomic_write(path: Path, data: bytes, *, force: bool) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and not force:
        raise FileExistsError(f"refusing to overwrite {path}; use --force")
    fd, temporary = tempfile.mkstemp(prefix=f".{path.name}.", dir=path.parent)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data)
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
    parser.add_argument("--input", required=True, type=Path, help="UTF-8 text file, one complete record per line")
    parser.add_argument("--train-out", required=True, type=Path)
    parser.add_argument("--validation-out", required=True, type=Path)
    parser.add_argument("--test-out", required=True, type=Path)
    parser.add_argument("--report", required=True, type=Path)
    parser.add_argument("--seed", type=int, default=20261202)
    parser.add_argument("--train-fraction", type=float, default=0.8)
    parser.add_argument("--validation-fraction", type=float, default=0.1)
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()

    paths = [args.input.resolve(), args.train_out.resolve(), args.validation_out.resolve(),
             args.test_out.resolve(), args.report.resolve()]
    if len(set(paths)) != len(paths):
        parser.error("input, three output files and report must all be different paths")
    if not (0 <= args.seed <= 0xFFFFFFFF):
        parser.error("seed must fit an unsigned 32-bit integer")
    outputs = [args.train_out, args.validation_out, args.test_out, args.report]
    if not args.force:
        existing = [str(path) for path in outputs if path.exists()]
        if existing:
            parser.error("refusing to overwrite existing output(s): " + ", ".join(existing) + " (use --force)")

    raw = args.input.read_bytes()
    text = raw.decode("utf-8", errors="strict")
    records = [line for line in text.splitlines() if line.strip()]
    try:
        train, validation, test = split_train_validation_test(
            records, seed=args.seed, train_fraction=args.train_fraction,
            validation_fraction=args.validation_fraction,
        )
    except ValueError as exc:
        parser.error(str(exc))

    groups = {"train": train, "validation": validation, "test": test}
    output_map = {"train": args.train_out, "validation": args.validation_out, "test": args.test_out}
    encoded = {name: ("\\n".join(items) + "\\n").encode("utf-8") for name, items in groups.items()}
    report = {
        "format": "MANA-DATASET-SPLIT-1",
        "seed": args.seed,
        "strategy": "deterministic_record_level_three_way_split",
        "fractions_requested": {
            "train": args.train_fraction, "validation": args.validation_fraction,
            "test": 1.0 - args.train_fraction - args.validation_fraction,
        },
        "input_sha256": sha256(raw),
        "input_records": len(records),
        "splits": {
            name: {
                "records": len(groups[name]),
                "bytes": len(encoded[name]),
                "sha256": sha256(encoded[name]),
                "path": str(output_map[name].resolve()),
            } for name in groups
        },
        "disjoint_record_sets": True,
        "note": "The caller must keep test records out of training, validation, tuning and prompt selection.",
    }
    # Preflight all destinations before writing any file.
    if not args.force:
        existing = [str(path) for path in outputs if path.exists()]
        if existing:
            parser.error("refusing to overwrite existing output(s): " + ", ".join(existing) + " (use --force)")
    for name, path in output_map.items():
        atomic_write(path, encoded[name], force=args.force)
    atomic_write(args.report, (json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True) + "\\n").encode("utf-8"), force=args.force)
    print(json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
