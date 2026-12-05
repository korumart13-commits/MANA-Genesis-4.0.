#!/usr/bin/env python3
"""Sculpt and subdivide MANA's stylized glTF meshes while retaining skinning."""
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

def read_accessor(data, raw, accessor_index):
    acc = data["accessors"][accessor_index]
    view = data["bufferViews"][acc["bufferView"]]
    offset = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    component = {5123: ("H", np.uint16), 5126: ("f", np.float32)}[acc["componentType"]]
    width = {"SCALAR": 1, "VEC3": 3, "VEC4": 4}[acc["type"]]
    values = np.frombuffer(raw, dtype=component[1], count=acc["count"] * width, offset=offset).copy()
    return values.reshape(acc["count"], width) if width > 1 else values

def append_accessor(data, raw, values, component_type, kind, target, with_bounds=False):
    values = np.ascontiguousarray(values)
    align4(raw)
    offset = len(raw)
    raw.extend(values.tobytes())
    view_index = len(data["bufferViews"])
    data["bufferViews"].append({
        "buffer": 0, "byteOffset": offset, "byteLength": values.nbytes, "target": target
    })
    accessor = {
        "bufferView": view_index,
        "componentType": component_type,
        "count": len(values),
        "type": kind
    }
    if with_bounds:
        accessor["min"] = values.min(axis=0).tolist()
        accessor["max"] = values.max(axis=0).tolist()
    accessor_index = len(data["accessors"])
    data["accessors"].append(accessor)
    return accessor_index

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

def subdivide_once(positions, joints, weights, indices):
    """Split every triangle into four and interpolate four-joint skin weights."""
    p = [v.copy() for v in positions]
    j = [v.copy() for v in joints]
    w = [v.copy() for v in weights]
    edge_cache = {}

    def midpoint(a, b):
        edge = (a, b) if a < b else (b, a)
        if edge in edge_cache:
            return edge_cache[edge]
        idx = len(p)
        edge_cache[edge] = idx
        p.append((positions[a] + positions[b]) * 0.5)
        influence = {}
        for source in (a, b):
            for joint, weight in zip(joints[source], weights[source]):
                influence[int(joint)] = influence.get(int(joint), 0.0) + float(weight) * 0.5
        strongest = sorted(influence.items(), key=lambda item: item[1], reverse=True)[:4]
        total = sum(value for _, value in strongest)
        if total <= 1e-12:
            j.append(np.zeros(4, dtype=np.uint16))
            w.append(np.array([1.0, 0.0, 0.0, 0.0], dtype=np.float32))
        else:
            jrow = np.zeros(4, dtype=np.uint16)
            wrow = np.zeros(4, dtype=np.float32)
            for slot, (joint, weight) in enumerate(strongest):
                jrow[slot] = joint
                wrow[slot] = weight / total
            j.append(jrow)
            w.append(wrow)
        return idx

    out = []
    for a, b, c in indices.reshape(-1, 3):
        ab = midpoint(int(a), int(b))
        bc = midpoint(int(b), int(c))
        ca = midpoint(int(c), int(a))
        out.extend((a, ab, ca, ab, b, bc, ca, bc, c, ab, bc, ca))
    return (
        np.asarray(p, dtype="<f4"),
        np.asarray(j, dtype="<u2"),
        np.asarray(w, dtype="<f4"),
        np.asarray(out, dtype="<u2")
    )

kinds = ["skin", "hair", "hairBlue", "coat", "cloth", "trim",
         "white", "iris", "black", "blush", "boot", "lip"]

for path in files:
    data = json.loads(path.read_text(encoding="utf-8"))
    raw = bytearray(base64.b64decode(data["buffers"][0]["uri"].split(",", 1)[1]))
    original_indices = read_accessor(data, raw, data["meshes"][0]["primitives"][0]["indices"]).astype(np.uint16)

    for mesh_index, kind in enumerate(kinds):
        primitive = data["meshes"][mesh_index]["primitives"][0]
        attrs = primitive["attributes"]
        base = read_accessor(data, raw, attrs["POSITION"]).astype(np.float64)
        positions = np.asarray([profile(kind, *v) for v in base], dtype="<f4")
        joints = read_accessor(data, raw, attrs["JOINTS_0"]).astype("<u2")
        weights = read_accessor(data, raw, attrs["WEIGHTS_0"]).astype("<f4")

        positions, joints, weights, indices = subdivide_once(
            positions, joints, weights, original_indices
        )
        normals = calculate_normals(positions.astype(np.float64), indices)

        attrs["POSITION"] = append_accessor(data, raw, positions, 5126, "VEC3", 34962, True)
        attrs["NORMAL"] = append_accessor(data, raw, normals, 5126, "VEC3", 34962)
        attrs["JOINTS_0"] = append_accessor(data, raw, joints, 5123, "VEC4", 34962)
        attrs["WEIGHTS_0"] = append_accessor(data, raw, weights, 5126, "VEC4", 34962)
        primitive["indices"] = append_accessor(data, raw, indices, 5123, "SCALAR", 34963)

    data["buffers"][0]["byteLength"] = len(raw)
    data["buffers"][0]["uri"] = "data:application/octet-stream;base64," + base64.b64encode(raw).decode("ascii")
    data.setdefault("asset", {})["generator"] = "MANA Genesis stylized sculpt + skinned subdivision"
    path.write_text(json.dumps(data, separators=(",", ":")), encoding="utf-8")
    print(
        f"{path.name}: sculpted and subdivided 12 meshes; "
        f"{len(positions)} vertices per mesh; retained {len(data.get('skins', []))} skins "
        f"and {len(data.get('animations', []))} animation clips"
    )
