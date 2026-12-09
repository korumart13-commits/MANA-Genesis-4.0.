#!/usr/bin/env python3
"""Bundle a validated MANA v2 tokenizer and checkpoint into one installable file."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import struct
import tempfile
from pathlib import Path

from mana_bpe_tokenizer import ManaBPETokenizer
from mana_model_v2_checkpoint import (
    MAX_CHECKPOINT_BYTES, load_checkpoint,
)

MAGIC = b"MANAPKG2"
FORMAT = "MANAPKG2"
VERSION = 2
MAX_HEADER_BYTES = 64 * 1024
MAX_TOKENIZER_BYTES = 16 * 1024 * 1024
MAX_PACKAGE_BYTES = MAX_CHECKPOINT_BYTES + MAX_TOKENIZER_BYTES + MAX_HEADER_BYTES + 12
HEADER_KEYS = {
    "format", "version", "tokenizer_length", "checkpoint_length",
    "tokenizer_sha256", "checkpoint_sha256", "payload_sha256",
}


def _sha256(raw: bytes) -> str:
    return hashlib.sha256(raw).hexdigest()


def read_package(raw: bytes) -> tuple[bytes, bytes]:
    if len(raw) < 12 or len(raw) > MAX_PACKAGE_BYTES:
        raise ValueError("MANA package size is outside safety limits")
    if raw[:8] != MAGIC:
        raise ValueError("invalid MANAPKG2 magic")
    header_length = struct.unpack_from("<I", raw, 8)[0]
    if header_length < 2 or header_length > MAX_HEADER_BYTES:
        raise ValueError("MANAPKG2 header length is outside safety limits")
    payload_start = 12 + header_length
    if payload_start > len(raw):
        raise ValueError("truncated MANAPKG2 header")
    try:
        header = json.loads(raw[12:payload_start].decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError("invalid MANAPKG2 header JSON") from exc
    if not isinstance(header, dict) or set(header) != HEADER_KEYS:
        raise ValueError("MANAPKG2 header fields do not match schema")
    if header["format"] != FORMAT or header["version"] != VERSION:
        raise ValueError("unsupported MANAPKG2 version")
    tokenizer_length = header["tokenizer_length"]
    checkpoint_length = header["checkpoint_length"]
    if (not isinstance(tokenizer_length, int) or isinstance(tokenizer_length, bool)
            or not 1 <= tokenizer_length <= MAX_TOKENIZER_BYTES):
        raise ValueError("invalid tokenizer length")
    if (not isinstance(checkpoint_length, int) or isinstance(checkpoint_length, bool)
            or not 12 <= checkpoint_length <= MAX_CHECKPOINT_BYTES):
        raise ValueError("invalid checkpoint length")
    payload = raw[payload_start:]
    if len(payload) != tokenizer_length + checkpoint_length:
        raise ValueError("MANAPKG2 payload length mismatch or trailing bytes")
    tokenizer_bytes = payload[:tokenizer_length]
    checkpoint_bytes = payload[tokenizer_length:]
    for key, value in (
        ("tokenizer_sha256", tokenizer_bytes),
        ("checkpoint_sha256", checkpoint_bytes),
        ("payload_sha256", payload),
    ):
        expected = header[key]
        if not isinstance(expected, str) or len(expected) != 64 or _sha256(value) != expected:
            raise ValueError(f"MANAPKG2 {key} mismatch")
    tokenizer = ManaBPETokenizer.from_bytes(tokenizer_bytes)
    if tokenizer.sha256 != header["tokenizer_sha256"]:
        raise ValueError("MANAPKG2 tokenizer hash mismatch")
    # Full model checkpoint validation also verifies its tokenizer binding.
    with tempfile.TemporaryDirectory(prefix="mana-package-check-") as directory:
        checkpoint_path = Path(directory) / "candidate.manamdl2"
        checkpoint_path.write_bytes(checkpoint_bytes)
        load_checkpoint(checkpoint_path, expected_tokenizer_sha256=tokenizer.sha256)
    return tokenizer_bytes, checkpoint_bytes


def create_package(tokenizer_path: Path, checkpoint_path: Path,
                   output_path: Path, force: bool = False) -> dict:
    input_paths = {tokenizer_path.resolve(), checkpoint_path.resolve()}
    if len(input_paths) != 2 or output_path.resolve() in input_paths:
        raise ValueError("tokenizer, checkpoint and output paths must be different")
    tokenizer_bytes = tokenizer_path.read_bytes()
    checkpoint_bytes = checkpoint_path.read_bytes()
    if len(tokenizer_bytes) > MAX_TOKENIZER_BYTES:
        raise ValueError("tokenizer exceeds 16 MiB safety limit")
    if len(checkpoint_bytes) > MAX_CHECKPOINT_BYTES:
        raise ValueError("checkpoint exceeds safety limit")
    tokenizer = ManaBPETokenizer.from_bytes(tokenizer_bytes)
    load_checkpoint(checkpoint_path, expected_tokenizer_sha256=tokenizer.sha256)
    payload = tokenizer_bytes + checkpoint_bytes
    header = {
        "format": FORMAT,
        "version": VERSION,
        "tokenizer_length": len(tokenizer_bytes),
        "checkpoint_length": len(checkpoint_bytes),
        "tokenizer_sha256": _sha256(tokenizer_bytes),
        "checkpoint_sha256": _sha256(checkpoint_bytes),
        "payload_sha256": _sha256(payload),
    }
    encoded = (json.dumps(header, sort_keys=True, separators=(",", ":")) + "\n").encode()
    if len(encoded) > MAX_HEADER_BYTES:
        raise ValueError("MANAPKG2 header exceeds safety limit")
    package = MAGIC + struct.pack("<I", len(encoded)) + encoded + payload
    if len(package) > MAX_PACKAGE_BYTES:
        raise ValueError("MANA package exceeds safety limit")
    read_package(package)  # Verify the exact bytes that will be written.
    output_path.parent.mkdir(parents=True, exist_ok=True)
    if output_path.exists() and not force:
        raise FileExistsError(f"refusing to overwrite {output_path}")
    fd, temporary = tempfile.mkstemp(prefix=f".{output_path.name}.", dir=output_path.parent)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(package)
            stream.flush()
            os.fsync(stream.fileno())
        if output_path.exists() and not force:
            raise FileExistsError(f"refusing to overwrite {output_path}")
        os.replace(temporary, output_path)
    except Exception:
        try:
            os.unlink(temporary)
        except OSError:
            pass
        raise
    return {
        "format": FORMAT,
        "package_bytes": len(package),
        "tokenizer_sha256": tokenizer.sha256,
        "checkpoint_sha256": _sha256(checkpoint_bytes),
        "package_sha256": _sha256(package),
        "status": "VALIDATED_INSTALL_PACKAGE_NOT_MODEL_QUALITY_CERTIFIED",
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tokenizer", required=True, type=Path)
    parser.add_argument("--checkpoint", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    paths = {args.tokenizer.resolve(), args.checkpoint.resolve()}
    if len(paths) != 2 or args.out.resolve() in paths:
        parser.error("tokenizer, checkpoint and output paths must be different")
    print(json.dumps(create_package(
        args.tokenizer, args.checkpoint, args.out, force=args.force
    ), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
