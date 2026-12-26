"""Render the coach on a computer with the app's own shaders and skinning, to check a build before it goes on a phone.

    ./gradlew :app:sampleFigureMotions -PfigureCoach=woman    # once, for the poses
    uv run --with moderngl --with numpy --with pillow tools/figure/preview.py out.png \
        --coach woman --shoes workout.SQUATS@0.5 yoga.TREE_LEFT@0

Each shot is a motion's name (or `rest`) and how far through it is (0..1). See --help for the camera and the outfit.
"""

import argparse
import math
import struct
from pathlib import Path

import moderngl
import numpy as np
from PIL import Image

from athlete_parts import COACHES, LAYERS, LEGGINGS, OUT_DIR, ROOT, SHORTS

MOTIONS = ROOT / "app/build/figure"
ROUNDS, STEP = 10, 0.5  # FigureSkin.ROUNDS and STEP
KEY = np.array([-0.420, 0.640, 0.643])
SHADOW = 1024


class Model:
    def __init__(self, path):
        data = path.read_bytes()
        at = 0

        def read(fmt):
            nonlocal at
            out = struct.unpack_from("<" + fmt, data, at)
            at += struct.calcsize("<" + fmt)
            return out

        magic, version, bones = read("4sII")
        if (magic, version) != (b"ATFG", 4):
            raise ValueError(f"{path} is not an ATFG 4 figure")
        self.names, self.parents, self.rest, self.inverse = [], [], [], []
        for _ in range(bones):
            self.names.append(read(f"{read('B')[0]}s")[0].decode())
            self.parents.append(read("h")[0])
            self.rest.append(read("10f")[:3])
            self.inverse.append(np.array(read("16f")).reshape(4, 4).T)
        count, = read("I")
        row = np.dtype([("p", "<3f4"), ("n", "<3f4"), ("t", "<2f4"), ("j", "4u1"), ("w", "<4f4"), ("kind", "u1"), ("ao", "u1"),
                        ("fibre", "u1"), ("colour", "3u1"), ("twin", "<u2"), ("relax", "u1")])
        self.v = np.frombuffer(data, row, count, at)
        at += row.itemsize * count
        sizes = read(f"{len(LAYERS) + 1}I")
        self.layers = {}
        for name, size in zip([*LAYERS, "hair"], sizes):
            self.layers[name] = np.frombuffer(data, "<u2", size, at).reshape(-1, 3).astype(int)
            at += size * 2
        self.solid = np.concatenate([self.layers[n] for n in LAYERS])
        self._prepare()

    def _prepare(self):
        v = self.v
        t = v["twin"][self.solid].astype(int)
        edges = np.concatenate([t[:, [0, 1]], t[:, [1, 2]], t[:, [2, 0]]])
        edges = np.unique(np.concatenate([edges, edges[:, ::-1]]), axis=0)
        edges = edges[edges[:, 0] != edges[:, 1]]
        soft = v["relax"] > 0
        self.edges = edges[soft[edges[:, 0]]]
        self.degree = np.maximum(np.bincount(self.edges[:, 0], minlength=len(v)), 1)
        self.first = np.full(len(v), -1)
        self.first[self.edges[::-1, 0]] = self.edges[::-1, 1]
        self.soft = np.flatnonzero(soft & (v["twin"] == np.arange(len(v))) & (self.first >= 0))
        self.triangles = t
        smooth, frames = self._relaxed(v["p"].astype(float))
        s = self.soft
        self.relief = np.einsum("vij,vj->vi", frames, v["p"][s] - smooth[s])
        self.relief_normal = np.einsum("vij,vj->vi", frames, v["n"][s])

    def _relaxed(self, p):
        p = p.copy()
        r = self.v["relax"][self.soft][:, None] / 255 * STEP
        for _ in range(ROUNDS):
            near = np.stack([np.bincount(self.edges[:, 0], p[self.edges[:, 1], k], len(p)) for k in range(3)], 1) / self.degree[:, None]
            p[self.soft] += (near[self.soft] - p[self.soft]) * r
        a, b, c = (p[self.triangles[:, i]] for i in range(3))
        face = np.cross(b - a, c - a)
        n = np.zeros_like(p)
        for i in range(3):
            np.add.at(n, self.triangles[:, i], face)
        n = unit(n[self.soft])
        along = p[self.first[self.soft]] - p[self.soft]
        t = unit(along - n * (along * n).sum(1, keepdims=True))
        return p, np.stack([t, np.cross(n, t), n], 1)

    def skin(self, pelvis=None, turns=None):
        """Every vertex and normal with the bones turned by [turns] (x, y, z, w each)."""
        world = {}

        def place(i):
            if i not in world:
                m = np.eye(4)
                m[:3, 3] = self.rest[i] if pelvis is None or self.names[i] != "pelvis" else pelvis
                if turns is not None:
                    m[:3, :3] = matrix(turns[i])
                world[i] = place(self.parents[i]) @ m if self.parents[i] >= 0 else m
            return world[i]

        placed = [place(i) for i in range(len(self.names))]
        bones = np.array([w @ i for w, i in zip(placed, self.inverse)])
        v = self.v
        m = np.einsum("vk,vkij->vij", v["w"], bones[v["j"]])
        p = np.einsum("vij,vj->vi", m[:, :3, :3], v["p"]) + m[:, :3, 3]
        n = unit(np.einsum("vij,vj->vi", m[:, :3, :3], v["n"]))
        smooth, frames = self._relaxed(p)
        p[self.soft] = smooth[self.soft] + np.einsum("vij,vi->vj", frames, self.relief)
        n[self.soft] = np.einsum("vij,vi->vj", frames, self.relief_normal)
        return p[v["twin"]], n[v["twin"]], np.array([w[:3, 3] for w in placed])


def unit(a):
    return a / np.maximum(np.linalg.norm(a, axis=-1, keepdims=True), 1e-12)


def matrix(q):
    x, y, z, w = q
    return np.array([[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                     [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                     [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]])


def motions(coach, bones, wanted):
    """The frames of the [wanted] motions, as ExportMotions.kt writes them for the [coach]'s body."""
    found = {}
    with (MOTIONS / f"motions_{coach}.bin").open("rb") as f:
        while prefix := f.read(2):
            name = f.read(struct.unpack(">H", prefix)[0]).decode()
            count, = struct.unpack(">I", f.read(4))
            size = 4 * 4 * (bones + 1)
            if name in wanted:
                found[name] = np.frombuffer(f.read(size * count), ">f4").reshape(count, -1)
            else:
                f.seek(size * count, 1)
    if missing := set(wanted) - found.keys():
        raise SystemExit(f"No such motion: {', '.join(sorted(missing))}")
    return found


class Studio:
    def __init__(self, coach, model):
        self.gl = gl = moderngl.create_standalone_context(backend="egl")
        self.model = model
        shader = {n: (OUT_DIR / n).read_text() for n in ("figure.vert", "figure.frag", "shadow.vert", "shadow.frag")}
        self.shadow = gl.program(shader["shadow.vert"], shader["shadow.frag"])
        self.solid = gl.program(shader["figure.vert"], shader["figure.frag"])
        self.hair = gl.program(shader["figure.vert"], shader["figure.frag"].replace("\n", "\n#define STRANDS\n", 1))
        self.pictures = []
        for name in ("skin", "skin_normal", "parts", "wear", "wear_normal"):
            image = Image.open(OUT_DIR / coach / f"{name}.webp").convert("RGBA")
            picture = gl.texture(image.size, 4, image.tobytes())
            picture.build_mipmaps()
            picture.anisotropy = 4
            self.pictures.append(picture)
        self.depth = gl.depth_texture((SHADOW, SHADOW))
        self.depth.compare_func = "<="
        self.depth.repeat_x = self.depth.repeat_y = False
        self.light = gl.framebuffer(depth_attachment=self.depth)

    def shoot(self, p, n, layers, size, lens, tint):
        gl, v = self.gl, self.model.v
        rows = np.concatenate([p, n, v["t"], tint, (v["ao"] / 255)[:, None], np.zeros((len(v), 1)), v["kind"][:, None]], 1).astype("f4")
        vbo = gl.buffer(rows.tobytes())
        solid = gl.buffer(np.concatenate([self.model.layers[k] for k in layers]).astype("i4").tobytes())
        strands = gl.buffer(self.model.layers["hair"].astype("i4").tobytes())
        light = unit(KEY)
        across = unit(np.cross([0, 1, 0], light))
        axes = np.stack([across, np.cross(light, across), -light])
        seen = p @ axes.T
        lo, hi = seen.min(0) - 0.02, seen.max(0) + 0.02
        m = np.eye(4)
        m[:3, :3] = axes * (2 / (hi - lo))[:, None]
        m[:3, 3] = -(lo + hi) / (hi - lo)
        m = m.T.astype("f4").tobytes()
        gl.enable(moderngl.DEPTH_TEST)
        gl.disable(moderngl.CULL_FACE | moderngl.BLEND)
        self.light.use()
        self.light.clear(depth=1)
        self.shadow["uShadowFrom"].write(m)
        gl.vertex_array(self.shadow, [(vbo, "3f 48x", 0)], solid).render()

        color = gl.renderbuffer((size, size), 4, samples=4)
        frame = gl.framebuffer([color], gl.depth_renderbuffer((size, size), samples=4))
        frame.use()
        frame.clear(0.055, 0.067, 0.09, 1)
        for i, picture in enumerate([*self.pictures[:3], self.depth, *self.pictures[3:]]):
            picture.use(i)
        for program in (self.solid, self.hair):
            for i, name in enumerate(("uSkin", "uSkinNormal", "uParts", "uShadow", "uWear", "uWearNormal")):
                if name in program:
                    program[name] = i
            program["uShadowFrom"].write(m)
            program["uShadowTexel"] = 1 / SHADOW
            program["uLens"] = lens
            program["uRect"] = (0, 0, size, size)
            program["uDepthRange"] = 3
        layout = (vbo, "3f 3f 2f 4f 3f", 0, 1, 2, 3, 4)
        gl.front_face = "cw"
        gl.enable(moderngl.CULL_FACE)
        gl.vertex_array(self.solid, [layout], solid).render()
        gl.disable(moderngl.CULL_FACE)
        mesh = gl.vertex_array(self.hair, [layout], strands)
        self.hair["uEdges"] = False
        mesh.render()
        gl.enable(moderngl.BLEND)
        gl.blend_func = moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA
        frame.depth_mask = False
        self.hair["uEdges"] = True
        mesh.render()
        flat = gl.simple_framebuffer((size, size))
        gl.copy_framebuffer(flat, frame)
        return Image.frombytes("RGB", (size, size), flat.read())


def main():
    ask = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ask.add_argument("out")
    ask.add_argument("shots", nargs="+")
    ask.add_argument("--coach", choices=COACHES, default="man")
    ask.add_argument("--shoes", action="store_true")
    ask.add_argument("--anatomy", action="store_true", help="what the full anatomy view leaves on")
    ask.add_argument("--yaw", type=float, nargs="+", default=[13])
    ask.add_argument("--pitch", type=float, default=5)
    ask.add_argument("--bone", help="look at this bone instead of the whole figure")
    ask.add_argument("--reach", type=float, default=0.25, help="metres shown either side of --bone")
    ask.add_argument("--size", type=int, default=700)
    ask.add_argument("--columns", type=int, default=4)
    a = ask.parse_args()

    model = Model(OUT_DIR / a.coach / "figure.bin")
    studio = Studio(a.coach, model)
    layers = ["always", "bare" if a.anatomy else "dressed", "shod" if a.shoes and not a.anatomy else "barefoot"]
    shots = [(s.partition("@")[0], float(s.partition("@")[2] or 0)) for s in a.shots]
    frames = motions(a.coach, len(model.names), {n for n, _ in shots if n != "rest"})
    drawn = np.unique(np.concatenate([model.layers[k] for k in layers]))
    tint = np.tile([0.0, 0, 0, 1], (len(model.v), 1))
    tint[np.isin(model.v["kind"], (SHORTS, LEGGINGS))] = [38 / 255, 43 / 255, 54 / 255, 0]
    pictures = []
    for name, when in shots:
        f = None if name == "rest" else frames[name][round(when * (len(frames[name]) - 1))]
        p, n, joints = model.skin() if f is None else model.skin(f[1:4], f[4:].reshape(-1, 4))
        for yaw in a.yaw:
            y, x = math.radians(yaw), math.radians(a.pitch)
            turn = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]]) @ \
                np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
            q, m = p @ turn.T, n @ turn.T
            if a.bone:
                middle, half = joints[model.names.index(a.bone)] @ turn.T, a.reach
            else:
                lo, hi = q[drawn].min(0), q[drawn].max(0)
                middle, half = (lo + hi) / 2, max(hi - lo) * 0.53
            q = q - [0, 0, middle[2]]
            k = a.size / 2 / half
            lens = (a.size / 2 - middle[0] * k, a.size / 2 + middle[1] * k, k)
            pictures.append(studio.shoot(q, m, layers, a.size, lens, tint))
    columns = min(a.columns, len(pictures))
    sheet = Image.new("RGB", (columns * a.size, -(-len(pictures) // columns) * a.size))
    for i, picture in enumerate(pictures):
        sheet.paste(picture, (i % columns * a.size, i // columns * a.size))
    sheet.save(a.out)
    print(f"{a.out}: {len(pictures)} pictures, {len(drawn)} vertices drawn")


if __name__ == "__main__":
    main()
