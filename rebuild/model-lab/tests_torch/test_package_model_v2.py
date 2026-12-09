import tempfile
import unittest
from pathlib import Path

import torch

from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import export_checkpoint
from model_v2 import ManaModelV2
from model_v2_config import ModelV2Config
from package_model_v2 import create_package, read_package


class ManaModelPackageTest(unittest.TestCase):
    def test_creates_and_reads_single_file_install_package(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            tokenizer_path = root / "tokenizer.json"
            checkpoint_path = root / "model.manamdl2"
            package_path = root / "model.manapack"
            tokenizer = ManaBPETokenizer.train(["MANA MANA local model"], vocab_size=280)
            tokenizer.save(tokenizer_path)
            config = ModelV2Config(
                vocab_size=tokenizer.vocab_size, context_length=16,
                model_width=16, layer_count=1, query_heads=4,
                key_value_heads=2, feed_forward_width=32,
                max_weight_bytes=10 * 1024 * 1024,
                max_kv_cache_bytes=1024 * 1024,
            )
            torch.manual_seed(9)
            model = ManaModelV2(config)
            export_checkpoint(model, tokenizer.sha256, checkpoint_path)
            report = create_package(tokenizer_path, checkpoint_path, package_path)
            unpacked_tokenizer, unpacked_checkpoint = read_package(package_path.read_bytes())
            self.assertEqual(unpacked_tokenizer, tokenizer_path.read_bytes())
            self.assertEqual(unpacked_checkpoint, checkpoint_path.read_bytes())
            self.assertEqual(report["format"], "MANAPKG2")

    def test_rejects_corruption_and_trailing_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            tokenizer_path = root / "tokenizer.json"
            checkpoint_path = root / "model.manamdl2"
            package_path = root / "model.manapack"
            tokenizer = ManaBPETokenizer.train(["repeat repeat"], vocab_size=270)
            tokenizer.save(tokenizer_path)
            config = ModelV2Config(
                vocab_size=tokenizer.vocab_size, context_length=16,
                model_width=16, layer_count=1, query_heads=4,
                key_value_heads=2, feed_forward_width=32,
                max_weight_bytes=10 * 1024 * 1024,
                max_kv_cache_bytes=1024 * 1024,
            )
            export_checkpoint(ManaModelV2(config), tokenizer.sha256, checkpoint_path)
            create_package(tokenizer_path, checkpoint_path, package_path)
            raw = package_path.read_bytes()
            with self.assertRaisesRegex(ValueError, "length mismatch|trailing"):
                read_package(raw + b"extra")
            damaged = bytearray(raw)
            damaged[-1] ^= 0x01
            with self.assertRaisesRegex(ValueError, "sha256 mismatch"):
                read_package(bytes(damaged))


if __name__ == "__main__":
    unittest.main()
