import unittest

import torch

from model_v2 import ManaModelV2, RMSNorm, apply_rope
from model_v2_config import ModelV2Config


def small_config():
    return ModelV2Config(
        vocab_size=300, context_length=32, model_width=32,
        layer_count=2, query_heads=4, key_value_heads=2,
        feed_forward_width=64, max_weight_bytes=10 * 1024 * 1024,
    )


class ManaModelV2Test(unittest.TestCase):
    def test_forward_shape_and_finite_logits(self):
        model = ManaModelV2(small_config())
        tokens = torch.randint(0, 300, (2, 12), dtype=torch.long)
        logits = model(tokens)
        self.assertEqual(tuple(logits.shape), (2, 12, 300))
        self.assertTrue(torch.isfinite(logits).all().item())

    def test_future_tokens_do_not_change_previous_logits(self):
        torch.manual_seed(7)
        model = ManaModelV2(small_config()).eval()
        original = torch.tensor([[10, 11, 12, 13, 14]], dtype=torch.long)
        changed = torch.tensor([[10, 11, 12, 99, 98]], dtype=torch.long)
        with torch.no_grad():
            first = model(original)
            second = model(changed)
        self.assertTrue(torch.allclose(first[:, :3], second[:, :3], atol=1e-6, rtol=1e-6))

    def test_loss_and_backward_are_finite(self):
        model = ManaModelV2(small_config())
        tokens = torch.randint(0, 300, (2, 10), dtype=torch.long)
        logits = model(tokens)
        loss = model.loss(logits[:, :-1], tokens[:, 1:])
        self.assertTrue(torch.isfinite(loss).item())
        loss.backward()
        self.assertIsNotNone(model.token_embedding.weight.grad)
        self.assertTrue(torch.isfinite(model.token_embedding.weight.grad).all().item())

    def test_rejects_context_and_token_id_overflow(self):
        model = ManaModelV2(small_config())
        with self.assertRaisesRegex(ValueError, "context"):
            model(torch.zeros((1, 33), dtype=torch.long))
        with self.assertRaisesRegex(ValueError, "token ID"):
            model(torch.tensor([[300]], dtype=torch.long))

    def test_rope_rejects_odd_head_width(self):
        with self.assertRaisesRegex(ValueError, "even"):
            apply_rope(torch.zeros((1, 2, 3, 5)), torch.arange(3))

    def test_rmsnorm_preserves_shape_and_finite_values(self):
        norm = RMSNorm(16)
        output = norm(torch.randn(2, 3, 16))
        self.assertEqual(tuple(output.shape), (2, 3, 16))
        self.assertTrue(torch.isfinite(output).all().item())


if __name__ == "__main__":
    unittest.main()
