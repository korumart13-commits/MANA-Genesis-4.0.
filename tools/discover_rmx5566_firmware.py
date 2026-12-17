#!/usr/bin/env python3
"""Read-only discovery of exact RMX5566 firmware metadata and public source leads.

This tool does not download firmware, extract proprietary blobs, unlock, root or flash a phone.
Pre-signed OTA URLs are deliberately stripped from the report.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
from datetime import datetime, timezone
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urlsplit
from urllib.request import Request, urlopen

MODEL = "RMX5566"
DEVICE = "RE645F"
PRODUCT = "RMX5566RU"
CURRENT_DISPLAY = "RMX5566_16.0.5.1310(EX01)"
CURRENT_OTA = "RMX5566_11.F.03_2030_202610170441"
RUI_MAJOR = "7"
NV_ID = "00110111"
REGION = "EU"
CATALOG = "https://roms.danielspringer.at/api/ota.php?" + urlencode({"model": MODEL, "latest": "1"})
GITHUB_API = "https://api.github.com"


def get_json(url: str, *, github: bool = False):
    headers = {"User-Agent": "MANA-RMX5566-ReadOnly-Discovery/1.0", "Accept": "application/vnd.github+json" if github else "application/json"}
    token = os.environ.get("GITHUB_TOKEN")
    if github and token:
        headers["Authorization"] = "Bearer " + token
    req = Request(url, headers=headers)
    try:
        with urlopen(req, timeout=20) as response:
            body = response.read(4 * 1024 * 1024 + 1)
            if len(body) > 4 * 1024 * 1024:
                raise ValueError("response exceeded 4 MiB safety limit")
            return {"http_status": response.status, "data": json.loads(body.decode("utf-8"))}
    except HTTPError as exc:
        detail = exc.read(512).decode("utf-8", "replace")
        return {"http_status": exc.code, "error": detail[:300]}
    except (URLError, TimeoutError, ValueError, json.JSONDecodeError) as exc:
        return {"error": f"{type(exc).__name__}: {exc}"}


def safe_url(value: str) -> dict:
    if not value:
        return {"present": False}
    parsed = urlsplit(value)
    return {"present": True, "scheme": parsed.scheme, "host": parsed.hostname, "path": parsed.path, "query_redacted": bool(parsed.query)}


def query_catalog() -> dict:
    result = get_json(CATALOG)
    if "data" not in result:
        return {"status": "unavailable", **result}
    data = result["data"]
    releases = data.get("releases", []) if isinstance(data, dict) else []
    selected = []
    for item in releases:
        if not isinstance(item, dict) or str(item.get("model", "")).upper() != MODEL:
            continue
        selected.append({
            "model": item.get("model"),
            "device": item.get("device"),
            "region": item.get("region"),
            "display_version": item.get("version"),
            "ota_version": item.get("ota_version"),
            "security_patch": item.get("security_patch"),
            "size_bytes": item.get("size"),
            "md5": item.get("md5"),
            "is_latest": item.get("is_latest"),
            "source": safe_url(str(item.get("source_url", ""))),
        })
    selected.sort(key=lambda x: (x.get("region") == REGION, x.get("display_version") or ""), reverse=True)
    return {
        "status": "ok",
        "http_status": result.get("http_status"),
        "catalog_count": data.get("count") if isinstance(data, dict) else None,
        "exact_model_releases": selected,
        "note": "Catalog metadata only. A source URL is a short-lived gate; no package was downloaded or validated.",
    }


def search_github(query: str) -> dict:
    url = GITHUB_API + "/search/repositories?" + urlencode({"q": query, "per_page": "30", "sort": "updated"})
    result = get_json(url, github=True)
    if "data" not in result:
        return {"query": query, "status": "unavailable", **result}
    data = result["data"]
    repos = []
    for item in data.get("items", []):
        repos.append({
            "full_name": item.get("full_name"),
            "description": item.get("description"),
            "html_url": item.get("html_url"),
            "default_branch": item.get("default_branch"),
            "pushed_at": item.get("pushed_at"),
            "stars": item.get("stargazers_count"),
        })
    return {"query": query, "status": "ok", "total_count": data.get("total_count"), "repositories": repos}


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", default="firmware-discovery-report.json")
    args = parser.parse_args()
    report = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "target": {
            "marketing_model": "realme C85 4G",
            "model": MODEL,
            "product": PRODUCT,
            "device": DEVICE,
            "board": "bengal",
            "soc": "Qualcomm SM6225 / Snapdragon 685",
            "android": "16 / API 36",
            "display_build": CURRENT_DISPLAY,
            "current_ota_version": CURRENT_OTA,
            "realme_ui_major": RUI_MAJOR,
            "nv_id": NV_ID,
            "first_region_to_check": REGION,
            "runtime_kernel": "5.15.197-android13-8-o-01074-gdfa4acfa411e",
        },
        "firmware_catalog": query_catalog(),
        "public_kernel_and_device_tree_search": [
            search_github('"RMX5566"'),
            search_github('"RE645F"'),
            search_github('org:realme-kernel-opensource RMX5566'),
            search_github('org:realme-kernel-opensource "SM6225"'),
        ],
        "safety": {
            "firmware_downloaded": False,
            "proprietary_blobs_extracted": False,
            "device_modified": False,
            "signed_urls_in_report": False,
            "warning": "Repository search hits and firmware catalog entries are leads only. Do not use another model's kernel, device tree or vendor blobs as a substitute.",
        },
    }
    with open(args.output, "w", encoding="utf-8") as handle:
        json.dump(report, handle, ensure_ascii=False, indent=2)
        handle.write("\n")
    print(json.dumps({
        "output": args.output,
        "catalog_status": report["firmware_catalog"].get("status"),
        "catalog_release_count": len(report["firmware_catalog"].get("exact_model_releases", [])),
        "repository_searches": [
            {
                "query": x["query"],
                "status": x["status"],
                "total_count": x.get("total_count"),
                "repositories": [
                    {"full_name": item.get("full_name"), "description": item.get("description"), "html_url": item.get("html_url"), "pushed_at": item.get("pushed_at")}
                    for item in x.get("repositories", [])[:5]
                ],
            }
            for x in report["public_kernel_and_device_tree_search"]
        ],
        "no_download_or_flash": True,
    }, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
