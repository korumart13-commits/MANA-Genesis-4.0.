#!/usr/bin/env python3
"""CPU smoke test: train, export, reload, evaluate and verify MANA checkpoint."""

from __future__ import annotations

import json
import os
import shutil
import sys
import tempfile
from pathlib import Path
from unittest.mock import patch

import torch

import evaluate_micro
import train_micro


def run_cli(function, arguments):
    with patch.object(sys, "argv", [function.__module__] + [str(value) for value in arguments]):
        function()


def main():
    with tempfile.TemporaryDirectory(prefix="mana-model-smoke-") as directory:
        root = Path(directory)
        training = root / "train.txt"
        validation = root / "validation.txt"
        held_out = root / "held-out.txt"
        checkpoint = root / "smoke.mana"
        training_report = root / "training-report.json"
        evaluation_report = root / "evaluation-report.json"

        # Synthetic data exists only in this temporary smoke test; it is not a
        # project training corpus and is never committed or uploaded.
        training.write_text(
            ("MANA local model smoke sample A. " * 12).strip() + "\n" +
            ("MANA local model smoke sample B. " * 12).strip() + "\n",
            encoding="utf-8",
        )
        validation.write_text(
            ("Independent validation sentence for MANA model training smoke. " * 8).strip() + "\\n",
            encoding="utf-8",
        )
        held_out.write_text(
            ("Held out MANA evaluation sentence, not used for training. " * 8).strip() + "\n",
            encoding="utf-8",
        )

        run_cli(train_micro.main, [
            "--data", training, "--validation-data", validation, "--out", checkpoint, "--steps", "1",
            "--batch-size", "1", "--eval-interval", "1",
            "--report", training_report,
        ])
        assert checkpoint.is_file() and checkpoint.stat().st_size > 60
        train_metrics = json.loads(training_report.read_text(encoding="utf-8"))
        assert train_metrics["architecture"]["parameters"] > 0
        assert train_metrics["checkpoint_sha256"]

        model, metadata = evaluate_micro.load_checkpoint(checkpoint)
        assert metadata["checkpoint_sha256"] == train_metrics["checkpoint_sha256"]
        with torch.no_grad():
            reference_logits = model(torch.tensor([[1, 4 + 65, 4 + 66, 4 + 67]], dtype=torch.long))[0][0, -1]
        reference_file = root / "reference-logits.txt"
        reference_file.write_text(
            "\n".join(f"{float(value):.9g}" for value in reference_logits.tolist()) + "\n",
            encoding="utf-8",
        )
        first = evaluate_micro.generate(
            model, "Привет", seed=77, max_new_tokens=8, temperature=0.8, top_k=5
        )
        second = evaluate_micro.generate(
            model, "Привет", seed=77, max_new_tokens=8, temperature=0.8, top_k=5
        )
        assert first == second, "same seed must reproduce generation"

        run_cli(evaluate_micro.main, [
            "--checkpoint", checkpoint, "--test", held_out,
            "--report", evaluation_report, "--prompt", "Привет",
            "--max-new-tokens", "8", "--top-k", "5", "--seed", "77",
        ])
        evaluation = json.loads(evaluation_report.read_text(encoding="utf-8"))
        assert evaluation["checkpoint"]["checkpoint_sha256"] == train_metrics["checkpoint_sha256"]
        assert evaluation["test_corpus_sha256"]
        assert evaluation["test_loss"] >= 0.0

        corrupted = root / "corrupted.mana"
        corrupted.write_bytes(checkpoint.read_bytes() + b"x")
        try:
            evaluate_micro.load_checkpoint(corrupted)
        except ValueError as exc:
            assert "trailing bytes" in str(exc)
        else:
            raise AssertionError("evaluator accepted a checkpoint with trailing bytes")

        artifact_dir = os.environ.get("MANA_SMOKE_ARTIFACT_DIR")
        if artifact_dir:
            destination = Path(artifact_dir)
            destination.mkdir(parents=True, exist_ok=True)
            shutil.copy2(checkpoint, destination / "mana-smoke.mana")
            shutil.copy2(reference_file, destination / "reference-logits.txt")

        print(f"PASS torch={torch.__version__} checkpoint_bytes={checkpoint.stat().st_size}")
        print(f"PASS train_sha256={train_metrics['checkpoint_sha256']}")
        print(f"PASS heldout_loss={evaluation['test_loss']:.6f} deterministic_generation=true")


if __name__ == "__main__":
    main()
