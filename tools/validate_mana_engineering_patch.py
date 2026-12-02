#!/usr/bin/env python3
"""Fail-closed validator for MANA's owner-reviewed source patch input."""
from __future__ import annotations
import re
import sys
from pathlib import PurePosixPath

MAX_CHARS = 60_000
MAX_FILES = 12
ROOTS = (
    "engine/mana-brain/src/main/",
    "engine/mana-brain/src/test/",
    "os/core/src/main/",
    "os/core/src/test/",
    "launcher/app/src/main/",
    "launcher/app/src/test/",
    "system/mana/services/",
    "docs/",
)
EXTENSIONS = {".kt", ".java", ".xml", ".md", ".txt", ".json"}
BLOCKED_SEGMENTS = {".git", "build", "out", "vendor", "keys", "secrets", "credentials"}

def fail(message: str) -> None:
    raise SystemExit("MANA PATCH REJECTED: " + message)

def safe_path(raw: str) -> str:
    if not raw or raw.startswith(("/", "\\")) or "\\" in raw:
        fail("paths must be non-empty relative POSIX paths")
    parts = raw.split("/")
    if any(part in ("", ".", "..") for part in parts):
        fail("path traversal or ambiguous path segment")
    path = str(PurePosixPath(raw))
    if not path.startswith(ROOTS):
        fail(f"path outside approved source/documentation roots: {path}")
    if PurePosixPath(path).suffix.lower() not in EXTENSIONS:
        fail(f"unsupported source file extension: {path}")
    if any(part.lower() in BLOCKED_SEGMENTS for part in parts):
        fail(f"protected/generated directory: {path}")
    name = parts[-1].lower()
    if name == "local.properties" or any(word in name for word in ("secret", "credential", "token")):
        fail(f"credential/local configuration file: {path}")
    if name.endswith((".keystore", ".jks")):
        fail(f"signing material is forbidden: {path}")
    return path

def validate(text: str) -> list[str]:
    if not text.strip() or len(text) > MAX_CHARS or "\0" in text:
        fail("empty, oversized, or binary patch input")
    if "GIT binary patch" in text or "Binary files " in text:
        fail("binary patches are not accepted")
    lines = text.splitlines()
    forbidden = ("old mode ", "new mode ", "new file mode ", "deleted file mode",
                 "rename from ", "rename to ", "copy from ", "copy to ")
    if any(line.startswith(forbidden) for line in lines):
        fail("mode changes, symlinks, deletions, renames and copies are forbidden")
    if any(line.startswith("index ") and "160000" in line for line in lines):
        fail("git submodules are forbidden")
    headers = [line for line in lines if line.startswith("diff --git ")]
    if not headers or len(headers) > MAX_FILES:
        fail("patch must change between 1 and 12 files")
    if not any(line.startswith("@@ ") or line.startswith("@@-") for line in lines):
        fail("unified diff hunks are missing")
    paths: list[str] = []
    for header in headers:
        match = re.fullmatch(r"diff --git a/([^\s]+) b/([^\s]+)", header)
        if not match:
            fail("malformed/quoted git diff header")
        old, new = safe_path(match.group(1)), safe_path(match.group(2))
        if old != new or new in paths:
            fail("renames or repeated file paths are forbidden")
        paths.append(new)
    old_headers = [line for line in lines if line.startswith("--- ")]
    new_headers = [line for line in lines if line.startswith("+++ ")]
    if len(old_headers) != len(paths) or len(new_headers) != len(paths):
        fail("each file must have exactly one old and one new path header")
    for old_line, new_line in zip(old_headers, new_headers):
        if old_line == "--- /dev/null" or new_line == "+++ /dev/null":
            fail("file creation/deletion is not accepted by this update-only patch lane")
        old = old_line.removeprefix("--- ")
        new = new_line.removeprefix("+++ ")
        if not old.startswith("a/") or not new.startswith("b/"):
            fail("unexpected unified diff path prefix")
        if safe_path(old[2:]) != safe_path(new[2:]) or old[2:] not in paths:
            fail("unified diff headers do not match git file headers")
    return paths

if __name__ == "__main__":
    try:
        paths = validate(open(sys.argv[1], encoding="utf-8").read())
    except IndexError:
        fail("usage: validate_mana_engineering_patch.py PATCH_FILE")
    print(f"MANA PATCH POLICY: PASS ({len(paths)} files)")
    for path in paths:
        print(" - " + path)
