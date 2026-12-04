#!/usr/bin/env python3
"""Static sanity checks for the MANA XZ Godot companion-world package."""
import json
from pathlib import Path
from validate_mana_gltf import main as validate_gltf

ROOT = Path(__file__).resolve().parents[1] / "game" / "mana-xz-world"
required = [
    "project.godot", "scenes/mana_apartment.tscn",
    "scripts/mana_apartment.gd", "scripts/mana_companion.gd",
    "scripts/mana_voice_bridge.gd",
    "assets/characters/mana_avatar_genesis.gltf",
    "assets/characters/mana_avatar_genesis_no_accessory.gltf",
    "assets/characters/mana_avatar_genesis_casual.gltf",
    "assets/characters/mana_avatar_genesis_casual_no_accessory.gltf",
    "assets/characters/mana_avatar_genesis_evening.gltf",
    "assets/characters/mana_avatar_genesis_evening_no_accessory.gltf",
]
for relative in required:
    path = ROOT / relative
    assert path.is_file() and path.stat().st_size > 0, f"Missing/empty game file: {relative}"

companion = (ROOT / "scripts/mana_companion.gd").read_text(encoding="utf-8")
for token in (
    "mood_interval_seconds", "_choose_target", "_load_outfit", "mood_changed",
    '_play_mood_animation("walk")', 'preferred = "Walk"', 'react_to_user()',
    'set_listening_state(active: bool)', 'set_thinking_state(active: bool)',
    '_external_animation_persistent', '_reaction_time_remaining > 0.0',
    '_listening_active', '_thinking_active', '_refresh_external_animation()',
    'if _listening_active or _thinking_active:',
    'const REQUIRED_ANIMATIONS := [', 'has_animation(clip_name)',
    'push_error("MANA glTF is missing its AnimationPlayer:',
):
    assert token in companion, f"Autonomy/reaction behavior missing: {token}"

required_animations = {
    "Idle", "Speaking", "Happy", "Playful", "Listening", "Thinking",
    "Wave", "Walk", "Run", "Nod", "Laugh", "Dance", "Sit", "Surprised",
}
for relative in required:
    if not relative.endswith(".gltf"):
        continue
    gltf = json.loads((ROOT / relative).read_text(encoding="utf-8"))
    names = {animation.get("name") for animation in gltf.get("animations", [])}
    missing = required_animations - names
    assert not missing, f"{relative} is missing clips: {sorted(missing)}"
    assert gltf.get("asset", {}).get("version") == "2.0", f"{relative} is not glTF 2.0"
    validate_gltf(ROOT / relative)

scene = (ROOT / "scenes/mana_apartment.tscn").read_text(encoding="utf-8")
assert "res://scripts/mana_apartment.gd" in scene
readme = (ROOT / "README_RU.md").read_text(encoding="utf-8")
assert "ещё не встроен в Android APK" in readme
print("MANA XZ Godot companion package: file, animation-clip and reaction contract checks passed.")
print("This is not a Godot import/export or Android-device runtime test.")
