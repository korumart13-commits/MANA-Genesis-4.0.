"""Deterministic MANA v2 BPE tokenizer with lossless UTF-8 byte fallback.

Reserved IDs: PAD=0, BOS=1, EOS=2, UNK=3; raw bytes: 4..259.
Learned merge tokens start at ID 260. No external tokenizer or vocabulary.
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Iterable

FORMAT = "MANA-BPE-TOKENIZER-1"
PAD, BOS, EOS, UNK = 0, 1, 2, 3
BYTE_OFFSET = 4
BASE_VOCAB_SIZE = 260


class ManaBPETokenizer:
    def __init__(self, merges: Iterable[tuple[int, int]] = ()):
        self.merges = [(int(left), int(right)) for left, right in merges]
        self._tokens: list[bytes] = [b"", b"", b"", b""]
        self._tokens.extend(bytes([value]) for value in range(256))
        self._merge_rank: dict[tuple[int, int], int] = {}
        for rank, pair in enumerate(self.merges):
            left, right = pair
            if left < 4 or right < 4 or left >= len(self._tokens) or right >= len(self._tokens):
                raise ValueError(f"merge {rank} references a token that does not exist yet")
            if pair in self._merge_rank:
                raise ValueError(f"duplicate merge pair at rank {rank}")
            self._merge_rank[pair] = rank
            self._tokens.append(self._tokens[left] + self._tokens[right])

    @property
    def vocab_size(self) -> int:
        return len(self._tokens)

    @property
    def sha256(self) -> str:
        return hashlib.sha256(self.to_bytes()).hexdigest()

    @classmethod
    def train(cls, texts: Iterable[str], vocab_size: int = 8192,
              min_pair_frequency: int = 2) -> "ManaBPETokenizer":
        if vocab_size < BASE_VOCAB_SIZE:
            raise ValueError(f"vocab_size must be at least {BASE_VOCAB_SIZE}")
        if min_pair_frequency < 2:
            raise ValueError("min_pair_frequency must be at least 2")
        sequences: list[list[int]] = []
        for text in texts:
            if not isinstance(text, str):
                raise TypeError("training texts must be strings")
            for line in text.splitlines():
                if line:
                    sequences.append([BYTE_OFFSET + b for b in line.encode("utf-8")])
        merges: list[tuple[int, int]] = []
        next_id = BASE_VOCAB_SIZE
        while next_id < vocab_size:
            counts: dict[tuple[int, int], int] = {}
            for sequence in sequences:
                for pair in zip(sequence, sequence[1:]):
                    counts[pair] = counts.get(pair, 0) + 1
            if not counts:
                break
            best_pair, frequency = min(
                counts.items(), key=lambda item: (-item[1], item[0])
            )
            if frequency < min_pair_frequency:
                break
            left, right = best_pair
            merges.append(best_pair)
            for index, sequence in enumerate(sequences):
                merged: list[int] = []
                cursor = 0
                while cursor < len(sequence):
                    if (cursor + 1 < len(sequence)
                            and sequence[cursor] == left
                            and sequence[cursor + 1] == right):
                        merged.append(next_id)
                        cursor += 2
                    else:
                        merged.append(sequence[cursor])
                        cursor += 1
                sequences[index] = merged
            next_id += 1
        return cls(merges)

    def encode(self, text: str, add_bos: bool = False,
               add_eos: bool = False) -> list[int]:
        if not isinstance(text, str):
            raise TypeError("text must be a string")
        tokens = [BYTE_OFFSET + value for value in text.encode("utf-8")]
        # Merge ranks are applied in training order, which is deterministic.
        for rank, (left, right) in enumerate(self.merges):
            merged_id = BASE_VOCAB_SIZE + rank
            output: list[int] = []
            cursor = 0
            while cursor < len(tokens):
                if (cursor + 1 < len(tokens)
                        and tokens[cursor] == left
                        and tokens[cursor + 1] == right):
                    output.append(merged_id)
                    cursor += 2
                else:
                    output.append(tokens[cursor])
                    cursor += 1
            tokens = output
        if add_bos:
            tokens.insert(0, BOS)
        if add_eos:
            tokens.append(EOS)
        return tokens

    def decode(self, token_ids: Iterable[int], skip_special: bool = True) -> str:
        output = bytearray()
        for token_id in token_ids:
            if not isinstance(token_id, int) or isinstance(token_id, bool):
                raise TypeError("token IDs must be integers")
            if token_id < 0 or token_id >= self.vocab_size:
                raise ValueError(f"token ID {token_id} is outside vocabulary")
            if token_id < BYTE_OFFSET:
                if skip_special:
                    continue
                raise ValueError(f"special token {token_id} has no text representation")
            output.extend(self._tokens[token_id])
        return output.decode("utf-8", errors="strict")

    def to_dict(self) -> dict:
        return {
            "format": FORMAT,
            "base_vocab_size": BASE_VOCAB_SIZE,
            "vocab_size": self.vocab_size,
            "merges": [[left, right] for left, right in self.merges],
        }

    def to_bytes(self) -> bytes:
        return (json.dumps(self.to_dict(), ensure_ascii=False, sort_keys=True,
                           separators=(",", ":")) + "\n").encode("utf-8")

    def save(self, path: str | Path, force: bool = False) -> None:
        destination = Path(path)
        if destination.exists() and not force:
            raise FileExistsError(f"refusing to overwrite {destination}; pass force=True")
        destination.parent.mkdir(parents=True, exist_ok=True)
        temporary = destination.with_name("." + destination.name + ".tmp")
        try:
            with temporary.open("xb") as stream:
                stream.write(self.to_bytes())
                stream.flush()
            temporary.replace(destination)
        except Exception:
            temporary.unlink(missing_ok=True)
            raise

    @classmethod
    def from_bytes(cls, raw: bytes) -> "ManaBPETokenizer":
        try:
            data = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ValueError("invalid tokenizer JSON/UTF-8") from exc
        if not isinstance(data, dict) or set(data) != {
            "format", "base_vocab_size", "vocab_size", "merges"
        }:
            raise ValueError("tokenizer fields do not match schema")
        if data["format"] != FORMAT or data["base_vocab_size"] != BASE_VOCAB_SIZE:
            raise ValueError("unsupported tokenizer format")
        if not isinstance(data["merges"], list):
            raise ValueError("merges must be a list")
        merges: list[tuple[int, int]] = []
        for item in data["merges"]:
            if (not isinstance(item, list) or len(item) != 2
                    or any(not isinstance(value, int) or isinstance(value, bool)
                           for value in item)):
                raise ValueError("each merge must contain two integer token IDs")
            merges.append((item[0], item[1]))
        tokenizer = cls(merges)
        if data["vocab_size"] != tokenizer.vocab_size:
            raise ValueError("declared vocabulary size does not match merge table")
        return tokenizer

    @classmethod
    def load(cls, path: str | Path) -> "ManaBPETokenizer":
        raw = Path(path).read_bytes()
        if len(raw) > 16 * 1024 * 1024:
            raise ValueError("tokenizer file exceeds 16 MiB safety limit")
        return cls.from_bytes(raw)
