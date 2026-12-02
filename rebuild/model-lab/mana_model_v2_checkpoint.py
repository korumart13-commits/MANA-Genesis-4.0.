"""Strict, non-pickle MANAMDL2 checkpoint format for MANA Model v2."""
from __future__ import annotations

import hashlib
import json
import os
import re
import struct
import tempfile
from dataclasses import asdict, fields
from pathlib import Path

import torch

from model_v2 import ManaModelV2
from model_v2_config import ModelV2Config

MAGIC = b"MANAMDL2"
FORMAT = "MANAMDL2"
VERSION = 2
MAX_HEADER_BYTES = 1024 * 1024
MAX_CHECKPOINT_BYTES = 512 * 1024 * 1024
_HASH_RE = re.compile(r"^[0-9a-f]{64}$")
_TOP_LEVEL_KEYS = {
    "format", "version", "config", "dtype", "tokenizer_sha256",
    "parameter_count", "tensor_count", "payload_sha256", "tensors",
}


def _strict_json(raw: bytes) -> dict:
    def no_duplicate_keys(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError(f"duplicate JSON key: {key}")
            result[key] = value
        return result
    try:
        value = json.loads(raw.decode("utf-8"), object_pairs_hook=no_duplicate_keys)
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError("invalid MANAMDL2 header JSON") from exc
    if not isinstance(value, dict):
        raise ValueError("MANAMDL2 header must be a JSON object")
    return value


def _config_from_header(value: object) -> ModelV2Config:
    expected = {field.name for field in fields(ModelV2Config)}
    if not isinstance(value, dict) or set(value) != expected:
        raise ValueError("checkpoint model config fields do not match schema")
    for key, item in value.items():
        if not isinstance(item, int) or isinstance(item, bool):
            raise ValueError(f"config field {key} must be an integer")
    config = ModelV2Config(**value)
    if config.bytes_per_weight != 4:
        raise ValueError("MANAMDL2 v1 checkpoint currently stores FP32 weights only")
    config.resource_report()
    return config


def export_checkpoint(model: ManaModelV2, tokenizer_sha256: str,
                      path: str | Path, force: bool = False) -> dict:
    if not _HASH_RE.fullmatch(tokenizer_sha256):
        raise ValueError("tokenizer_sha256 must be 64 lowercase hexadecimal characters")
    if model.config.bytes_per_weight != 4:
        raise ValueError("MANAMDL2 v1 checkpoint currently stores FP32 weights only")
    destination = Path(path)
    if destination.exists() and not force:
        raise FileExistsError(f"refusing to overwrite {destination}; pass force=True")
    destination.parent.mkdir(parents=True, exist_ok=True)

    payload_parts: list[bytes] = []
    tensor_meta: list[dict] = []
    offset = 0
    parameter_count = 0
    for name, tensor in model.state_dict().items():
        value = tensor.detach().to(device="cpu", dtype=torch.float32).contiguous()
        if not torch.isfinite(value).all().item():
            raise ValueError(f"tensor {name} contains non-finite values")
        # Tensor storage exposes the raw contiguous CPU bytes without NumPy.
        raw = bytes(value.untyped_storage())
        expected_raw_bytes = value.numel() * 4
        if len(raw) != expected_raw_bytes:
            raise ValueError(f"unexpected storage length for tensor {name}")
        shape = list(value.shape)
        tensor_meta.append({
            "name": name, "shape": shape, "offset": offset, "nbytes": len(raw)
        })
        payload_parts.append(raw)
        offset += len(raw)
        parameter_count += value.numel()

    payload = b"".join(payload_parts)
    if len(payload) > MAX_CHECKPOINT_BYTES or len(payload) > model.config.max_weight_bytes:
        raise ValueError("checkpoint payload exceeds configured weight/safety budget")
    header = {
        "format": FORMAT,
        "version": VERSION,
        "config": asdict(model.config),
        "dtype": "float32",
        "tokenizer_sha256": tokenizer_sha256,
        "parameter_count": parameter_count,
        "tensor_count": len(tensor_meta),
        "payload_sha256": hashlib.sha256(payload).hexdigest(),
        "tensors": tensor_meta,
    }
    encoded_header = (
        json.dumps(header, ensure_ascii=False, sort_keys=True,
                   separators=(",", ":")) + "\n"
    ).encode("utf-8")
    if len(encoded_header) > MAX_HEADER_BYTES:
        raise ValueError("checkpoint header exceeds 1 MiB safety limit")
    if len(MAGIC) != 8:
        raise AssertionError("MANAMDL2 magic must be exactly eight bytes")

    fd, temporary_name = tempfile.mkstemp(
        prefix=f".{destination.name}.", dir=destination.parent
    )
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(MAGIC)
            stream.write(struct.pack("<I", len(encoded_header)))
            stream.write(encoded_header)
            stream.write(payload)
            stream.flush()
            os.fsync(stream.fileno())
        if destination.exists() and not force:
            raise FileExistsError(f"refusing to overwrite {destination}; pass force=True")
        os.replace(temporary_name, destination)
    except Exception:
        try:
            os.unlink(temporary_name)
        except OSError:
            pass
        raise
    return {
        "format": FORMAT,
        "bytes": destination.stat().st_size,
        "parameter_count": parameter_count,
        "tensor_count": len(tensor_meta),
        "tokenizer_sha256": tokenizer_sha256,
        "checkpoint_sha256": hashlib.sha256(destination.read_bytes()).hexdigest(),
    }


def load_checkpoint(path: str | Path,
                    expected_tokenizer_sha256: str | None = None) -> ManaModelV2:
    source = Path(path)
    file_size = source.stat().st_size
    if file_size < 12 or file_size > MAX_CHECKPOINT_BYTES + MAX_HEADER_BYTES + 12:
        raise ValueError("checkpoint file size is outside safety limits")
    raw = source.read_bytes()
    if raw[:8] != MAGIC:
        raise ValueError("invalid MANAMDL2 magic")
    header_length = struct.unpack_from("<I", raw, 8)[0]
    if header_length < 2 or header_length > MAX_HEADER_BYTES:
        raise ValueError("MANAMDL2 header length is outside safety limits")
    payload_start = 12 + header_length
    if payload_start > len(raw):
        raise ValueError("truncated MANAMDL2 header")
    header = _strict_json(raw[12:payload_start])
    if set(header) != _TOP_LEVEL_KEYS:
        raise ValueError("MANAMDL2 header fields do not match schema")
    if header["format"] != FORMAT or header["version"] != VERSION:
        raise ValueError("unsupported MANAMDL2 version")
    if header["dtype"] != "float32":
        raise ValueError("unsupported MANAMDL2 tensor dtype")
    tokenizer_hash = header["tokenizer_sha256"]
    if not isinstance(tokenizer_hash, str) or not _HASH_RE.fullmatch(tokenizer_hash):
        raise ValueError("invalid tokenizer SHA-256 in checkpoint")
    if expected_tokenizer_sha256 is not None:
        if not _HASH_RE.fullmatch(expected_tokenizer_sha256):
            raise ValueError("expected tokenizer hash must be lowercase SHA-256")
        if tokenizer_hash != expected_tokenizer_sha256:
            raise ValueError("checkpoint tokenizer hash does not match loaded tokenizer")

    config = _config_from_header(header["config"])
    payload = raw[payload_start:]
    if len(payload) > config.max_weight_bytes:
        raise ValueError("checkpoint payload exceeds configured weight budget")
    if not isinstance(header["payload_sha256"], str) or not _HASH_RE.fullmatch(header["payload_sha256"]):
        raise ValueError("invalid payload SHA-256 in checkpoint")
    if hashlib.sha256(payload).hexdigest() != header["payload_sha256"]:
        raise ValueError("MANAMDL2 payload checksum mismatch")
    if not isinstance(header["tensors"], list):
        raise ValueError("MANAMDL2 tensors must be a list")
    if not isinstance(header["tensor_count"], int) or isinstance(header["tensor_count"], bool):
        raise ValueError("invalid tensor_count")
    if header["tensor_count"] != len(header["tensors"]):
        raise ValueError("tensor_count does not match tensor table")
    if not isinstance(header["parameter_count"], int) or isinstance(header["parameter_count"], bool):
        raise ValueError("invalid parameter_count")

    candidate = ManaModelV2(config)
    expected_state = candidate.state_dict()
    if len(expected_state) != len(header["tensors"]):
        raise ValueError("checkpoint tensor count does not match model architecture")
    cursor = 0
    loaded_state = {}
    total_parameters = 0
    for (expected_name, expected_tensor), meta in zip(expected_state.items(), header["tensors"]):
        if not isinstance(meta, dict) or set(meta) != {"name", "shape", "offset", "nbytes"}:
            raise ValueError("invalid tensor metadata schema")
        if meta["name"] != expected_name:
            raise ValueError("checkpoint tensor order/name does not match model architecture")
        shape = meta["shape"]
        if (not isinstance(shape, list) or not shape
                or any(not isinstance(dim, int) or isinstance(dim, bool) or dim <= 0 for dim in shape)):
            raise ValueError(f"invalid shape for tensor {expected_name}")
        if tuple(shape) != tuple(expected_tensor.shape):
            raise ValueError(f"shape mismatch for tensor {expected_name}")
        if meta["offset"] != cursor:
            raise ValueError("tensor payload offsets must be contiguous and ordered")
        element_count = 1
        for dimension in shape:
            element_count *= dimension
            if element_count > config.max_weight_bytes // 4:
                raise ValueError("tensor shape exceeds configured weight budget")
        expected_bytes = element_count * 4
        if meta["nbytes"] != expected_bytes or cursor + expected_bytes > len(payload):
            raise ValueError(f"invalid byte length for tensor {expected_name}")
        tensor = torch.frombuffer(
            bytearray(payload[cursor:cursor + expected_bytes]), dtype=torch.float32
        ).clone().reshape(shape)
        if not torch.isfinite(tensor).all().item():
            raise ValueError(f"tensor {expected_name} contains non-finite values")
        loaded_state[expected_name] = tensor
        cursor += expected_bytes
        total_parameters += element_count
    if cursor != len(payload):
        raise ValueError("MANAMDL2 payload contains trailing bytes")
    if total_parameters != header["parameter_count"]:
        raise ValueError("parameter_count does not match tensor table")
    if total_parameters != sum(value.numel() for value in expected_state.values()):
        raise ValueError("parameter count does not match model architecture")

    # The candidate is not exposed until every header, tensor, size and checksum
    # has been validated. A caller can keep its previous model if this fails.
    candidate.load_state_dict(loaded_state, strict=True)
    return candidate
