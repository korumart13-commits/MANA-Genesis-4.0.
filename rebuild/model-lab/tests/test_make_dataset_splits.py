import json
import tempfile
import unittest
from pathlib import Path

from make_dataset_splits import main


class DatasetSplitCliTest(unittest.TestCase):
    def test_creates_disjoint_reproducible_splits_and_hash_report(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "records.txt"
            source.write_text("\\n".join(f"record-{i}" for i in range(20)) + "\\n", encoding="utf-8")
            outputs = [root / name for name in ("train.txt", "validation.txt", "test.txt", "report.json")]
            import sys
            from unittest.mock import patch
            args = ["make_dataset_splits", "--input", str(source), "--train-out", str(outputs[0]),
                    "--validation-out", str(outputs[1]), "--test-out", str(outputs[2]),
                    "--report", str(outputs[3]), "--seed", "42"]
            with patch.object(sys, "argv", args):
                main()
            groups = [set(path.read_text(encoding="utf-8").splitlines()) for path in outputs[:3]]
            self.assertFalse(groups[0] & groups[1])
            self.assertFalse(groups[0] & groups[2])
            self.assertFalse(groups[1] & groups[2])
            self.assertEqual(set.union(*groups), {f"record-{i}" for i in range(20)})
            report = json.loads(outputs[3].read_text(encoding="utf-8"))
            self.assertTrue(report["disjoint_record_sets"])
            self.assertEqual(report["splits"]["test"]["records"], 2)

    def test_rejects_overwrite_without_force(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "records.txt"
            source.write_text("a\\nb\\nc\\n", encoding="utf-8")
            train = root / "train.txt"
            train.write_text("keep", encoding="utf-8")
            import sys
            from unittest.mock import patch
            args = ["make_dataset_splits", "--input", str(source), "--train-out", str(train),
                    "--validation-out", str(root / "validation.txt"), "--test-out", str(root / "test.txt"),
                    "--report", str(root / "report.json")]
            with patch.object(sys, "argv", args), self.assertRaises(SystemExit):
                main()
            self.assertEqual(train.read_text(encoding="utf-8"), "keep")


if __name__ == "__main__":
    unittest.main()
