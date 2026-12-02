import unittest

from model_v2_config import ModelV2Config


class ModelV2ConfigTest(unittest.TestCase):
    def test_default_phone_candidate_is_within_declared_budgets(self):
        report = ModelV2Config().resource_report()
        self.assertEqual(report["status"], "CONFIG_VALIDATED_NOT_TRAINED")
        self.assertGreater(report["parameter_count"], 1_000_000)
        self.assertLess(report["weight_bytes"], 512 * 1024 * 1024)
        self.assertLess(report["kv_cache_bytes_fp32"], 256 * 1024 * 1024)

    def test_grouped_query_heads_must_divide_query_heads(self):
        with self.assertRaisesRegex(ValueError, "query_heads"):
            ModelV2Config(query_heads=8, key_value_heads=3).resource_report()

    def test_rope_head_width_must_be_even(self):
        with self.assertRaisesRegex(ValueError, "head_width"):
            ModelV2Config(model_width=30, query_heads=10, key_value_heads=2).resource_report()

    def test_width_must_divide_query_heads(self):
        with self.assertRaisesRegex(ValueError, "model_width"):
            ModelV2Config(model_width=510).resource_report()

    def test_rejects_weight_budget_overrun(self):
        config = ModelV2Config(
            vocab_size=8192, model_width=1024, query_heads=16,
            key_value_heads=4, feed_forward_width=2816,
            max_weight_bytes=1024,
        )
        with self.assertRaisesRegex(ValueError, "exceed budget"):
            config.resource_report()

    def test_rejects_kv_cache_budget_above_safety_ceiling(self):
        with self.assertRaisesRegex(ValueError, "256 MiB safety ceiling"):
            ModelV2Config(max_kv_cache_bytes=256 * 1024 * 1024 + 1).resource_report()

    def test_rejects_weight_budget_above_safety_ceiling(self):
        with self.assertRaisesRegex(ValueError, "512 MiB safety ceiling"):
            ModelV2Config(max_weight_bytes=512 * 1024 * 1024 + 1).resource_report()

    def test_fp16_reduces_weight_estimate_not_kv_precision(self):
        fp32 = ModelV2Config().resource_report()
        fp16 = ModelV2Config(bytes_per_weight=2).resource_report()
        self.assertEqual(fp16["weight_bytes"], fp32["weight_bytes"] // 2)
        self.assertEqual(fp16["kv_cache_bytes_fp32"], fp32["kv_cache_bytes_fp32"])


if __name__ == "__main__":
    unittest.main()
