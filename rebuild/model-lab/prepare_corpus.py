#!/usr/bin/env python3
"""Build a deterministic, provenance-checked MANA training corpus from JSONL."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import tempfile
import unicodedata
from datetime import datetime
from pathlib import Path
from typing import Any

MAX_RECORD_BYTES = 64 * 1024
MAX_RECORDS_FILE_BYTES = 64 * 1024 * 1024
MAX_MANIFEST_BYTES = 4 * 1024 * 1024
MAX_CORPUS_BYTES = 32 * 1024 * 1024
REQUIRED_SOURCE_FIELDS = ("source_id", "origin", "license", "license_url", "collected_at", "source_file", "sha256")
SECRET_PATTERNS = (
    re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"),
    re.compile(r"\bAKIA[0-9A-Z]{16}\b"),
    re.compile(r"\bgh[pousr]_[A-Za-z0-9]{20,}\b"),
    re.compile(r"\bsk-[A-Za-z0-9_-]{20,}\b"),
    re.compile(r"(?i)\b(?:api[_-]?key|access[_-]?token|refresh[_-]?token|password|passwd|client[_-]?secret)\s*[:=]\s*[^\s,;]+"),
    re.compile(r"(?i)\bBearer\s+[A-Za-z0-9._~+/-]+=*"),
)


class DatasetError(ValueError):
    """Raised when source provenance or record consent is invalid."""


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _load_json(path: Path) -> Any:
    try:
        if path.stat().st_size > MAX_MANIFEST_BYTES:
            raise DatasetError(f"manifest exceeds {MAX_MANIFEST_BYTES} bytes: {path}")
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        raise DatasetError(f"cannot read valid UTF-8 JSON from {path}: {exc}") from exc


def load_sources(path: Path) -> dict[str, dict[str, Any]]:
    payload = _load_json(path)
    items = payload.get("sources") if isinstance(payload, dict) else None
    if not isinstance(items, list) or not items:
        raise DatasetError("source manifest must contain a non-empty 'sources' array")
    result: dict[str, dict[str, Any]] = {}
    for item in items:
        if not isinstance(item, dict):
            raise DatasetError("each source manifest entry must be an object")
        for field in REQUIRED_SOURCE_FIELDS:
            if not isinstance(item.get(field), str) or not item[field].strip():
                raise DatasetError(f"source is missing required field: {field}")
        source_id = item["source_id"]
        if source_id in result:
            raise DatasetError(f"duplicate source_id: {source_id}")
        uses = item.get("allowed_uses")
        if not isinstance(uses, list) or not all(isinstance(v, str) for v in uses):
            raise DatasetError(f"allowed_uses must be a string array for source: {source_id}")
        if "model_training" not in uses:
            raise DatasetError(f"source does not explicitly permit model_training: {source_id}")
        try:
            datetime.fromisoformat(item["collected_at"].replace("Z", "+00:00"))
        except ValueError as exc:
            raise DatasetError(f"invalid collected_at for source: {source_id}") from exc
        expected_hash = item["sha256"]
        if not re.fullmatch(r"[0-9a-fA-F]{64}", expected_hash):
            raise DatasetError(f"invalid source sha256 for: {source_id}")
        source_path = (path.parent / item["source_file"]).resolve()
        try:
            digest = hashlib.sha256()
            with source_path.open("rb") as source_stream:
                for chunk in iter(lambda: source_stream.read(1024 * 1024), b""):
                    digest.update(chunk)
            actual_hash = digest.hexdigest()
        except OSError as exc:
            raise DatasetError(f"cannot read source_file for {source_id}: {exc}") from exc
        if actual_hash.lower() != expected_hash.lower():
            raise DatasetError(f"source sha256 mismatch: {source_id}")
        result[source_id] = item
    return result


def normalize_text(value: str) -> str:
    value = unicodedata.normalize("NFC", value)
    value = value.replace("\r\n", "\n").replace("\r", "\n")
    lines = [" ".join(line.split()) for line in value.split("\n")]
    return "\n".join(line for line in lines if line).strip()


def build_corpus(records_path: Path, sources_path: Path) -> tuple[bytes, dict[str, Any]]:
    sources = load_sources(sources_path)
    seen_ids: set[str] = set()
    seen_text: set[str] = set()
    accepted: list[str] = []
    accepted_ids: list[str] = []
    excluded_no_consent = 0
    excluded_secret_like = 0
    duplicates = 0
    source_counts: dict[str, int] = {}
    try:
        if records_path.stat().st_size > MAX_RECORDS_FILE_BYTES:
            raise DatasetError(f"records file exceeds {MAX_RECORDS_FILE_BYTES} bytes")
        raw_lines = records_path.read_bytes().splitlines()
    except OSError as exc:
        raise DatasetError(f"cannot read records file: {exc}") from exc

    for line_number, raw in enumerate(raw_lines, 1):
        if not raw.strip():
            continue
        if len(raw) > MAX_RECORD_BYTES:
            raise DatasetError(f"record at line {line_number} exceeds {MAX_RECORD_BYTES} bytes")
        try:
            record = json.loads(raw.decode("utf-8"))
        except (UnicodeError, json.JSONDecodeError) as exc:
            raise DatasetError(f"invalid UTF-8 JSON record at line {line_number}") from exc
        if not isinstance(record, dict):
            raise DatasetError(f"record at line {line_number} must be an object")
        record_id, source_id, text = record.get("record_id"), record.get("source_id"), record.get("text")
        if not isinstance(record_id, str) or not record_id.strip():
            raise DatasetError(f"record at line {line_number} has no record_id")
        if record_id in seen_ids:
            raise DatasetError(f"duplicate record_id: {record_id}")
        seen_ids.add(record_id)
        if not isinstance(source_id, str) or source_id not in sources:
            raise DatasetError(f"record {record_id} references an unknown source")
        if not isinstance(text, str):
            raise DatasetError(f"record {record_id} text must be a string")
        personal = record.get("personal", True)
        consent = record.get("training_consent", False)
        if not isinstance(personal, bool) or not isinstance(consent, bool):
            raise DatasetError(f"record {record_id} consent flags must be booleans")
        if personal and not consent:
            excluded_no_consent += 1
            continue
        normalized = normalize_text(text)
        if not normalized:
            continue
        if any(pattern.search(normalized) for pattern in SECRET_PATTERNS):
            excluded_secret_like += 1
            continue
        encoded = normalized.encode("utf-8")
        if len(encoded) > MAX_RECORD_BYTES:
            raise DatasetError(f"normalized record {record_id} exceeds {MAX_RECORD_BYTES} bytes")
        digest = _sha256(encoded)
        if digest in seen_text:
            duplicates += 1
            continue
        seen_text.add(digest)
        accepted.append(normalized)
        accepted_ids.append(record_id)
        source_counts[source_id] = source_counts.get(source_id, 0) + 1

    corpus = ("\n".join(accepted) + ("\n" if accepted else "")).encode("utf-8")
    if len(corpus) > MAX_CORPUS_BYTES:
        raise DatasetError(f"corpus exceeds {MAX_CORPUS_BYTES} bytes")
    manifest = {
        "format": "MANA-CORPUS-1",
        "record_count": len(accepted),
        "excluded_personal_without_consent": excluded_no_consent,
        "excluded_secret_like": excluded_secret_like,
        "duplicate_count": duplicates,
        "source_record_counts": dict(sorted(source_counts.items())),
        "verified_source_sha256": {key: sources[key]["sha256"].lower() for key in sorted(sources)},
        "included_record_ids": accepted_ids,
        "corpus_bytes": len(corpus),
        "corpus_sha256": _sha256(corpus),
        "sources_manifest_sha256": _sha256(sources_path.read_bytes()),
        "records_file_sha256": _sha256(records_path.read_bytes()),
    }
    return corpus, manifest


def atomic_write(path: Path, data: bytes, force: bool) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and not force:
        raise DatasetError(f"refusing to overwrite existing file: {path} (use --force)")
    fd, temporary = tempfile.mkstemp(prefix=f".{path.name}.", dir=path.parent)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    except Exception:
        try:
            os.unlink(temporary)
        except OSError:
            pass
        raise


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--records", required=True, type=Path, help="JSONL records with record_id, source_id and text")
    parser.add_argument("--sources", required=True, type=Path, help="JSON source provenance manifest")
    parser.add_argument("--out", required=True, type=Path, help="output UTF-8 corpus")
    parser.add_argument("--report", required=True, type=Path, help="output JSON audit report")
    parser.add_argument("--force", action="store_true", help="allow replacing output files")
    args = parser.parse_args()
    output_paths = {args.out.resolve(), args.report.resolve()}
    input_paths = {args.records.resolve(), args.sources.resolve()}
    if len(output_paths) != 2:
        parser.error("--out and --report must be different files")
    if output_paths & input_paths:
        parser.error("output files must not overwrite records or source manifest")
    if not args.force:
        existing = [str(path) for path in (args.out, args.report) if path.exists()]
        if existing:
            parser.error("refusing to overwrite existing output(s): " + ", ".join(existing) + " (use --force)")
    try:
        corpus, report = build_corpus(args.records, args.sources)
        report_bytes = (json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True) + "\n").encode("utf-8")
        atomic_write(args.out, corpus, args.force)
        atomic_write(args.report, report_bytes, args.force)
    except DatasetError as exc:
        parser.error(str(exc))
    print(f"records={report['record_count']} excluded_no_consent={report['excluded_personal_without_consent']} excluded_secret_like={report['excluded_secret_like']} duplicates={report['duplicate_count']}")
    print(f"corpus_bytes={report['corpus_bytes']} sha256={report['corpus_sha256']}")


if __name__ == "__main__":
    main()
