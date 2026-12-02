"""Validated, scalable MANA Model v2 architecture configuration and resource estimator.

This is a planning/validation layer only. It does not create weights or imply
that the v2 training or Android inference runtime is implemented.
"""
from __future__ import annotations

from dataclasses import asdict, dataclass
import argparse
import json


@dataclass(frozen=True)
class ModelV2Config:
    vocab_size: int = 8192
    context_length: int = 2048
    model_width: int = 512
    layer_count: int = 8
    query_heads: int = 8
    key_value_heads: int = 2
    feed_forward_width: int = 1376
    bytes_per_weight: int = 4
    max_weight_bytes: int = 512 * 1024 * 1024
    max_kv_cache_bytes: int = 256 * 1024 * 1024

    def validate(self) -> None:
        positive = (
            self.vocab_size, self.context_length, self.model_width,
            self.layer_count, self.query_heads, self.key_value_heads,
            self.feed_forward_width, self.bytes_per_weight,
            self.max_weight_bytes, self.max_kv_cache_bytes,
        )
        if any(value <= 0 for value in positive):
            raise ValueError("all model dimensions and resource limits must be positive")
        if self.max_kv_cache_bytes > 256 * 1024 * 1024:
            raise ValueError("max_kv_cache_bytes exceeds the 256 MiB safety ceiling")
        if self.max_weight_bytes > 512 * 1024 * 1024:
            raise ValueError("max_weight_bytes exceeds the 512 MiB safety ceiling")
        if self.model_width % self.query_heads:
            raise ValueError("model_width must be divisible by query_heads")
        if (self.model_width // self.query_heads) % 2:
            raise ValueError("head_width must be even for RoPE")
        if self.query_heads % self.key_value_heads:
            raise ValueError("query_heads must be divisible by key_value_heads")
        if self.bytes_per_weight not in (2, 4):
            raise ValueError("v2 currently supports FP16 or FP32 storage estimates only")
        if self.vocab_size < 260:
            raise ValueError("vocabulary must include the reserved tokens and byte fallback")
        if self.context_length > 32768:
            raise ValueError("context_length exceeds the v2 safety ceiling")
        if self.model_width > 4096 or self.layer_count > 64:
            raise ValueError("model dimensions exceed the v2 safety ceiling")

    @property
    def head_width(self) -> int:
        return self.model_width // self.query_heads

    def parameter_count(self) -> int:
        self.validate()
        # Untied token embedding and LM head, GQA Q/K/V/O projections,
        # two RMSNorm vectors per block + final RMSNorm, and SwiGLU MLP.
        embedding = 2 * self.vocab_size * self.model_width
        per_layer_attention = (
            2 * self.model_width * self.model_width
            + 2 * self.model_width * self.key_value_heads * self.head_width
        )
        per_layer_mlp = 3 * self.model_width * self.feed_forward_width
        per_layer_norms = 2 * self.model_width
        final_norm = self.model_width
        return embedding + self.layer_count * (
            per_layer_attention + per_layer_mlp + per_layer_norms
        ) + final_norm

    def weight_bytes(self) -> int:
        return self.parameter_count() * self.bytes_per_weight

    def kv_cache_bytes(self) -> int:
        self.validate()
        return (
            2 * self.layer_count * self.key_value_heads
            * self.context_length * self.head_width * 4
        )

    def resource_report(self) -> dict:
        self.validate()
        params = self.parameter_count()
        weights = self.weight_bytes()
        kv_cache = self.kv_cache_bytes()
        if weights > self.max_weight_bytes:
            raise ValueError(
                f"estimated weights {weights} bytes exceed budget {self.max_weight_bytes}"
            )
        if kv_cache > self.max_kv_cache_bytes:
            raise ValueError(
                f"estimated KV cache {kv_cache} bytes exceed budget {self.max_kv_cache_bytes}"
            )
        return {
            "format": "MANA-MODEL-V2-RESOURCE-ESTIMATE-1",
            "status": "CONFIG_VALIDATED_NOT_TRAINED",
            "architecture": "decoder_transformer_rope_rmsnorm_swiglu_grouped_query_attention",
            "config": asdict(self),
            "parameter_count": params,
            "weight_bytes": weights,
            "kv_cache_bytes_fp32": kv_cache,
            "limitations": [
                "estimates exclude runtime, tokenizer, activations, optimizer and Android process overhead",
                "v2 training, checkpoint format and Kotlin inference are not implemented",
                "FP16 is a storage estimate; numerical parity and device support must be verified",
            ],
        }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--context", type=int, default=2048)
    parser.add_argument("--width", type=int, default=512)
    parser.add_argument("--layers", type=int, default=8)
    parser.add_argument("--query-heads", type=int, default=8)
    parser.add_argument("--kv-heads", type=int, default=2)
    parser.add_argument("--ffn-width", type=int, default=1376)
    parser.add_argument("--fp16", action="store_true")
    args = parser.parse_args()
    config = ModelV2Config(
        context_length=args.context,
        model_width=args.width,
        layer_count=args.layers,
        query_heads=args.query_heads,
        key_value_heads=args.kv_heads,
        feed_forward_width=args.ffn_width,
        bytes_per_weight=2 if args.fp16 else 4,
    )
    print(json.dumps(config.resource_report(), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
