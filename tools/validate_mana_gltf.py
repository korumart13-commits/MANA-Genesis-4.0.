#!/usr/bin/env python3
"""Offline structural validator for the MANA Genesis glTF avatar asset."""
import base64
import json
import math
import struct
import sys
from pathlib import Path

COMPONENT_BYTES = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}
TYPE_WIDTH = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT2": 4, "MAT3": 9, "MAT4": 16}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def main(path):
    document = json.loads(Path(path).read_text(encoding="utf-8"))
    require(document.get("asset", {}).get("version") == "2.0", "glTF asset.version must be 2.0")

    buffers = document.get("buffers", [])
    require(bool(buffers), "at least one embedded buffer is required")
    decoded = []
    for index, buffer in enumerate(buffers):
        uri = buffer.get("uri", "")
        require(uri.startswith("data:application/octet-stream;base64,"), f"buffer {index} must be embedded base64")
        payload = base64.b64decode(uri.split(",", 1)[1], validate=True)
        require(len(payload) == buffer.get("byteLength"), f"buffer {index} byteLength mismatch")
        decoded.append(payload)

    views = document.get("bufferViews", [])
    for index, view in enumerate(views):
        buffer_index = view.get("buffer", 0)
        require(0 <= buffer_index < len(decoded), f"bufferView {index} has invalid buffer")
        offset = view.get("byteOffset", 0)
        length = view.get("byteLength", -1)
        require(offset >= 0 and length >= 0 and offset + length <= len(decoded[buffer_index]),
                f"bufferView {index} exceeds its buffer")

    accessors = document.get("accessors", [])
    for index, accessor in enumerate(accessors):
        view_index = accessor.get("bufferView")
        require(view_index is not None and 0 <= view_index < len(views), f"accessor {index} has invalid bufferView")
        component = accessor.get("componentType")
        width = TYPE_WIDTH.get(accessor.get("type"))
        require(component in COMPONENT_BYTES and width is not None, f"accessor {index} has invalid type")
        count = accessor.get("count", -1)
        require(count >= 0, f"accessor {index} has invalid count")
        view = views[view_index]
        stride = view.get("byteStride", COMPONENT_BYTES[component] * width)
        accessor_offset = accessor.get("byteOffset", 0)
        required = accessor_offset + (count - 1) * stride + COMPONENT_BYTES[component] * width if count else accessor_offset
        require(required <= view.get("byteLength", 0), f"accessor {index} exceeds its bufferView")

    materials = document.get("materials", [])
    meshes = document.get("meshes", [])
    require(bool(meshes), "avatar must contain meshes")
    for mesh_index, mesh in enumerate(meshes):
        for primitive in mesh.get("primitives", []):
            for semantic, accessor_index in primitive.get("attributes", {}).items():
                require(0 <= accessor_index < len(accessors), f"mesh {mesh_index} attribute {semantic} has invalid accessor")
            if "indices" in primitive:
                require(0 <= primitive["indices"] < len(accessors), f"mesh {mesh_index} has invalid index accessor")
            if "material" in primitive:
                require(0 <= primitive["material"] < len(materials), f"mesh {mesh_index} has invalid material")

    nodes = document.get("nodes", [])
    require(len(nodes) >= 30, "full-body avatar should contain at least 30 named parts")
    for index, node in enumerate(nodes):
        if "mesh" in node:
            require(0 <= node["mesh"] < len(meshes), f"node {index} has invalid mesh")
        for child in node.get("children", []):
            require(0 <= child < len(nodes), f"node {index} has invalid child")
    scenes = document.get("scenes", [])
    require(bool(scenes), "scene is missing")
    for scene in scenes:
        for node in scene.get("nodes", []):
            require(0 <= node < len(nodes), "scene references invalid node")

    # The complete avatar is one connected transform hierarchy rooted at the torso.
    node_name_to_index = {node.get("name"): index for index, node in enumerate(nodes)}
    body_root_index = node_name_to_index.get("upper_body")
    require(body_root_index is not None, "avatar upper_body root is missing")
    scene_roots = {node for scene in scenes for node in scene.get("nodes", [])}
    avatar_root_index = node_name_to_index.get("mana_avatar_root")
    require(avatar_root_index is not None, "avatar scene root is missing")
    require(scene_roots == {avatar_root_index},
            "default avatar scene must have exactly one mana_avatar_root")
    avatar_root_children = nodes[avatar_root_index].get("children", [])
    require(body_root_index in avatar_root_children,
            "upper_body skeleton must be attached to mana_avatar_root")
    body_children = nodes[body_root_index].get("children", [])
    body_joint_children = [index for index in body_children
                           if not nodes[index].get("name", "").endswith("_skinned_mesh")]
    require(len(body_joint_children) == 22,
            "upper_body must own all 22 non-face body and limb joints")
    parent_counts = [0] * len(nodes)
    for parent_index, node in enumerate(nodes):
        for child_index in node.get("children", []):
            parent_counts[child_index] += 1
            require(parent_counts[child_index] == 1,
                    f"node {child_index} has more than one parent")
    require(parent_counts[avatar_root_index] == 0,
            "mana_avatar_root must be the hierarchy root")
    require(all(count == 1 for index, count in enumerate(parent_counts)
                if index != avatar_root_index),
            "every non-root avatar node must have exactly one parent")
    visited = set()
    stack = [avatar_root_index]
    while stack:
        node_index = stack.pop()
        require(node_index not in visited,
                f"avatar hierarchy contains a cycle at node {node_index}")
        visited.add(node_index)
        stack.extend(nodes[node_index].get("children", []))
    require(len(visited) == len(nodes),
            "not all avatar nodes are reachable from mana_avatar_root")

    # Face and hair must follow the animated head instead of remaining scene-root nodes.
    node_name_to_index = {node.get("name"): index for index, node in enumerate(nodes)}
    head_index = node_name_to_index.get("head")
    require(head_index is not None, "avatar head node is missing")
    head_children = nodes[head_index].get("children", [])
    head_joint_children = [index for index in head_children
                           if not nodes[index].get("name", "").endswith("_skinned_mesh")]
    require(head_index in body_joint_children,
            "head must be a direct child joint of upper_body")
    required_head_parts = {
        "hair_back", "hair_left_lock", "hair_right_lock", "hair_left_glint",
        "hair_right_glint", "ear_left", "ear_right", "hair_cap", "fringe_left",
        "fringe_center", "fringe_right", "ornament", "eye_left_white",
        "eye_right_white", "iris_left", "iris_right", "pupil_left", "pupil_right",
        "eye_glint_left", "eye_glint_right", "brow_left", "brow_right",
        "nose", "mouth", "blush_left", "blush_right",
    }
    head_child_names = {nodes[index].get("name") for index in head_joint_children}
    require(len(head_joint_children) == 26 and required_head_parts.issubset(head_child_names),
            "head must own all 26 face and hair joints")
    require(not scene_roots.intersection(head_children),
            "head child nodes must not also be scene roots")
    for child_index in head_joint_children:
        child = nodes[child_index]
        translation = child.get("translation", [0.0, 0.0, 0.0])
        scale = child.get("scale", [1.0, 1.0, 1.0])
        require(len(translation) == 3 and all(math.isfinite(v) for v in translation),
                f"head child {child_index} has invalid local translation")
        require(len(scale) == 3 and all(math.isfinite(v) for v in scale),
                f"head child {child_index} has invalid local scale")

    for skin_index, skin in enumerate(document.get("skins", [])):
        joints = skin.get("joints", [])
        require(bool(joints), f"skin {skin_index} has no joints")
        for joint in joints:
            require(0 <= joint < len(nodes), f"skin {skin_index} has invalid joint node")
        if "skeleton" in skin:
            require(0 <= skin["skeleton"] < len(nodes), f"skin {skin_index} has invalid skeleton root")
        if "inverseBindMatrices" in skin:
            accessor_index = skin["inverseBindMatrices"]
            require(0 <= accessor_index < len(accessors), f"skin {skin_index} has invalid inverse bind accessor")
            require(accessors[accessor_index].get("type") == "MAT4", f"skin {skin_index} inverse bind accessor must be MAT4")
            require(accessors[accessor_index].get("count", 0) >= len(joints), f"skin {skin_index} inverse bind matrix count is too small")

    skins = document.get("skins", [])
    skinned_nodes = [(index, node) for index, node in enumerate(nodes)
                     if node.get("name", "").endswith("_skinned_mesh")]
    require(len(skins) == 49 and len(skinned_nodes) == 49,
            "avatar must have one complete skeletal skin binding for each articulated mesh part")
    for node_index, node in skinned_nodes:
        skin_index = node.get("skin", -1)
        require(0 <= skin_index < len(skins), f"skinned mesh node {node_index} has invalid skin")
        skin = skins[skin_index]
        target_joint = skin.get("joints", [None])[0]
        expected_name = node["name"].removesuffix("_skinned_mesh")
        require(target_joint is not None and nodes[target_joint].get("name") == expected_name,
                f"skinned mesh {node_index} is not bound to its matching joint")
        require(skin.get("skeleton") == body_root_index,
                f"skin {skin_index} does not use upper_body as its skeleton root")
        mesh = meshes[node.get("mesh", -1)]
        for primitive in mesh.get("primitives", []):
            attributes = primitive.get("attributes", {})
            require("JOINTS_0" in attributes and "WEIGHTS_0" in attributes,
                    f"skinned mesh {node_index} is missing JOINTS_0 or WEIGHTS_0")
            pos = accessors[attributes["POSITION"]]
            joint_accessor = accessors[attributes["JOINTS_0"]]
            weight_accessor = accessors[attributes["WEIGHTS_0"]]
            require(joint_accessor.get("componentType") == 5123 and joint_accessor.get("type") == "VEC4",
                    "JOINTS_0 must be unsigned-short VEC4")
            require(weight_accessor.get("componentType") == 5126 and weight_accessor.get("type") == "VEC4",
                    "WEIGHTS_0 must be float VEC4")
            require(joint_accessor.get("count") == pos.get("count") == weight_accessor.get("count"),
                    f"skinned mesh {node_index} vertex attribute counts differ")
            for accessor, fmt, component in ((joint_accessor, "<4H", 2), (weight_accessor, "<4f", 4)):
                view = views[accessor["bufferView"]]
                payload = decoded[view.get("buffer", 0)]
                stride = view.get("byteStride", component * 4)
                offset = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
                for sample in range(accessor.get("count", 0)):
                    values = struct.unpack_from(fmt, payload, offset + sample * stride)
                    if fmt == "<4H":
                        require(values == (0, 0, 0, 0), "rigid part weights must target skin joint zero")
                    else:
                        require(abs(sum(values) - 1.0) <= 1e-5 and values[0] == 1.0,
                                "rigid part weights must be normalized to one joint")

    animations = document.get("animations", [])
    require(bool(animations), "avatar must include at least one animation")
    animation_names = {animation.get("name") for animation in animations}
    required_animations = {
        "Idle", "Speaking", "Happy", "Playful",
        "Listening", "Thinking", "Wave", "Walk", "Run",
        "Nod", "Laugh", "Dance", "Sit", "Surprised",
    }
    require(required_animations.issubset(animation_names),
            f"avatar is missing animation clips: {sorted(required_animations - animation_names)}")
    def read_float_accessor(accessor_index):
        accessor = accessors[accessor_index]
        require(accessor.get("componentType") == 5126,
                f"animation accessor {accessor_index} must use FLOAT components")
        width = TYPE_WIDTH[accessor["type"]]
        view = views[accessor["bufferView"]]
        payload = decoded[view.get("buffer", 0)]
        component_bytes = COMPONENT_BYTES[5126]
        stride = view.get("byteStride", component_bytes * width)
        offset = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        require(stride >= component_bytes * width, f"animation accessor {accessor_index} has an invalid stride")
        require(offset % component_bytes == 0, f"animation accessor {accessor_index} is misaligned")
        values = []
        for sample in range(accessor.get("count", 0)):
            values.extend(struct.unpack_from("<" + "f" * width, payload, offset + sample * stride))
        require(all(math.isfinite(value) for value in values),
                f"animation accessor {accessor_index} contains non-finite values")
        return values

    for animation_index, animation in enumerate(animations):
        samplers = animation.get("samplers", [])
        channels = animation.get("channels", [])
        require(bool(samplers) and bool(channels), f"animation {animation_index} is empty")
        for sampler_index, sampler in enumerate(samplers):
            input_index = sampler.get("input", -1)
            output_index = sampler.get("output", -1)
            require(0 <= input_index < len(accessors), "animation sampler has invalid input accessor")
            require(0 <= output_index < len(accessors), "animation sampler has invalid output accessor")
            input_accessor = accessors[input_index]
            require(input_accessor.get("type") == "SCALAR", "animation input accessor must be SCALAR")
            require(input_accessor.get("componentType") == 5126, "animation input accessor must use FLOAT")
            require(input_accessor.get("count", 0) >= 2, "animation sampler needs at least two keyframes")
            times = read_float_accessor(input_index)
            require(times[0] == 0.0, "animation keyframes must start at time zero")
            require(all(right > left for left, right in zip(times, times[1:])),
                    "animation keyframe times must be strictly increasing")
            interpolation = sampler.get("interpolation", "LINEAR")
            require(interpolation in {"LINEAR", "STEP", "CUBICSPLINE"},
                    f"animation sampler {sampler_index} has invalid interpolation")
            output_accessor = accessors[output_index]
            expected_count = len(times) * (3 if interpolation == "CUBICSPLINE" else 1)
            require(output_accessor.get("count") == expected_count,
                    f"animation sampler {sampler_index} input/output keyframe counts differ")
            read_float_accessor(output_index)

        seen_targets = set()
        for channel in channels:
            sampler_index = channel.get("sampler", -1)
            require(0 <= sampler_index < len(samplers), "animation channel has invalid sampler")
            target = channel.get("target", {})
            node_index = target.get("node", -1)
            path = target.get("path")
            require(0 <= node_index < len(nodes), "animation channel has invalid target node")
            require(path in {"translation", "rotation", "scale", "weights"},
                    "animation channel has invalid target path")
            target_key = (node_index, path)
            require(target_key not in seen_targets,
                    f"animation has duplicate channels for node {node_index} path {path}")
            seen_targets.add(target_key)
            output_accessor = accessors[samplers[sampler_index]["output"]]
            expected_type = "VEC4" if path == "rotation" else "SCALAR" if path == "weights" else "VEC3"
            require(output_accessor.get("type") == expected_type,
                    f"animation channel for {path} must output {expected_type}")
            if path == "rotation":
                rotation_values = read_float_accessor(samplers[sampler_index]["output"])
                require(len(rotation_values) % 4 == 0,
                        "rotation output must contain quaternion VEC4 samples")
                for offset in range(0, len(rotation_values), 4):
                    length = math.sqrt(sum(value * value
                                           for value in rotation_values[offset:offset + 4]))
                    require(abs(length - 1.0) <= 1e-3,
                            f"animation rotation quaternion is not normalized (length={length})")

    total_channels = sum(len(animation.get("channels", [])) for animation in animations)
    require(total_channels == 78,
            f"avatar must have 78 animation channels, found {total_channels}")

    print(
        f"glTF OK: {len(nodes)} nodes, {len(meshes)} meshes, {len(materials)} materials, "
        f"{len(animations)} animations, {total_channels} channels, "
        f"{sum(map(len, decoded))} embedded bytes"
    )


if __name__ == "__main__":
    try:
        if len(sys.argv) != 2:
            raise ValueError("usage: validate_mana_gltf.py <avatar.gltf>")
        main(sys.argv[1])
    except Exception as error:
        print(f"glTF validation failed: {error}", file=sys.stderr)
        sys.exit(1)
