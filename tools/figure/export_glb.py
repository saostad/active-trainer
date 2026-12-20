"""Pack the Android mesh and the Kotlin solver's motions into a standalone glTF 2.0 library."""

import io
import json
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODEL = ROOT / "app/src/main/assets/figure/mannequin.bin"
MOTIONS = ROOT / "app/build/figure/motions.bin"
LIBRARY = ROOT / "models/athlete.glb"


def read(stream, fmt):
    return struct.unpack(fmt, stream.read(struct.calcsize(fmt)))


def chunk(kind, data, pad=b"\0"):
    data += pad * (-len(data) % 4)
    return struct.pack("<I4s", len(data), kind) + data


class Library:
    def __init__(self):
        self.blob = bytearray()
        self.doc = {
            "asset": {"version": "2.0", "generator": "Active Trainer", "copyright": "MakeHuman / MPFB2 and Mesh2Motion source assets CC0"},
            "scene": 0, "nodes": [], "animations": [], "accessors": [], "bufferViews": [],
        }

    def accessor(self, rows, kind, component=5126, bounds=False):
        rows = list(rows)
        code = {5126: "f", 5123: "H", 5121: "B"}[component]
        fmt = struct.Struct(f"<{len(rows[0])}{code}")
        data = b"".join(fmt.pack(*row) for row in rows)
        self.blob.extend(bytes(-len(self.blob) % 4))
        views = self.doc["bufferViews"]
        entry = dict(bufferView=len(views), componentType=component, type=kind, count=len(rows))
        views.append(dict(buffer=0, byteOffset=len(self.blob), byteLength=len(data)))
        self.blob.extend(data)
        if bounds:
            entry.update(min=list(map(min, zip(*rows))), max=list(map(max, zip(*rows))))
        self.doc["accessors"].append(entry)
        return len(self.doc["accessors"]) - 1

    def mesh(self, stream):
        if read(stream, "<4sI") != (b"ATFG", 2):
            raise ValueError("Expected an ATFG v2 mannequin")
        count, = read(stream, "<I")
        nodes = self.doc["nodes"]
        parents, inverse = [], []
        for _ in range(count):
            name = stream.read(read(stream, "<B")[0]).decode()
            parents.append(read(stream, "<h")[0])
            nodes.append(dict(name=name, translation=list(read(stream, "<3f")),
                              rotation=list(read(stream, "<4f")), scale=list(read(stream, "<3f"))))
            inverse.append(read(stream, "<16f"))
        for i, parent in enumerate(parents):
            if parent >= 0:
                nodes[parent].setdefault("children", []).append(i)
        root = parents.index(-1)
        self.doc["skins"] = [dict(joints=list(range(count)), skeleton=root,
                                  inverseBindMatrices=self.accessor(inverse, "MAT4"))]
        self.doc["scenes"] = [dict(nodes=[root, count])]
        nodes.append(dict(name="Athlete", mesh=0, skin=0))
        vertices = [read(stream, "<6f4B4f3B") for _ in range(read(stream, "<I")[0])]
        # Linear vertex colors preserve the clothing and baked occlusion without external textures.
        colors = [(0.57, 0.59, 0.62), (0.022, 0.026, 0.036), (0.07, 0.08, 0.11)]
        attrs = {
            "POSITION": self.accessor((v[:3] for v in vertices), "VEC3", bounds=True),
            "NORMAL": self.accessor((v[3:6] for v in vertices), "VEC3"),
            "JOINTS_0": self.accessor((tuple(j if w else 0 for j, w in zip(v[6:10], v[10:14])) for v in vertices), "VEC4", 5121),
            "WEIGHTS_0": self.accessor((v[10:14] for v in vertices), "VEC4"),
            "COLOR_0": self.accessor((tuple(c * v[15] / 255 for c in colors[v[14]]) for v in vertices), "VEC3"),
        }
        indices = self.accessor((read(stream, "<H") for _ in range(read(stream, "<I")[0])), "SCALAR", 5123)
        for index in attrs.values():
            self.doc["bufferViews"][self.doc["accessors"][index]["bufferView"]]["target"] = 34962
        self.doc["bufferViews"][self.doc["accessors"][indices]["bufferView"]]["target"] = 34963
        self.doc["materials"] = [dict(name="Studio", pbrMetallicRoughness=dict(metallicFactor=0, roughnessFactor=0.78))]
        self.doc["meshes"] = [dict(primitives=[dict(attributes=attrs, indices=indices, material=0)])]

    def motions(self, stream):
        nodes = self.doc["nodes"]
        hips = next(i for i, node in enumerate(nodes) if node["name"] == "pelvis")
        fmt = f">{4 * len(nodes)}f"  # time, pelvis XYZ, then one XYZW per bone
        while prefix := stream.read(2):
            name = stream.read(struct.unpack(">H", prefix)[0]).decode("ascii")
            frames = [read(stream, fmt) for _ in range(read(stream, ">I")[0])]
            timelines = {}
            channels, samplers = [], []

            def track(node, path, values, kind):
                if all(value == values[0] for value in values):
                    if list(values[0]) == nodes[node][path]:
                        return
                    values = values[:1]
                if len(values) not in timelines:
                    times = ((f[0],) for f in frames[:len(values)])
                    timelines[len(values)] = self.accessor(times, "SCALAR", bounds=True)
                timeline = timelines[len(values)]
                channels.append(dict(sampler=len(samplers), target=dict(node=node, path=path)))
                samplers.append(dict(input=timeline, output=self.accessor(values, kind)))

            track(hips, "translation", [f[1:4] for f in frames], "VEC3")
            for i in range(len(nodes) - 1):
                start = 4 + i * 4
                track(i, "rotation", [f[start:start + 4] for f in frames], "VEC4")
            self.doc["animations"].append(dict(name=name, channels=channels, samplers=samplers))

    def retain_archived(self, previous):
        """Carry forward tracks whose exercises were removed. Never silently rebind them to a different rig."""
        header = read(previous, "<4sII")
        if header[:2] != (b"glTF", 2):
            raise ValueError("Invalid existing model library")
        old = json.loads(previous.read(read(previous, "<I4x")[0]))
        data = previous.read(read(previous, "<I4x")[0])
        active = {a["name"] for a in self.doc["animations"]}
        remap = {}
        for action in old["animations"]:
            if action["name"] in active:
                continue
            if old["nodes"] != self.doc["nodes"]:
                raise ValueError(f"Rig changed. Retarget archived action {action['name']} before replacing the library")
            for sampler in action["samplers"]:
                for key in ("input", "output"):
                    index = sampler[key]
                    if index not in remap:
                        acc = old["accessors"][index]
                        view = old["bufferViews"][acc["bufferView"]]
                        start, size = view["byteOffset"], view["byteLength"]
                        if start + size > len(data):
                            raise ValueError(f"Truncated archived action {action['name']}")
                        remap[index] = len(self.doc["accessors"])
                        self.doc["accessors"].append(dict(acc, bufferView=len(self.doc["bufferViews"])))
                        self.doc["bufferViews"].append(dict(view, byteOffset=len(self.blob)))
                        self.blob.extend(data[start:start + size])
                    sampler[key] = remap[index]
            self.doc["animations"].append(action)
            print("Retained archived motion", action["name"])

    def pack(self):
        self.doc["buffers"] = [dict(byteLength=len(self.blob))]
        metadata = json.dumps(self.doc, separators=(",", ":"), allow_nan=False).encode()
        body = chunk(b"JSON", metadata, b" ") + chunk(b"BIN\0", self.blob)
        return struct.pack("<4sII", b"glTF", 2, len(body) + 12) + body


if __name__ == "__main__":
    library = Library()
    library.mesh(io.BytesIO(MODEL.read_bytes()))
    library.motions(io.BytesIO(MOTIONS.read_bytes()))
    if LIBRARY.exists():
        library.retain_archived(io.BytesIO(LIBRARY.read_bytes()))
    LIBRARY.parent.mkdir(parents=True, exist_ok=True)
    temporary = LIBRARY.with_suffix(".glb.tmp")
    temporary.write_bytes(library.pack())
    temporary.replace(LIBRARY)
    print(f"Wrote {LIBRARY} with {len(library.doc['animations'])} actions")
