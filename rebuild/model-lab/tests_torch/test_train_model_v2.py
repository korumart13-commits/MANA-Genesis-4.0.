import json
import tempfile
import unittest
from pathlib import Path

from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import load_checkpoint
from model_v2_config import ModelV2Config
from train_model_v2 import train_model_v2


class TrainModelV2Test(unittest.TestCase):
    def test_trains_small_model_and_exports_auditable_checkpoint(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            train = root / "train.txt"
            validation = root / "validation.txt"
            tokenizer_path = root / "tokenizer.json"
            output = root / "candidate.manamdl2"
            report_path = root / "report.json"
            train.write_text(
                "\n".join([f"MANA local intelligence training record {i}" for i in range(12)]),
                encoding="utf-8",
            )
            validation.write_text(
                "\n".join([f"Independent validation sentence {i}" for i in range(8)]),
                encoding="utf-8",
            )
            tokenizer = ManaBPETokenizer.train(
                [train.read_text(encoding="utf-8")], vocab_size=300
            )
            tokenizer.save(tokenizer_path)
            config = ModelV2Config(
                vocab_size=tokenizer.vocab_size, context_length=32,
                model_width=32, layer_count=1, query_heads=4,
                key_value_heads=2, feed_forward_width=64,
                max_weight_bytes=10 * 1024 * 1024,
            )
            report = train_model_v2(
                train, validation, tokenizer_path, output, config,
                steps=2, batch_size=2, learning_rate=1e-3,
                seed=17, eval_interval=1, device_name="cpu",
                report_path=report_path,
            )
            loaded = load_checkpoint(
                output, expected_tokenizer_sha256=tokenizer.sha256
            )
            self.assertEqual(report["status"], "TRAINED_NOT_DEVICE_VERIFIED")
            self.assertTrue(output.is_file())
            self.assertTrue(report_path.is_file())
            self.assertEqual(loaded.config, config)
            self.assertEqual(
                json.loads(report_path.read_text(encoding="utf-8"))["checkpoint"]["format"],
                "MANAMDL2",
            )

    def test_rejects_train_validation_overlap(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            train = root / "train.txt"
            validation = root / "validation.txt"
            tokenizer_path = root / "tokenizer.json"
            train.write_text("duplicate record\n" * 4, encoding="utf-8")
            validation.write_text("duplicate record\n" * 4, encoding="utf-8")
            # Make unique records so duplicate-record validation does not mask overlap.
            train.write_text("\n".join(f"train record {i}" for i in range(4)), encoding="utf-8")
            validation.write_text("\n".join(
                ["train record 0", "validation record 1", "validation record 2", "validation record 3"]
            ), encoding="utf-8")
            tokenizer = ManaBPETokenizer.train([train.read_text(encoding="utf-8")], vocab_size=300)
            tokenizer.save(tokenizer_path)
            config = ModelV2Config(
                vocab_size=tokenizer.vocab_size, context_length=16,
                model_width=32, layer_count=1, query_heads=4,
                key_value_heads=2, feed_forward_width=64,
                max_weight_bytes=10 * 1024 * 1024,
            )
            with self.assertRaisesRegex(ValueError, "overlap"):
                train_model_v2(
                    train, validation, tokenizer_path, root / "out.mana",
                    config, steps=1, device_name="cpu",
                )


if __name__ == "__main__":
    unittest.main()
