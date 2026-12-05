#!/usr/bin/env python3
"""Sculpt and subdivide MANA's stylized glTF meshes while retaining skinning."""
from pathlib import Path
import base64, copy, json, math, struct, sys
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

    # Sculpt each articulated mesh instance separately, so hair locks,
    # bangs, face parts and clothing no longer share one generic sphere.
    def sculpt_instance(name, source):
        p = source.astype(np.float64).copy()
        key = name.lower()
        for i, (x, y, z) in enumerate(p):
            theta = math.atan2(z, x)
            ax, ay, az = x, y, z
            if "hair_left_lock" in key or "hair_right_lock" in key:
                t = max(0.0, min(1.0, (1.0 - y) * 0.5))
                taper = 1.0 - 0.78 * (t ** 1.7)
                ax *= taper
                az *= taper
                ax += (-0.10 if "left" in key else 0.10) * (1.0 - y*y)
                az += 0.10 * (1.0 - y*y)
            elif "fringe_" in key:
                t = max(0.0, min(1.0, (1.0 - y) * 0.5))
                ax *= 0.95 - 0.72 * (t ** 1.8)
                az *= 0.82 + 0.22 * max(0.0, y)
                ay -= 0.10 * (1.0 - abs(x)) * max(0.0, -y)
                if "center" in key:
                    ax *= 0.92
                    ay -= 0.04 * max(0.0, -y)
            elif "hair_back" in key:
                ax *= 0.95 - 0.22 * max(0.0, -y)
                az *= 0.90 + 0.16 * max(0.0, y)
                ax += 0.05 * math.sin(y * 2.2)
            elif "hair_cap" in key:
                ax *= 1.04 - 0.10 * max(0.0, -y)
                ay += 0.06 * max(0.0, y)
            elif "head_" in key:
                jaw = 0.72 + 0.28 * max(0.0, min(1.0, (y + 1.0) / 0.9))
                ax *= jaw
                az *= 0.94 + 0.06 * max(0.0, y)
            elif "ear_" in key:
                ax *= 0.78 + 0.22 * max(0.0, y)
                az *= 0.72
            elif "eye_" in key and "glint" not in key:
                ax *= 1.0 - 0.26 * (abs(x) ** 2)
                az *= 0.68
                ay += 0.08 * (1.0 - abs(x)) * (1.0 - y*y)
            elif "iris_" in key:
                ax *= 0.86
                az *= 0.72
                ay += 0.06 * max(0.0, y)
            elif "pupil_" in key:
                ax *= 0.78
                az *= 0.64
            elif "brow_" in key:
                taper = 1.0 - 0.48 * (abs(x) ** 1.6)
                ay *= taper
                az *= 0.55
                ay += 0.10 * x
            elif "nose_" in key:
                ax *= 0.78 + 0.22 * max(0.0, -y)
                az *= 0.82
                ay -= 0.06 * max(0.0, -y)
            elif "mouth_" in key:
                ax *= 1.0 - 0.24 * (abs(x) ** 2)
                ay *= 0.42
                az *= 0.32
                ay += 0.10 * (x*x - 0.25)
            elif "upper_body_" in key:
                ax *= 1.08 - 0.18 * max(0.0, -y)
                az *= 0.92 + 0.12 * max(0.0, y)
            elif "waist_" in key:
                ax *= 0.80 + 0.22 * abs(y)
            elif "skirt_" in key:
                flare = 0.82 + 0.28 * max(0.0, -y)
                pleat = 1.0 + 0.045 * math.cos(theta * 8.0)
                ax *= flare * pleat
                az *= flare * pleat
            elif "upper_arm_" in key or "forearm_" in key:
                taper = 0.76 + 0.24 * ((y + 1.0) * 0.5)
                ax *= taper
                az *= taper
            elif "hand_" in key:
                ax *= 1.08
                ay *= 0.82
                az *= 0.86
            elif "leg_" in key or "shin_" in key:
                taper = 0.76 + 0.24 * ((y + 1.0) * 0.5)
                ax *= taper
                az *= taper
            elif "boot_" in key:
                ax *= 1.05
                az *= 0.92 + 0.12 * max(0.0, z)
                ay -= 0.06 * max(0.0, z)
            p[i] = (ax, ay, az)
        return p.astype("<f4")

    instance_nodes = [(i, node) for i, node in enumerate(data.get("nodes", [])) if "mesh" in node]
    for node_index, node in instance_nodes:
        source_mesh = data["meshes"][node["mesh"]]
        primitive = source_mesh["primitives"][0]
        attrs = primitive["attributes"]
        source_positions = read_accessor(data, raw, attrs["POSITION"])
        sculpted = sculpt_instance(node.get("name", f"mesh_{node_index}"), source_positions)
        source_indices = read_accessor(data, raw, primitive["indices"]).astype(np.uint16)
        normals = calculate_normals(sculpted.astype(np.float64), source_indices)
        cloned = copy.deepcopy(source_mesh)
        cloned_primitive = cloned["primitives"][0]
        cloned_attrs = cloned_primitive["attributes"]
        cloned_attrs["POSITION"] = append_accessor(data, raw, sculpted, 5126, "VEC3", 34962, True)
        cloned_attrs["NORMAL"] = append_accessor(data, raw, normals, 5126, "VEC3", 34962)
        cloned_primitive["indices"] = primitive["indices"]
        new_mesh_index = len(data["meshes"])
        data["meshes"].append(cloned)
        node["mesh"] = new_mesh_index

    # Add separate, skinned finger geometry to both hands. Each finger
    # follows its hand joint through the existing skin binding.
    def make_fingers(side):
        vertices = []
        triangles = []
        finger_specs = [
            (-0.25, -0.62, 0.075, 0.39),
            (-0.085, -0.68, 0.072, 0.46),
            (0.085, -0.66, 0.072, 0.44),
            (0.245, -0.59, 0.070, 0.37),
            (side * 0.43, -0.24, 0.105, 0.29),
        ]
        for finger_index, (cx, cy, rx, length) in enumerate(finger_specs):
            rz = rx * 0.92
            base = len(vertices)
            rings, segments = 8, 12
            for ring in range(rings + 1):
                phi = -math.pi * 0.5 + math.pi * ring / rings
                for segment in range(segments):
                    theta = 2.0 * math.pi * segment / segments
                    x = rx * math.cos(phi) * math.cos(theta)
                    y = length * math.sin(phi)
                    z = rz * math.cos(phi) * math.sin(theta)
                    # Thumb angles away from the palm; four fingers stay parallel.
                    if finger_index == 4:
                        x += side * (-y) * 0.34
                    vertices.append((cx + x, cy + y, 0.10 + z))
            for ring in range(rings):
                for segment in range(segments):
                    a = base + ring * segments + segment
                    b = base + ring * segments + (segment + 1) % segments
                    c = base + (ring + 1) * segments + segment
                    d = base + (ring + 1) * segments + (segment + 1) % segments
                    triangles.extend((a, c, b, b, c, d))
        pos = np.asarray(vertices, dtype="<f4")
        idx = np.asarray(triangles, dtype="<u2")
        # Ensure outward-facing winding before normal generation.
        probe = np.zeros_like(pos, dtype=np.float64)
        for a, b, c in idx.reshape(-1, 3):
            probe[a] += np.cross(pos[b] - pos[a], pos[c] - pos[a])
        if float(np.sum(probe * pos)) < 0:
            idx = idx.reshape(-1, 3)[:, [0, 2, 1]].reshape(-1).astype("<u2")
        nor = calculate_normals(pos.astype(np.float64), idx)
        jnt = np.zeros((len(pos), 4), dtype="<u2")
        wgt = np.zeros((len(pos), 4), dtype="<f4")
        wgt[:, 0] = 1.0
        return pos, nor, jnt, wgt, idx

    upper_body_index = next(i for i, n in enumerate(data["nodes"]) if n.get("name") == "upper_body")
    upper_body_children = data["nodes"][upper_body_index].setdefault("children", [])
    finger_mesh_count = 0
    for side, hand_name in ((-1, "hand_left_skinned_mesh"), (1, "hand_right_skinned_mesh")):
        hand = next(n for n in data["nodes"] if n.get("name") == hand_name)
        pos, nor, jnt, wgt, idx = make_fingers(side)
        finger_mesh = copy.deepcopy(data["meshes"][0])
        finger_primitive = finger_mesh["primitives"][0]
        finger_attrs = finger_primitive["attributes"]
        finger_attrs["POSITION"] = append_accessor(data, raw, pos, 5126, "VEC3", 34962, True)
        finger_attrs["NORMAL"] = append_accessor(data, raw, nor, 5126, "VEC3", 34962)
        finger_attrs["JOINTS_0"] = append_accessor(data, raw, jnt, 5123, "VEC4", 34962)
        finger_attrs["WEIGHTS_0"] = append_accessor(data, raw, wgt, 5126, "VEC4", 34962)
        finger_primitive["indices"] = append_accessor(data, raw, idx, 5123, "SCALAR", 34963)
        finger_mesh["name"] = hand_name.replace("_skinned_mesh", "_fingers")
        mesh_id = len(data["meshes"])
        data["meshes"].append(finger_mesh)
        finger_node = {
            "name": hand_name.replace("_skinned_mesh", "_fingers_skinned_mesh"),
            "mesh": mesh_id,
            "skin": hand["skin"],
            "translation": hand.get("translation", [0, 0, 0]),
            "scale": hand.get("scale", [1, 1, 1])
        }
        if "rotation" in hand:
            finger_node["rotation"] = hand["rotation"]
        finger_node_index = len(data["nodes"])
        data["nodes"].append(finger_node)
        upper_body_children.append(finger_node_index)
        finger_mesh_count += 1

    data.setdefault("asset", {}).setdefault("extras", {})["manaGeometry"] = {
        "materialMeshesSubdivided": len(kinds),
        "individualSkinnedParts": len(instance_nodes),
        "additionalFingerMeshes": finger_mesh_count,
        "subdivision": "one-to-four triangles with interpolated joint weights"
    }

    data["buffers"][0]["byteLength"] = len(raw)
    data["buffers"][0]["uri"] = "data:application/octet-stream;base64," + base64.b64encode(raw).decode("ascii")
    data.setdefault("asset", {})["generator"] = "MANA Genesis stylized sculpt + skinned subdivision"
    path.write_text(json.dumps(data, separators=(",", ":")), encoding="utf-8")
    print(
        f"{path.name}: sculpted and subdivided 12 meshes; "
        f"{len(positions)} vertices per mesh; retained {len(data.get('skins', []))} skins "
        f"and {len(data.get('animations', []))} animation clips"
    )
