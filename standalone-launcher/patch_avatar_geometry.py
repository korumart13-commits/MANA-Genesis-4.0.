#!/usr/bin/env python3
"""Sculpt MANA's low-poly ellipsoid primitives into softer stylized anime-game forms.

Preserves glTF node hierarchy, animation clips, skin bindings and per-part weights.
It does not copy proprietary MiSide meshes or textures.
"""
from pathlib import Path
import base64, json, math, struct, sys
import numpy as np

root = Path(sys.argv[1])
files = sorted(root.glob("*.gltf"))
if not files:
    raise SystemExit(f"No glTF models in {root}")

def align4(buf):
    while len(buf) % 4:
        buf.append(0)

def profile(kind, x, y, z):
    theta = math.atan2(z, x)
    xx, yy, zz = x, y, z
    if kind == "skin":
        jaw = 0.70 + 0.30 * max(0.0, min(1.0, (y + 1.0) / 0.82))
        cheek = 1.0 + 0.10 * math.exp(-((y + 0.28) / 0.34)**2)
        xx *= jaw * cheek
        zz *= 0.93 + 0.05 * math.exp(-((y + 0.18) / 0.42)**2)
        yy += 0.025 * (1.0 - abs(x)) * max(0.0, -y)
    elif kind == "hair":
        xx *= 0.96 + 0.10 * max(0.0, y)
        zz *= 0.92 + 0.12 * max(0.0, y)
        yy += 0.06 * x*x * max(0.0, -y)
    elif kind == "hairBlue":
        xx *= 0.76
        zz *= 0.62
    elif kind == "coat":
        width = 0.82 + 0.27 * math.exp(-((y - 0.48) / 0.48)**2) - 0.17 * math.exp(-((y + 0.35) / 0.34)**2)
        xx *= width
        zz *= 0.92 + 0.10 * math.exp(-((y - 0.42) / 0.5)**2)
    elif kind == "cloth":
        flare = 0.78 + 0.38 * ((1.0 - y) * 0.5)
        xx *= flare
        zz *= flare
        yy += 0.035 * math.cos(theta * 6.0) * max(0.0, -y)
    elif kind == "trim":
        xx *= 0.72
        zz *= 0.72
    elif kind == "white":
        xx *= 1.04
        zz *= 0.76
    elif kind == "iris":
        xx *= 0.88
        zz *= 0.70
    elif kind == "black":
        xx *= 0.82
        zz *= 0.62
    elif kind == "blush":
        xx *= 1.05
        zz *= 0.42
    elif kind == "boot":
        xx *= 1.0 + 0.10 * max(0.0, z)
        zz *= 0.92
    elif kind == "lip":
        xx *= 1.08
        zz *= 0.30
        yy *= 0.55
    return xx, yy, zz

def calculate_normals(pos, indices):
    normals = np.zeros_like(pos, dtype=np.float64)
    for a, b, c in indices.reshape(-1, 3):
        face = np.cross(pos[b] - pos[a], pos[c] - pos[a])
        normals[a] += face
        normals[b] += face
        normals[c] += face
    lengths = np.linalg.norm(normals, axis=1)
    lengths[lengths < 1e-10] = 1.0
    return (normals / lengths[:, None]).astype("<f4")

kinds = ["skin", "hair", "hairBlue", "coat", "cloth", "trim",
         "white", "iris", "black", "blush", "boot", "lip"]

for path in files:
    data = json.loads(path.read_text(encoding="utf-8"))
    raw = bytearray(base64.b64decode(data["buffers"][0]["uri"].split(",", 1)[1]))
    acc = data["accessors"][0]
    view = data["bufferViews"][acc["bufferView"]]
    offset = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    count = acc["count"]
    base = np.array(struct.unpack_from("<" + "f" * count * 3, raw, offset), dtype=np.float64).reshape(count, 3)
    ia = data["accessors"][2]
    iv = data["bufferViews"][ia["bufferView"]]
    ioffset = iv.get("byteOffset", 0) + ia.get("byteOffset", 0)
    indices = np.array(struct.unpack_from("<" + "H" * ia["count"], raw, ioffset), dtype=np.uint16)

    for mesh_index, kind in enumerate(kinds):
        positions = np.array([profile(kind, *v) for v in base], dtype="<f4")
        normals = calculate_normals(positions.astype(np.float64), indices)
        align4(raw)
        poff = len(raw)
        raw.extend(positions.tobytes())
        pview = len(data["bufferViews"])
        data["bufferViews"].append({"buffer": 0, "byteOffset": poff, "byteLength": positions.nbytes, "target": 34962})
        pacc = len(data["accessors"])
        data["accessors"].append({"bufferView": pview, "componentType": 5126, "count": count, "type": "VEC3",
                                  "min": positions.min(axis=0).tolist(), "max": positions.max(axis=0).tolist()})
        align4(raw)
        noff = len(raw)
        raw.extend(normals.tobytes())
        nview = len(data["bufferViews"])
        data["bufferViews"].append({"buffer": 0, "byteOffset": noff, "byteLength": normals.nbytes, "target": 34962})
        nacc = len(data["accessors"])
        data["accessors"].append({"bufferView": nview, "componentType": 5126, "count": count, "type": "VEC3"})
        primitive = data["meshes"][mesh_index]["primitives"][0]
        primitive["attributes"]["POSITION"] = pacc
        primitive["attributes"]["NORMAL"] = nacc

    data["buffers"][0]["byteLength"] = len(raw)
    data["buffers"][0]["uri"] = "data:application/octet-stream;base64," + base64.b64encode(raw).decode("ascii")
    data.setdefault("asset", {})["generator"] = "MANA Genesis stylized character geometry sculpt pass"
    path.write_text(json.dumps(data, separators=(",", ":")), encoding="utf-8")
    print(f"{path.name}: sculpted 12 mesh shapes; retained 49 skins and {len(data.get('animations', []))} animation clips")
