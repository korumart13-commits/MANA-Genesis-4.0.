#!/usr/bin/env python3
"""Fail-closed validation for MANA's launcher icon and bundled 3D avatar variants."""
from __future__ import annotations

import base64
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "launcher/app/src/main"
ASSETS = APP / "assets"
RES = APP / "res"
ANDROID = "{http://schemas.android.com/apk/res/android}"

AVATARS = {
    "mana_avatar_genesis.gltf",
    "mana_avatar_genesis_no_accessory.gltf",
    "mana_avatar_genesis_casual.gltf",
    "mana_avatar_genesis_casual_no_accessory.gltf",
    "mana_avatar_genesis_evening.gltf",
    "mana_avatar_genesis_evening_no_accessory.gltf",
}
ANIMATIONS = {"Idle", "Speaking", "Happy", "Playful"}


def fail(message: str) -> None:
    raise SystemExit("MANA BRAND ASSET VALIDATION FAILED: " + message)


def check_gltf(name: str) -> None:
    path = ASSETS / name
    if not path.is_file():
        fail(f"missing avatar asset: {path.relative_to(ROOT)}")
    try:
        model = json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        fail(f"{name} is not valid UTF-8 glTF JSON: {exc}")
    if model.get("asset", {}).get("version") != "2.0":
        fail(f"{name}: glTF 2.0 asset marker is missing")
    if not model.get("scenes") or not model.get("nodes") or not model.get("meshes"):
        fail(f"{name}: scene, nodes or meshes are missing")
    animations = {item.get("name") for item in model.get("animations", [])}
    if not ANIMATIONS.issubset(animations):
        fail(f"{name}: missing animation(s): {sorted(ANIMATIONS - animations)}")
    buffers = model.get("buffers", [])
    if not buffers:
        fail(f"{name}: no geometry buffer")
    for index, buffer in enumerate(buffers):
        uri = buffer.get("uri", "")
        if not uri.startswith("data:application/octet-stream;base64,"):
            fail(f"{name}: buffer {index} is not self-contained")
        try:
            raw = base64.b64decode(uri.split(",", 1)[1], validate=True)
        except Exception as exc:
            fail(f"{name}: invalid base64 buffer {index}: {exc}")
        if len(raw) != buffer.get("byteLength"):
            fail(f"{name}: buffer {index} byteLength mismatch")
    for scene in model["scenes"]:
        for node_index in scene.get("nodes", []):
            if not isinstance(node_index, int) or node_index < 0 or node_index >= len(model["nodes"]):
                fail(f"{name}: scene references invalid node {node_index}")
    print(f"OK avatar {name}: {len(model['nodes'])} nodes, {len(model['meshes'])} meshes, {len(animations)} animations")


def check_icon() -> None:
    manifest = ET.parse(APP / "AndroidManifest.xml").getroot()
    application = manifest.find("application")
    if application is None:
        fail("AndroidManifest.xml has no application element")
    if application.get(ANDROID + "label") != "MANA XZ":
        fail("application label must be MANA XZ")
    if application.get(ANDROID + "icon") != "@mipmap/ic_launcher":
        fail("application icon must point to @mipmap/ic_launcher")
    if application.get(ANDROID + "roundIcon") != "@mipmap/ic_launcher_round":
        fail("round application icon must point to @mipmap/ic_launcher_round")

    for icon_name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        icon_path = RES / "mipmap-anydpi-v26" / icon_name
        if not icon_path.is_file():
            fail(f"missing adaptive icon: {icon_path.relative_to(ROOT)}")
        icon = ET.parse(icon_path).getroot()
        background = icon.find("background")
        foreground = icon.find("foreground")
        if background is None or foreground is None:
            fail(f"{icon_name}: adaptive background/foreground is missing")
        bg_ref = background.get(ANDROID + "drawable", "")
        fg_ref = foreground.get(ANDROID + "drawable", "")
        if bg_ref != "@color/mana_icon_background":
            fail(f"{icon_name}: unexpected background resource {bg_ref}")
        if fg_ref != "@drawable/mana_icon_foreground":
            fail(f"{icon_name}: unexpected foreground resource {fg_ref}")
    if not (RES / "drawable/mana_icon_foreground.xml").is_file():
        fail("MANA icon foreground vector is missing")
    if not (RES / "values/mana_icon_colors.xml").is_file():
        fail("MANA icon background color resource is missing")
    vector = ET.parse(RES / "drawable/mana_icon_foreground.xml").getroot()
    if vector.tag.split("}")[-1] != "vector" or not vector.findall("path"):
        fail("MANA launcher icon vector has no drawable paths")
    print("OK launcher icon: MANA XZ label, adaptive round/square icons, vector mark and colors")


def main() -> None:
    check_icon()
    for name in sorted(AVATARS):
        check_gltf(name)
    selector = (APP / "java/com/mana/launcher/ManaAvatarAssetSelector.kt").read_text(encoding="utf-8")
    for name in AVATARS:
        if name not in selector:
            # Base and wardrobe variants are selected by construction; verify selector stems too.
            stem = name.removesuffix("_no_accessory.gltf").removesuffix(".gltf")
            if stem not in selector:
                fail(f"avatar selector does not reference asset variant {name}")
    print("MANA launcher brand assets: PASS")


if __name__ == "__main__":
    main()
