#!/usr/bin/env python3
"""Train and export the deterministic MANA v2 BPE tokenizer."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from mana_bpe_tokenizer import ManaBPETokenizer


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", required=True, type=Path,
                        help="UTF-8 text corpus; one record per line")
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--vocab-size", type=int, default=8192)
    parser.add_argument("--min-pair-frequency", type=int, default=2)
    parser.add_argument("--report", type=Path)
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    resolved_data = args.data.resolve()
    resolved_out = args.out.resolve()
    resolved_report = args.report.resolve() if args.report else None
    if resolved_data in (resolved_out, resolved_report):
        parser.error("input corpus, tokenizer and report must be different files")
    if resolved_report is not None and resolved_report == resolved_out:
        parser.error("tokenizer and report must be different files")
    outputs = [path for path in (args.out, args.report) if path is not None]
    existing = [str(path) for path in outputs if path.exists()]
    if existing and not args.force:
        parser.error("refusing to overwrite: " + ", ".join(existing) + " (use --force)")
    raw = args.data.read_bytes()
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError as exc:
        parser.error(f"corpus is not valid UTF-8: {exc}")
    tokenizer = ManaBPETokenizer.train(
        [text], vocab_size=args.vocab_size,
        min_pair_frequency=args.min_pair_frequency,
    )
    tokenizer.save(args.out, force=args.force)
    report = {
        "format": "MANA-BPE-TRAINING-REPORT-1",
        "status": "TOKENIZER_TRAINED_NOT_MODEL",
        "vocab_size": tokenizer.vocab_size,
        "merge_count": len(tokenizer.merges),
        "corpus_bytes": len(raw),
        "corpus_sha256": hashlib.sha256(raw).hexdigest(),
        "tokenizer_sha256": tokenizer.sha256,
        "limitations": [
            "BPE vocabulary training does not train neural model weights",
            "corpus rights and personal-data consent must be reviewed before use",
            "tokenizer quality depends on representative licensed training text",
        ],
    }
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(
            json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
