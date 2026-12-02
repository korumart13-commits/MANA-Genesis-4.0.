import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import export_checkpoint
from model_v2 import ManaModelV2
from model_v2_config import ModelV2Config
from evaluate_model_v2 import evaluate_model_v2


def digest(raw):
    return hashlib.sha256(raw).hexdigest()


class EvaluateModelV2Test(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.tokenizer = ManaBPETokenizer()
        self.tokenizer_path = self.root / "tokenizer.json"
        self.tokenizer.save(self.tokenizer_path)
        config = ModelV2Config(
            vocab_size=self.tokenizer.vocab_size,
            context_length=8,
            model_width=16,
            layer_count=1,
            query_heads=4,
            key_value_heads=2,
            feed_forward_width=32,
            max_weight_bytes=2 * 1024 * 1024,
            max_kv_cache_bytes=2 * 1024 * 1024,
        )
        model = ManaModelV2(config)
        self.checkpoint_path = self.root / "candidate.manamdl2"
        export_checkpoint(model, self.tokenizer.sha256, self.checkpoint_path)

        self.train_path = self.root / "train.txt"
        self.validation_path = self.root / "validation.txt"
        self.test_path = self.root / "test.txt"
        self.train_raw = "train record one\ntrain record two\n".encode()
        self.validation_raw = "validation record one\nvalidation record two\n".encode()
        self.test_raw = "held out record alpha\nheld out record beta\n".encode()
        self.train_path.write_bytes(self.train_raw)
        self.validation_path.write_bytes(self.validation_raw)
        self.test_path.write_bytes(self.test_raw)

        self.training_report_path = self.root / "training-report.json"
        self.training_report_path.write_text(json.dumps({
            "format": "MANA-MODEL-V2-TRAINING-REPORT-1",
            "status": "TRAINED_NOT_DEVICE_VERIFIED",
            "train_corpus_sha256": digest(self.train_raw),
            "validation_corpus_sha256": digest(self.validation_raw),
        }), encoding="utf-8")

    def tearDown(self):
        self.temp.cleanup()

    def evaluate(self, output=None):
        return evaluate_model_v2(
            self.checkpoint_path, self.tokenizer_path, self.train_path,
            self.validation_path, self.test_path, self.training_report_path,
            output_path=output, device_name="cpu"
        )

    def test_scores_only_disjoint_held_out_corpus(self):
        output = self.root / "evaluation.json"
        report = self.evaluate(output)
        self.assertEqual(report["status"], "TEST_EVALUATED_NOT_QUALITY_CERTIFIED")
        self.assertGreater(report["test_tokens_scored"], 0)
        self.assertGreater(report["mean_cross_entropy_nats"], 0.0)
        self.assertGreater(report["perplexity"], 1.0)
        self.assertEqual(report["test_corpus_sha256"], digest(self.test_raw))
        self.assertTrue(output.is_file())
        self.assertEqual(json.loads(output.read_text())["test_records"], 2)

    def test_rejects_test_record_leakage(self):
        self.test_path.write_text("held out record alpha\ntrain record one\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "overlaps"):
            self.evaluate()

    def test_rejects_training_report_hash_mismatch(self):
        self.train_path.write_text("modified training records\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "train corpus hash"):
            self.evaluate()

    def test_rejects_duplicate_test_records(self):
        self.test_path.write_text("same test record\nsame test record\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "duplicate"):
            self.evaluate()


if __name__ == "__main__":
    unittest.main()
