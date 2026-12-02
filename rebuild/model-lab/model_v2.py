"""Reference PyTorch implementation of the MANA v2 decoder Transformer.

This is an original architecture implementation, not a pretrained model.
It intentionally has no external weights, network access, or KV-cache runtime.
"""
from __future__ import annotations

import math

import torch
import torch.nn as nn
import torch.nn.functional as F

from model_v2_config import ModelV2Config


def apply_rope(x: torch.Tensor, positions: torch.Tensor) -> torch.Tensor:
    """Apply rotary position embedding to [batch, heads, time, head_width]."""
    if x.ndim != 4:
        raise ValueError("RoPE input must have shape [batch, heads, time, head_width]")
    width = x.shape[-1]
    if width % 2:
        raise ValueError("RoPE head width must be even")
    if positions.ndim != 1 or positions.numel() != x.shape[-2]:
        raise ValueError("RoPE positions must match sequence length")
    inv_freq = 1.0 / (
        10000.0 ** (torch.arange(0, width, 2, device=x.device, dtype=torch.float32) / width)
    )
    angles = torch.outer(positions.to(device=x.device, dtype=torch.float32), inv_freq)
    cos = angles.cos().to(dtype=x.dtype)[None, None, :, :]
    sin = angles.sin().to(dtype=x.dtype)[None, None, :, :]
    even = x[..., 0::2]
    odd = x[..., 1::2]
    rotated = torch.stack((even * cos - odd * sin, even * sin + odd * cos), dim=-1)
    return rotated.flatten(-2)


class RMSNorm(nn.Module):
    def __init__(self, width: int, eps: float = 1e-6):
        super().__init__()
        self.weight = nn.Parameter(torch.ones(width))
        self.eps = eps

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        scale = torch.rsqrt(x.float().pow(2).mean(dim=-1, keepdim=True) + self.eps)
        return (x.float() * scale).to(dtype=x.dtype) * self.weight


class GroupedQueryAttention(nn.Module):
    def __init__(self, config: ModelV2Config):
        super().__init__()
        width = config.model_width
        head_width = config.head_width
        self.query_heads = config.query_heads
        self.kv_heads = config.key_value_heads
        self.groups = self.query_heads // self.kv_heads
        self.head_width = head_width
        self.q_proj = nn.Linear(width, self.query_heads * head_width, bias=False)
        self.k_proj = nn.Linear(width, self.kv_heads * head_width, bias=False)
        self.v_proj = nn.Linear(width, self.kv_heads * head_width, bias=False)
        self.o_proj = nn.Linear(width, width, bias=False)

    def forward(self, x: torch.Tensor, positions: torch.Tensor) -> torch.Tensor:
        batch, length, width = x.shape
        q = self.q_proj(x).view(batch, length, self.query_heads, self.head_width).transpose(1, 2)
        k = self.k_proj(x).view(batch, length, self.kv_heads, self.head_width).transpose(1, 2)
        v = self.v_proj(x).view(batch, length, self.kv_heads, self.head_width).transpose(1, 2)
        q = apply_rope(q, positions)
        k = apply_rope(k, positions)
        # Expand KV heads only for this reference implementation; an optimized
        # Android kernel should consume grouped KV heads without materializing copies.
        k = k.repeat_interleave(self.groups, dim=1)
        v = v.repeat_interleave(self.groups, dim=1)
        scores = torch.matmul(q.float(), k.float().transpose(-2, -1))
        scores = scores / math.sqrt(self.head_width)
        causal = torch.triu(
            torch.ones(length, length, dtype=torch.bool, device=x.device), diagonal=1
        )
        scores = scores.masked_fill(causal[None, None, :, :], float("-inf"))
        probabilities = F.softmax(scores, dim=-1).to(dtype=v.dtype)
        attended = torch.matmul(probabilities, v)
        attended = attended.transpose(1, 2).contiguous().view(batch, length, width)
        return self.o_proj(attended)


class SwiGLU(nn.Module):
    def __init__(self, config: ModelV2Config):
        super().__init__()
        self.gate_proj = nn.Linear(config.model_width, config.feed_forward_width, bias=False)
        self.up_proj = nn.Linear(config.model_width, config.feed_forward_width, bias=False)
        self.down_proj = nn.Linear(config.feed_forward_width, config.model_width, bias=False)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        return self.down_proj(F.silu(self.gate_proj(x)) * self.up_proj(x))


class DecoderBlock(nn.Module):
    def __init__(self, config: ModelV2Config):
        super().__init__()
        self.attention_norm = RMSNorm(config.model_width)
        self.attention = GroupedQueryAttention(config)
        self.ffn_norm = RMSNorm(config.model_width)
        self.feed_forward = SwiGLU(config)

    def forward(self, x: torch.Tensor, positions: torch.Tensor) -> torch.Tensor:
        x = x + self.attention(self.attention_norm(x), positions)
        return x + self.feed_forward(self.ffn_norm(x))


class ManaModelV2(nn.Module):
    """Decoder-only Transformer v2 reference graph; logits shape [B,T,V]."""
    def __init__(self, config: ModelV2Config):
        super().__init__()
        config.validate()
        self.config = config
        self.token_embedding = nn.Embedding(config.vocab_size, config.model_width)
        self.layers = nn.ModuleList(
            [DecoderBlock(config) for _ in range(config.layer_count)]
        )
        self.final_norm = RMSNorm(config.model_width)
        self.lm_head = nn.Linear(config.model_width, config.vocab_size, bias=False)
        self.apply(self._initialize)

    @staticmethod
    def _initialize(module: nn.Module) -> None:
        if isinstance(module, nn.Linear):
            nn.init.normal_(module.weight, mean=0.0, std=0.02)
        elif isinstance(module, nn.Embedding):
            nn.init.normal_(module.weight, mean=0.0, std=0.02)

    def forward(self, input_ids: torch.Tensor) -> torch.Tensor:
        if input_ids.ndim != 2 or input_ids.shape[1] < 1:
            raise ValueError("input_ids must have shape [batch, non-empty sequence]")
        if input_ids.shape[1] > self.config.context_length:
            raise ValueError("input sequence exceeds configured context length")
        if input_ids.dtype not in (torch.int32, torch.int64):
            raise TypeError("input_ids must use int32 or int64")
        if torch.any(input_ids < 0) or torch.any(input_ids >= self.config.vocab_size):
            raise ValueError("input token ID is outside configured vocabulary")
        positions = torch.arange(input_ids.shape[1], device=input_ids.device)
        hidden = self.token_embedding(input_ids.long())
        for layer in self.layers:
            hidden = layer(hidden, positions)
        return self.lm_head(self.final_norm(hidden))

    @staticmethod
    def loss(logits: torch.Tensor, targets: torch.Tensor) -> torch.Tensor:
        if logits.ndim != 3 or targets.shape != logits.shape[:2]:
            raise ValueError("targets must match [batch, sequence] logits dimensions")
        return F.cross_entropy(
            logits.reshape(-1, logits.shape[-1]), targets.reshape(-1).long()
        )
