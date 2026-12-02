import tempfile
import unittest
from pathlib import Path

from mana_bpe_tokenizer import (
    BASE_VOCAB_SIZE, BOS, EOS, ManaBPETokenizer,
)


class ManaBPETokenizerTest(unittest.TestCase):
    def test_round_trip_russian_english_and_emoji(self):
        text = "Привет, MANA!\nДом 🏠 — café"
        tokenizer = ManaBPETokenizer.train([text], vocab_size=400)
        self.assertEqual(tokenizer.decode(tokenizer.encode(text)), text)

    def test_unseen_text_uses_lossless_byte_fallback(self):
        tokenizer = ManaBPETokenizer.train(["абракадабра абракадабра"], vocab_size=300)
        unseen = "日本語 🛰️"
        self.assertEqual(tokenizer.decode(tokenizer.encode(unseen)), unseen)

    def test_training_is_deterministic(self):
        corpus = ["мана интеллект local first", "мана интеллект local first", "offline"]
        first = ManaBPETokenizer.train(corpus, vocab_size=320)
        second = ManaBPETokenizer.train(corpus, vocab_size=320)
        self.assertEqual(first.to_bytes(), second.to_bytes())
        self.assertEqual(first.sha256, second.sha256)

    def test_special_tokens_are_optional_and_skipped_on_decode(self):
        tokenizer = ManaBPETokenizer()
        ids = tokenizer.encode("MANA", add_bos=True, add_eos=True)
        self.assertEqual(ids[0], BOS)
        self.assertEqual(ids[-1], EOS)
        self.assertEqual(tokenizer.decode(ids), "MANA")

    def test_save_load_round_trip_and_hash(self):
        tokenizer = ManaBPETokenizer.train(["hello hello привет привет"], vocab_size=300)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "tokenizer.json"
            tokenizer.save(path)
            loaded = ManaBPETokenizer.load(path)
            self.assertEqual(loaded.to_bytes(), tokenizer.to_bytes())
            self.assertEqual(loaded.sha256, tokenizer.sha256)

    def test_rejects_bad_schema_and_invalid_merge_reference(self):
        with self.assertRaisesRegex(ValueError, "schema"):
            ManaBPETokenizer.from_bytes(b'{"format":"wrong"}')
        bad = (
            '{"format":"MANA-BPE-TOKENIZER-1","base_vocab_size":260,'
            '"vocab_size":261,"merges":[[260,4]]}'
        ).encode()
        with self.assertRaisesRegex(ValueError, "does not exist"):
            ManaBPETokenizer.from_bytes(bad)

    def test_rejects_out_of_range_ids_and_invalid_utf8_payload(self):
        tokenizer = ManaBPETokenizer()
        with self.assertRaises(ValueError):
            tokenizer.decode([BASE_VOCAB_SIZE])
        with self.assertRaises(UnicodeDecodeError):
            tokenizer.decode([4 + 0xFF])

    def test_does_not_overwrite_existing_file_by_default(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "tokenizer.json"
            path.write_text("keep", encoding="utf-8")
            with self.assertRaises(FileExistsError):
                ManaBPETokenizer().save(path)
            self.assertEqual(path.read_text(encoding="utf-8"), "keep")


if __name__ == "__main__":
    unittest.main()
