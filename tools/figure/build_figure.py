# /// script
# requires-python = ">=3.12"
# dependencies = ["pillow==12.0.0"]
# ///
"""Convert the CC0 Mesh2Motion mannequin and its clips into the app's demo-figure asset.

Usage: uv run tools/figure/build_figure.py
Reads tools/figure/source/mannequin.glb and tools/figure/source/clips/*.glb
(clips decoded from meshopt first: `npx @gltf-transform/cli copy in.glb out.glb`).
Writes app/src/main/assets/figure/mannequin.bin. The layout is read by
com.activetrainer.game.figure.FigureAsset; bump VERSION in both when it changes.
"""

import io
import json
import struct
import sys
from pathlib import Path

from PIL import Image

VERSION = 1
CLIP_FPS = 30.0
ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "tools/figure/source"
OUT = ROOT / "app/src/main/assets/figure/mannequin.bin"

COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}
FORMATS = {5120: "b", 5121: "B", 5122: "h", 5123: "H", 5125: "I", 5126: "f"}
NORMALIZE = {"b": 127.0, "B": 255.0, "h": 32767.0, "H": 65535.0}


def fail(message: str) -> None:
    print(f"build_figure: {message}", file=sys.stderr)
    sys.exit(1)


def load_glb(path: Path):
    data = path.read_bytes()
    if data[:4] != b"glTF":
        fail(f"{path} is not a GLB file")
    json_len = struct.unpack_from("<I", data, 12)[0]
    doc = json.loads(data[20 : 20 + json_len])
    if "EXT_meshopt_compression" in doc.get("extensionsRequired", []):
        fail(f"{path} is meshopt-compressed; decode it with gltf-transform copy first")
    bin_start = 20 + json_len + 8
    return doc, data[bin_start:]


def accessor(doc, blob, index):
    acc = doc["accessors"][index]
    view = doc["bufferViews"][acc["bufferView"]]
    fmt = FORMATS[acc["componentType"]]
    width = COMPONENTS[acc["type"]]
    size = struct.calcsize(fmt)
    stride = view.get("byteStride", size * width)
    start = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    out = []
    for i in range(acc["count"]):
        item = struct.unpack_from(f"<{width}{fmt}", blob, start + i * stride)
        if acc.get("normalized"):
            item = tuple(max(v / NORMALIZE[fmt], -1.0) for v in item)
        out.append(item if width > 1 else item[0])
    return out


def palette(doc, blob):
    material = doc["materials"][0]
    texture = doc["textures"][material["pbrMetallicRoughness"]["baseColorTexture"]["index"]]
    image = doc["images"][texture["source"]]
    view = doc["bufferViews"][image["bufferView"]]
    start = view.get("byteOffset", 0)
    return Image.open(io.BytesIO(blob[start : start + view["byteLength"]])).convert("RGB")


def sample(track_times, track_values, t, quaternion):
    if t <= track_times[0]:
        return track_values[0]
    if t >= track_times[-1]:
        return track_values[-1]
    hi = next(i for i, time in enumerate(track_times) if time >= t)
    lo = hi - 1
    f = (t - track_times[lo]) / (track_times[hi] - track_times[lo])
    a, b = track_values[lo], track_values[hi]
    if quaternion and sum(x * y for x, y in zip(a, b)) < 0:
        b = tuple(-v for v in b)
    mixed = tuple(x + (y - x) * f for x, y in zip(a, b))
    if quaternion:
        norm = sum(v * v for v in mixed) ** 0.5
        mixed = tuple(v / norm for v in mixed)
    return mixed


def main() -> None:
    doc, blob = load_glb(SOURCE / "mannequin.glb")
    skin = doc["skins"][0]
    joints = skin["joints"]
    nodes = doc["nodes"]
    bone_of_node = {node: i for i, node in enumerate(joints)}
    parent_of_node = {child: n for n, node in enumerate(nodes) for child in node.get("children", [])}
    names = [nodes[n]["name"] for n in joints]
    inverse_bind = accessor(doc, blob, skin["inverseBindMatrices"])

    out = io.BytesIO()
    out.write(b"ATFG")
    out.write(struct.pack("<II", VERSION, len(joints)))
    for bone, node_index in enumerate(joints):
        node = nodes[node_index]
        parent = parent_of_node.get(node_index)
        if parent is not None and parent not in bone_of_node:
            ancestor = nodes[parent]
            if any(k in ancestor for k in ("translation", "rotation", "scale", "matrix")):
                fail(f"bone {node['name']} has a transformed non-bone parent {ancestor.get('name')}")
            parent = None
        name = node["name"].encode()
        out.write(struct.pack("<B", len(name)) + name)
        out.write(struct.pack("<h", bone_of_node[parent] if parent is not None else -1))
        out.write(struct.pack("<3f", *node.get("translation", (0.0, 0.0, 0.0))))
        out.write(struct.pack("<4f", *node.get("rotation", (0.0, 0.0, 0.0, 1.0))))
        out.write(struct.pack("<3f", *node.get("scale", (1.0, 1.0, 1.0))))
        out.write(struct.pack("<16f", *inverse_bind[bone]))

    primitive = doc["meshes"][0]["primitives"][0]
    attrs = primitive["attributes"]
    positions = accessor(doc, blob, attrs["POSITION"])
    normals = accessor(doc, blob, attrs["NORMAL"])
    uvs = accessor(doc, blob, attrs["TEXCOORD_0"])
    skin_joints = accessor(doc, blob, attrs["JOINTS_0"])
    weights = accessor(doc, blob, attrs["WEIGHTS_0"])
    indices = accessor(doc, blob, primitive["indices"])
    image = palette(doc, blob)
    rings = 0
    out.write(struct.pack("<I", len(positions)))
    for i, position in enumerate(positions):
        u, v = uvs[i]
        r, g, b = image.getpixel((min(int(u * image.width), image.width - 1), min(int(v * image.height), image.height - 1)))
        ring = 1 if b > r else 0
        rings += ring
        total = sum(weights[i]) or 1.0
        out.write(struct.pack("<3f3f", *position, *normals[i]))
        out.write(struct.pack("<4B", *skin_joints[i]))
        out.write(struct.pack("<4f", *(w / total for w in weights[i])))
        out.write(struct.pack("<B", ring))
    out.write(struct.pack("<I", len(indices)))
    out.write(struct.pack(f"<{len(indices)}H", *indices))

    clip_files = sorted((SOURCE / "clips").glob("*.glb"))
    out.write(struct.pack("<I", len(clip_files)))
    pelvis = names.index("pelvis")
    for path in clip_files:
        clip_doc, clip_blob = load_glb(path)
        animation = clip_doc["animations"][0]
        tracks = {}
        end = 0.0
        for channel in animation["channels"]:
            target = channel["target"]
            bone_name = clip_doc["nodes"][target["node"]].get("name")
            if bone_name not in names or target["path"] not in ("rotation", "translation"):
                continue
            sampler = animation["samplers"][channel["sampler"]]
            times = accessor(clip_doc, clip_blob, sampler["input"])
            values = accessor(clip_doc, clip_blob, sampler["output"])
            tracks[(bone_name, target["path"])] = (times, values)
            end = max(end, times[-1])
        frame_count = max(2, round(end * CLIP_FPS) + 1)
        name = path.stem.encode()
        out.write(struct.pack("<B", len(name)) + name)
        out.write(struct.pack("<fI", CLIP_FPS, frame_count))
        rest_pelvis = nodes[joints[pelvis]].get("translation", (0.0, 0.0, 0.0))
        for frame in range(frame_count):
            t = frame / CLIP_FPS
            track = tracks.get(("pelvis", "translation"))
            out.write(struct.pack("<3f", *(sample(*track, t, False) if track else rest_pelvis)))
            for bone, node_index in enumerate(joints):
                track = tracks.get((names[bone], "rotation"))
                rest = nodes[node_index].get("rotation", (0.0, 0.0, 0.0, 1.0))
                out.write(struct.pack("<4f", *(sample(*track, t, True) if track else rest)))
        print(f"clip {path.stem}: {frame_count} frames")

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_bytes(out.getvalue())
    print(f"{OUT.relative_to(ROOT)}: {len(joints)} bones, {len(positions)} vertices ({rings} ring), "
          f"{len(indices) // 3} triangles, {len(clip_files)} clips, {OUT.stat().st_size} bytes")


if __name__ == "__main__":
    main()
