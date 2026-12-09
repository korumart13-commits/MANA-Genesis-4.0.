import unittest

from split_corpus import split_records


class SplitRecordsTest(unittest.TestCase):
    def test_is_deterministic_for_same_seed(self):
        records = [f"record-{i}" for i in range(20)]
        self.assertEqual(split_records(records, seed=123), split_records(records, seed=123))

    def test_train_and_validation_are_disjoint_and_complete(self):
        records = [f"record-{i}" for i in range(20)]
        train, validation = split_records(records, seed=2026)
        self.assertEqual(set(train).intersection(validation), set())
        self.assertEqual(set(train).union(validation), set(records))
        self.assertEqual(len(train), 18)
        self.assertEqual(len(validation), 2)

    def test_different_seed_changes_order(self):
        records = [f"record-{i}" for i in range(30)]
        self.assertNotEqual(split_records(records, seed=1), split_records(records, seed=2))

    def test_rejects_too_few_records(self):
        with self.assertRaisesRegex(ValueError, "at least two"):
            split_records(["only-one"], seed=1)

    def test_three_way_split_rejects_duplicate_records(self):
        from split_corpus import split_train_validation_test
        with self.assertRaisesRegex(ValueError, "duplicate"):
            split_train_validation_test(["same", "same", "other"], seed=1)

    def test_does_not_mutate_input(self):
        records = ["one", "two", "three"]
        original = list(records)
        split_records(records, seed=7)
        self.assertEqual(records, original)


if __name__ == "__main__":
    unittest.main()
