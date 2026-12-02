import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from prepare_corpus import DatasetError, build_corpus


class PrepareCorpusTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.records = self.root / "records.jsonl"
        self.sources = self.root / "sources.json"

    def tearDown(self):
        self.temp.cleanup()

    def write_inputs(self, records, *, allowed_uses=None):
        source_bytes = b"test source snapshot"
        (self.root / "source.txt").write_bytes(source_bytes)
        source = {
            "source_id": "owned-notes",
            "origin": "user-provided test corpus",
            "license": "User-owned; explicit permission",
            "license_url": "https://example.invalid/permission",
            "collected_at": "2026-12-02T00:00:00Z",
            "source_file": "source.txt",
            "sha256": hashlib.sha256(source_bytes).hexdigest(),
            "allowed_uses": allowed_uses or ["model_training"],
        }
        self.sources.write_text(json.dumps({"sources": [source]}), encoding="utf-8")
        self.records.write_text(
            "".join(json.dumps(item, ensure_ascii=False) + "\n" for item in records),
            encoding="utf-8",
        )

    def test_normalizes_and_builds_deterministic_corpus(self):
        self.write_inputs([
            {"record_id": "a", "source_id": "owned-notes", "text": "  Привет   мир  ", "personal": False},
            {"record_id": "b", "source_id": "owned-notes", "text": "Привет мир", "personal": False},
            {"record_id": "c", "source_id": "owned-notes", "text": "Вторая строка", "personal": False},
        ])
        first, report1 = build_corpus(self.records, self.sources)
        second, report2 = build_corpus(self.records, self.sources)
        self.assertEqual(first, "Привет мир\nВторая строка\n".encode())
        self.assertEqual(report1, report2)
        self.assertEqual(report1["duplicate_count"], 1)
        self.assertEqual(report1["record_count"], 2)

    def test_personal_records_need_separate_training_consent(self):
        self.write_inputs([
            {"record_id": "private", "source_id": "owned-notes", "text": "secret", "personal": True},
            {"record_id": "approved", "source_id": "owned-notes", "text": "allowed", "personal": True, "training_consent": True},
        ])
        corpus, report = build_corpus(self.records, self.sources)
        self.assertEqual(corpus, b"allowed\n")
        self.assertEqual(report["excluded_personal_without_consent"], 1)
        self.assertEqual(report["included_record_ids"], ["approved"])

    def test_rejects_source_without_training_license(self):
        self.write_inputs([], allowed_uses=["research"])
        with self.assertRaisesRegex(DatasetError, "does not explicitly permit"):
            build_corpus(self.records, self.sources)

    def test_rejects_unknown_source_and_duplicate_ids(self):
        self.write_inputs([
            {"record_id": "x", "source_id": "missing", "text": "x", "personal": False},
        ])
        with self.assertRaisesRegex(DatasetError, "unknown source"):
            build_corpus(self.records, self.sources)
        self.write_inputs([
            {"record_id": "x", "source_id": "owned-notes", "text": "one", "personal": False},
            {"record_id": "x", "source_id": "owned-notes", "text": "two", "personal": False},
        ])
        with self.assertRaisesRegex(DatasetError, "duplicate record_id"):
            build_corpus(self.records, self.sources)

    def test_missing_personal_flag_is_private_by_default(self):
        self.write_inputs([
            {"record_id": "unspecified", "source_id": "owned-notes", "text": "must stay out"},
        ])
        corpus, report = build_corpus(self.records, self.sources)
        self.assertEqual(corpus, b"")
        self.assertEqual(report["excluded_personal_without_consent"], 1)

    def test_rejects_oversized_record(self):
        self.write_inputs([])
        self.records.write_bytes(b'{"record_id":"large","source_id":"owned-notes","text":"' + b"x" * 65537 + b'"}\\n')
        with self.assertRaisesRegex(DatasetError, "exceeds 65536 bytes"):
            build_corpus(self.records, self.sources)

    def test_rejects_invalid_json(self):
        self.write_inputs([])
        self.records.write_text("{bad json}\n", encoding="utf-8")
        with self.assertRaisesRegex(DatasetError, "invalid UTF-8 JSON"):
            build_corpus(self.records, self.sources)


    def test_excludes_secret_like_records(self):
        self.write_inputs([
            {"record_id": "secret", "source_id": "owned-notes", "text": "api_key=sk-abcdefghijklmnopqrstuvwxyz123456", "personal": False},
            {"record_id": "safe", "source_id": "owned-notes", "text": "обычный текст", "personal": False},
        ])
        corpus, report = build_corpus(self.records, self.sources)
        self.assertEqual(corpus, "обычный текст\n".encode())
        self.assertEqual(report["excluded_secret_like"], 1)

    def test_verifies_declared_source_file_hash(self):
        self.write_inputs([
            {"record_id": "ok", "source_id": "owned-notes", "text": "licensed text", "personal": False},
        ])
        source_file = self.root / "source.txt"
        source_bytes = b"licensed source snapshot"
        source_file.write_bytes(source_bytes)
        manifest = json.loads(self.sources.read_text(encoding="utf-8"))
        manifest["sources"][0]["source_file"] = source_file.name
        manifest["sources"][0]["sha256"] = hashlib.sha256(source_bytes).hexdigest()
        self.sources.write_text(json.dumps(manifest), encoding="utf-8")
        corpus, _ = build_corpus(self.records, self.sources)
        self.assertEqual(corpus, b"licensed text\n")
        manifest["sources"][0]["sha256"] = "0" * 64
        self.sources.write_text(json.dumps(manifest), encoding="utf-8")
        with self.assertRaisesRegex(DatasetError, "source sha256 mismatch"):
            build_corpus(self.records, self.sources)

    def test_missing_allowed_uses_is_reported_as_dataset_error(self):
        self.write_inputs([])
        manifest = json.loads(self.sources.read_text(encoding="utf-8"))
        del manifest["sources"][0]["allowed_uses"]
        self.sources.write_text(json.dumps(manifest), encoding="utf-8")
        with self.assertRaisesRegex(DatasetError, "allowed_uses must be a string array"):
            build_corpus(self.records, self.sources)

if __name__ == "__main__":
    unittest.main()
