#!/usr/bin/env python3
"""Build a signed Android OTA from verified target-files inputs; never flash a device."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import zipfile
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Dict, Iterable, List, Optional, Sequence, Tuple


class OtaBuildError(RuntimeError):
    pass


@dataclass
class TargetFilesInfo:
    product_name: str
    device_names: List[str]
    build_fingerprints: List[str]
    misc_info: Dict[str, str]
    images: List[str]
    ab_update: bool
    dynamic_partitions: bool
    avb_enabled: bool


def parse_properties(data: bytes) -> Dict[str, str]:
    values: Dict[str, str] = {}
    for raw in data.decode("utf-8", errors="replace").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values


def parse_misc_info(data: bytes) -> Dict[str, str]:
    result: Dict[str, str] = {}
    for raw in data.decode("utf-8", errors="replace").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        result[key.strip()] = value.strip()
    return result


def _truthy(value: Optional[str]) -> bool:
    return (value or "").strip().lower() in {"1", "true", "yes", "on"}


def inspect_target_files(
    target_files: Path,
    expected_product: str,
    expected_device: str,
    expected_fingerprint: str,
    required_images: Sequence[str],
) -> TargetFilesInfo:
    if not target_files.is_file():
        raise OtaBuildError(f"target-files archive not found: {target_files}")

    try:
        with zipfile.ZipFile(target_files, "r") as archive:
            corrupt = archive.testzip()
            if corrupt:
                raise OtaBuildError(f"target-files archive has a corrupt entry: {corrupt}")
            names = set(archive.namelist())
            misc_name = "META/misc_info.txt"
            if misc_name not in names:
                raise OtaBuildError(f"target-files archive is missing {misc_name}")
            misc = parse_misc_info(archive.read(misc_name))

            product_name = misc.get("product_name", "")
            if not product_name:
                raise OtaBuildError("META/misc_info.txt does not declare product_name")
            if product_name != expected_product:
                raise OtaBuildError(
                    f"product mismatch: archive={product_name!r}, expected={expected_product!r}"
                )

            all_properties: Dict[str, str] = {}
            property_paths = [
                "SYSTEM/build.prop",
                "SYSTEM/system/build.prop",
                "PRODUCT/build.prop",
                "VENDOR/build.prop",
                "ODM/build.prop",
                "SYSTEM_EXT/build.prop",
            ]
            for name in property_paths:
                if name in names:
                    all_properties.update(parse_properties(archive.read(name)))

            # Retain all distinct device values from every available build.prop.
            device_names = set()
            fingerprints = set()
            for name in property_paths:
                if name not in names:
                    continue
                props = parse_properties(archive.read(name))
                for key in ("ro.product.device", "ro.product.vendor.device", "ro.product.product.device"):
                    if props.get(key):
                        device_names.add(props[key])
                if props.get("ro.build.fingerprint"):
                    fingerprints.add(props["ro.build.fingerprint"])

            # Some target-files variants store the product identity outside build.prop.
            if not device_names and misc.get("product_name"):
                device_names.add(misc["product_name"])

            if expected_device not in device_names:
                raise OtaBuildError(
                    "device mismatch: archive declares "
                    + (", ".join(sorted(device_names)) or "no device identity")
                    + f"; expected {expected_device!r}"
                )
            if expected_fingerprint not in fingerprints:
                raise OtaBuildError(
                    "build fingerprint mismatch: archive declares "
                    + (", ".join(sorted(fingerprints)) or "no ro.build.fingerprint")
                    + "; expected exact fingerprint " + repr(expected_fingerprint)
                )

            images = sorted(
                name.removeprefix("IMAGES/")
                for name in names
                if name.startswith("IMAGES/") and not name.endswith("/")
            )
            missing_images = [image for image in required_images if f"IMAGES/{image}" not in names]
            if missing_images:
                raise OtaBuildError(
                    "required target images are missing: " + ", ".join(missing_images)
                )

            ab_update = _truthy(misc.get("ab_update"))
            dynamic_partitions = _truthy(misc.get("use_dynamic_partitions"))
            avb_enabled = _truthy(misc.get("avb_enable"))

            if ab_update and "META/ab_partitions.txt" not in names:
                raise OtaBuildError("A/B build is missing META/ab_partitions.txt")
            if avb_enabled and "IMAGES/vbmeta.img" not in names:
                raise OtaBuildError("AVB is enabled but IMAGES/vbmeta.img is missing")

            return TargetFilesInfo(
                product_name=product_name,
                device_names=sorted(device_names),
                build_fingerprints=sorted(fingerprints),
                misc_info=misc,
                images=images,
                ab_update=ab_update,
                dynamic_partitions=dynamic_partitions,
                avb_enabled=avb_enabled,
            )
    except zipfile.BadZipFile as error:
        raise OtaBuildError(f"target-files input is not a valid ZIP: {error}") from error


def _run(
    command: Sequence[str],
    *,
    input_data: Optional[bytes] = None,
    timeout_seconds: int = 3600,
) -> subprocess.CompletedProcess:
    try:
        result = subprocess.run(
            list(command),
            input=input_data,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            check=False,
            timeout=timeout_seconds,
        )
    except (OSError, subprocess.TimeoutExpired) as error:
        raise OtaBuildError(f"could not run {command[0]}: {error}") from error
    if result.returncode != 0:
        details = result.stderr.decode("utf-8", errors="replace")[-4000:]
        raise OtaBuildError(f"command failed ({result.returncode}): {' '.join(command)}\n{details}")
    return result


def verify_signing_pair(package_key: Path, package_cert: Path, repository_root: Path) -> str:
    if not package_key.is_file() or not package_cert.is_file():
        raise OtaBuildError("release key pair is incomplete")

    key_resolved = package_key.resolve(strict=True)
    root_resolved = repository_root.resolve(strict=True)
    if key_resolved == root_resolved or root_resolved in key_resolved.parents:
        raise OtaBuildError("private release keys must be stored outside the Git working tree")

    key_mode = stat.S_IMODE(package_key.stat().st_mode)
    if key_mode & 0o077:
        raise OtaBuildError(
            f"private key permissions are too broad ({oct(key_mode)}); set mode 600"
        )

    key_public = _run([
        "openssl", "pkey", "-inform", "DER", "-in", str(package_key),
        "-pubout", "-outform", "DER"
    ]).stdout
    cert_public_pem = _run([
        "openssl", "x509", "-in", str(package_cert), "-pubkey", "-noout"
    ]).stdout
    cert_public = _run([
        "openssl", "pkey", "-pubin", "-outform", "DER"
    ], input_data=cert_public_pem).stdout
    if key_public != cert_public:
        raise OtaBuildError(f"private key does not match certificate: {package_key.name}")

    _run(["openssl", "x509", "-in", str(package_cert), "-checkend", "0", "-noout"])
    fingerprint = _run([
        "openssl", "x509", "-in", str(package_cert), "-noout", "-fingerprint", "-sha256"
    ]).stdout.decode("ascii", errors="replace").strip()
    return fingerprint


def verify_release_keys(keys_dir: Path, repository_root: Path) -> Dict[str, Dict[str, str]]:
    required = ("releasekey", "platform", "shared", "media", "networkstack")
    if not keys_dir.is_dir():
        raise OtaBuildError(f"release key directory not found: {keys_dir}")
    result: Dict[str, Dict[str, str]] = {}
    for name in required:
        key = keys_dir / f"{name}.pk8"
        cert = keys_dir / f"{name}.x509.pem"
        fingerprint = verify_signing_pair(key, cert, repository_root)
        result[name] = {
            "private_key": str(key.resolve()),
            "private_key_permissions": oct(stat.S_IMODE(key.stat().st_mode)),
            "certificate": str(cert.resolve()),
            "certificate_sha256_fingerprint": fingerprint,
            "key_pair_match": "VERIFIED",
        }
    return result

def find_ota_tool(aosp_dir: Path) -> List[str]:
    tool = aosp_dir / "build/make/tools/releasetools/ota_from_target_files"
    if not tool.is_file():
        raise OtaBuildError(f"ota_from_target_files was not found: {tool}")
    if os.access(tool, os.X_OK):
        return [str(tool)]
    return [sys.executable, str(tool)]


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def inspect_ota_output(path: Path) -> Dict[str, object]:
    if not path.is_file() or path.stat().st_size == 0:
        raise OtaBuildError("ota_from_target_files completed without producing a non-empty package")
    try:
        with zipfile.ZipFile(path, "r") as archive:
            corrupt = archive.testzip()
            if corrupt:
                raise OtaBuildError(f"OTA archive has a corrupt entry: {corrupt}")
            names = set(archive.namelist())
            metadata_path = "META-INF/com/android/metadata"
            cert_path = "META-INF/com/android/otacert"
            missing = [item for item in (metadata_path, cert_path) if item not in names]
            if missing:
                raise OtaBuildError("OTA package is missing expected metadata/signing entries: " + ", ".join(missing))
            metadata = archive.read(metadata_path).decode("utf-8", errors="replace")
            return {
                "metadata": metadata,
                "entries": len(names),
                "has_otacert": True,
                "zip_integrity": "VERIFIED",
            }
    except zipfile.BadZipFile as error:
        raise OtaBuildError(f"generated OTA is not a valid ZIP: {error}") from error


def write_report(report_path: Path, report: Dict[str, object]) -> Path:
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return report_path


def find_release_tool(aosp_dir: Path, name: str) -> List[str]:
    tool = aosp_dir / "build/make/tools/releasetools" / name
    if not tool.is_file():
        raise OtaBuildError(f"{name} was not found: {tool}")
    if os.access(tool, os.X_OK):
        return [str(tool)]
    return [sys.executable, str(tool)]


def build(args: argparse.Namespace) -> Dict[str, object]:
    repository_root = Path(__file__).resolve().parents[2]
    aosp_dir = Path(args.aosp_dir).expanduser().resolve(strict=True)
    target_files = Path(args.target_files).expanduser().resolve(strict=True)
    release_keys_dir = Path(args.release_keys_dir).expanduser().resolve(strict=True)
    output_dir = Path(args.output_dir).expanduser().resolve()
    output_dir.mkdir(parents=True, exist_ok=True)

    info = inspect_target_files(
        target_files,
        expected_product=args.expected_product,
        expected_device=args.expected_device,
        expected_fingerprint=args.expected_fingerprint,
        required_images=args.required_images,
    )
    release_keys = verify_release_keys(release_keys_dir, repository_root)

    report: Dict[str, object] = {
        "schema": "mana.signed-ota-build.v1",
        "generated_utc": datetime.now(timezone.utc).isoformat(),
        "status": "PREFLIGHT_VERIFIED",
        "target": {
            "product": info.product_name,
            "device": args.expected_device,
            "build_fingerprint": args.expected_fingerprint,
        },
        "target_files": {
            "path": str(target_files),
            "bytes": target_files.stat().st_size,
            "sha256": sha256_file(target_files),
            "images": info.images,
            "ab_update": info.ab_update,
            "dynamic_partitions": info.dynamic_partitions,
            "avb_enabled": info.avb_enabled,
        },
        "signing": {
            "release_keys": release_keys,
            "application_and_platform_keys_replaced": False,
            "ota_package_key": "releasekey",
            "device_trust_acceptance": "UNVERIFIED",
        },
        "installation": {
            "device_modified": False,
            "flashing_started": False,
            "bootloader_changed": False,
            "verified_boot_bypassed": False,
        },
    }

    output = Path(args.output) if args.output else output_dir / (
        "MANA-OTA-" + re.sub(r"[^A-Za-z0-9._-]", "_", args.expected_device) + ".zip"
    )
    output = output.expanduser().resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.exists():
        raise OtaBuildError(f"refusing to overwrite an existing OTA artifact: {output}")

    if args.dry_run:
        report["status"] = "DRY_RUN_PREFLIGHT_ONLY"
        report["ota_output"] = str(output)
        report_path = write_report(output_dir / "mana-ota-preflight.json", report)
        report["report_path"] = str(report_path)
        return report

    sign_tool = find_release_tool(aosp_dir, "sign_target_files_apks")
    ota_tool = find_release_tool(aosp_dir, "ota_from_target_files")
    with tempfile.TemporaryDirectory(prefix="mana-signed-target-files-", dir=output_dir) as temp_dir:
        signed_target_files = Path(temp_dir) / "signed-target_files.zip"
        sign_command = sign_tool + [
            "-o",
            "--default_key_mappings",
            str(release_keys_dir),
            str(target_files),
            str(signed_target_files),
        ]
        _run(sign_command)
        if not signed_target_files.is_file() or signed_target_files.stat().st_size == 0:
            raise OtaBuildError("sign_target_files_apks did not produce signed target-files")

        ota_command = ota_tool + [
            "-k", str(release_keys_dir / "releasekey.pk8"),
            str(signed_target_files),
            str(output),
        ]
        _run(ota_command)

    ota_info = inspect_ota_output(output)
    report["status"] = "OTA_BUILT_SIGNATURE_ENTRY_PRESENT"
    report["signing"]["application_and_platform_keys_replaced"] = True
    report["ota_output"] = {
        "path": str(output),
        "bytes": output.stat().st_size,
        "sha256": sha256_file(output),
        **ota_info,
    }
    report["signing"]["device_trust_acceptance"] = "UNVERIFIED"
    report_path = write_report(output.with_suffix(output.suffix + ".report.json"), report)
    report["report_path"] = str(report_path)
    return report

def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Build a signed Android OTA from a matching AOSP target-files.zip. Does not flash devices."
    )
    parser.add_argument("--aosp-dir", required=True, help="Synced Android source tree containing build/make/releasetools")
    parser.add_argument("--target-files", required=True, help="target-files.zip produced by the exact target build")
    parser.add_argument(
        "--release-keys-dir",
        required=True,
        help="Directory holding releasekey/platform/shared/media/networkstack .pk8 and .x509.pem pairs, outside Git"
    )
    parser.add_argument("--expected-product", required=True, help="Exact product_name from target-files META/misc_info.txt")
    parser.add_argument("--expected-device", required=True, help="Exact ro.product.device identity expected in target-files")
    parser.add_argument("--expected-fingerprint", required=True, help="Exact ro.build.fingerprint expected in target-files")
    parser.add_argument("--required-images", default="boot.img,vbmeta.img", help="Comma-separated required entries under IMAGES/")
    parser.add_argument("--output-dir", default="out/ota", help="Directory for OTA and audit report")
    parser.add_argument("--output", help="Optional explicit output ZIP path; existing files are never overwritten")
    parser.add_argument("--dry-run", action="store_true", help="Validate inputs and key pair without creating an OTA")
    args = parser.parse_args(argv)
    args.required_images = [item.strip() for item in args.required_images.split(",") if item.strip()]
    return args


def main(argv: Optional[Sequence[str]] = None) -> int:
    try:
        args = parse_args(argv)
        report = build(args)
        print(json.dumps(report, ensure_ascii=False, indent=2))
        return 0
    except OtaBuildError as error:
        print(f"BLOCKED: {error}", file=sys.stderr)
        return 2
    except Exception as error:  # final diagnostic boundary for command-line use
        print(f"ERROR: {type(error).__name__}: {error}", file=sys.stderr)
        return 3


if __name__ == "__main__":
    raise SystemExit(main())
