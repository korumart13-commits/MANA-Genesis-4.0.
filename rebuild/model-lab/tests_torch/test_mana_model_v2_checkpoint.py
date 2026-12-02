import hashlib
import tempfile
import unittest
from pathlib import Path

import torch

from mana_model_v2_checkpoint import export_checkpoint, load_checkpoint
from model_v2 import ManaModelV2
from model_v2_config import ModelV2Config


def small_config():
    return ModelV2Config(
        vocab_size=300, context_length=32, model_width=32,
        layer_count=2, query_heads=4, key_value_heads=2,
        feed_forward_width=64, max_weight_bytes=10 * 1024 * 1024,
    )


class ManaModelV2CheckpointTest(unittest.TestCase):
    def test_round_trip_preserves_logits_and_tokenizer_hash(self):
        torch.manual_seed(19)
        model = ManaModelV2(small_config()).eval()
        tokenizer_hash = hashlib.sha256(b"test tokenizer").hexdigest()
        tokens = torch.tensor([[10, 11, 12, 13]], dtype=torch.long)
        with torch.no_grad():
            expected = model(tokens)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "model.mana"
            report = export_checkpoint(model, tokenizer_hash, path)
            loaded = load_checkpoint(path, expected_tokenizer_sha256=tokenizer_hash).eval()
            with torch.no_grad():
                actual = loaded(tokens)
        self.assertEqual(report["format"], "MANAMDL2")
        self.assertTrue(torch.allclose(expected, actual, atol=0, rtol=0))

    def test_rejects_tokenizer_mismatch(self):
        model = ManaModelV2(small_config())
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "model.mana"
            export_checkpoint(model, "a" * 64, path)
            with self.assertRaisesRegex(ValueError, "tokenizer hash"):
                load_checkpoint(path, expected_tokenizer_sha256="b" * 64)

    def test_rejects_corrupted_payload_checksum(self):
        model = ManaModelV2(small_config())
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "model.mana"
            export_checkpoint(model, "c" * 64, path)
            raw = bytearray(path.read_bytes())
            raw[-1] ^= 0x01
            path.write_bytes(raw)
            with self.assertRaisesRegex(ValueError, "checksum"):
                load_checkpoint(path)

    def test_rejects_trailing_bytes_even_with_updated_payload_hash(self):
        import json
        import struct

        model = ManaModelV2(small_config())
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "model.mana"
            export_checkpoint(model, "d" * 64, path)
            raw = path.read_bytes()
            header_len = struct.unpack_from("<I", raw, 8)[0]
            start = 12
            header = json.loads(raw[start:start + header_len])
            payload = raw[start + header_len:] + b"x"
            header["payload_sha256"] = hashlib.sha256(payload).hexdigest()
            encoded = (json.dumps(header, sort_keys=True, separators=(",", ":")) + "\n").encode()
            path.write_bytes(raw[:8] + struct.pack("<I", len(encoded)) + encoded + payload)
            with self.assertRaisesRegex(ValueError, "trailing bytes"):
                load_checkpoint(path)

    def test_refuses_overwrite_without_force(self):
        model = ManaModelV2(small_config())
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "model.mana"
            export_checkpoint(model, "e" * 64, path)
            with self.assertRaises(FileExistsError):
                export_checkpoint(model, "e" * 64, path)
            self.assertEqual(load_checkpoint(path).config, model.config)


if __name__ == "__main__":
    unittest.main()
