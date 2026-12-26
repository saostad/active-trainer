"""Build the coaches (figure.bin v4 and their textures) from MakeHuman assets.

    uv run --with pillow --with numpy --with scipy tools/figure/build_textures.py
    blender --background --factory-startup --python-exit-code 1 --python tools/figure/build_athlete.py

Inputs, in tools/figure/source/ (see mpfb/README.md for where each comes from):
  - the MakeHuman hm08 body, its shape targets, game-engine rig and skin weights;
  - photographed skins, hair, eyebrows, eyelashes, eyes, shirts and running shoes;
  - the Mesh2Motion mannequin and clips, retargeted onto our rig.

Outputs in app/src/main/assets/figure/<coach>/:
  - figure.bin (ATFG 4, little-endian): the bones; for each vertex its bind position and normal, texture coordinate,
    four joints and weights, material, occlusion, muscle fibre, flat colour, the vertex it shares its place with, and
    how far skinning is relaxed there; the solid triangles, layer by layer (LAYERS in athlete_parts.py), then the hair;
    and the clips.
It reads the pictures build_textures.py writes there, to give each vertex its flat colour.

The poses were solved on the man's joints. The woman's body is moved onto the same joints, with the shoulders, arms and
hands smaller together, so hands that meet on him meet on her.

The mesh is bound in MakeHuman's own arms-down stance, which the inverse bind matrices turn into the T-pose the pose
solver works from. A raised or lowered arm is then skinned once, straight from the shape the body was sculpted in.
"""

import gzip
import io
import json
import math
import struct
import sys
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Quaternion, Vector
from mathutils.bvhtree import BVHTree
from mathutils.kdtree import KDTree
from mathutils.interpolate import poly_3d_calc

sys.path.insert(0, str(Path(__file__).resolve().parent))
from athlete_parts import *  # noqa: E402,F403

VERSION = 4
CLIP_FPS = 30.0
TARGET_HEIGHT = 1.83

COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}
FORMATS = {5120: "b", 5121: "B", 5122: "h", 5123: "H", 5125: "I", 5126: "f"}
NORMALIZE = {"b": 127.0, "B": 255.0, "h": 32767.0, "H": 65535.0}

# How muscular the skin is, 0..1 of MakeHuman's most: fit, not a bodybuilder. The bones keep the shape at 1.
MUSCLE = 0.75

# How far round, in metres, a sports top evens out the chest.
SUPPORT = 0.032
# The shorts, in metres up the standing body.
WAIST_TOP, HEM = 1.032, 0.690
# How much higher the waistband sits at the back, so a forward bend stays covered.
WAIST_RISE = 0.048
# Where the leggings end above the ankle.
LEGGINGS_END = 0.300


def clamp(v, lo, hi):
    return lo if v < lo else (hi if v > hi else v)


def smoothstep(e0, e1, x):
    t = clamp((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def apply_target(verts, gz_path: Path, weight: float):
    with gzip.open(gz_path, "rt") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split()
            vi = int(parts[0])
            if 0 <= vi < len(verts):
                verts[vi] += Vector((float(parts[1]), float(parts[2]), float(parts[3]))) * weight


def cube_center(verts, vgroups, name: str) -> Vector:
    acc = Vector((0.0, 0.0, 0.0))
    n = 0
    for lo, hi in vgroups[name]:
        for vi in range(lo, hi + 1):
            acc += verts[vi]
            n += 1
    return acc / max(1, n)


def load_glb(path: Path):
    data = path.read_bytes()
    assert data[:4] == b"glTF"
    jlen = struct.unpack_from("<I", data, 12)[0]
    doc = json.loads(data[20 : 20 + jlen])
    return doc, data[20 + jlen + 8 :]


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


def sample_track(times, values, t, is_quat):
    if t <= times[0]:
        return values[0]
    if t >= times[-1]:
        return values[-1]
    hi = next(i for i, tm in enumerate(times) if tm >= t)
    lo = hi - 1
    f = (t - times[lo]) / (times[hi] - times[lo])
    a, b = values[lo], values[hi]
    if is_quat and sum(x * y for x, y in zip(a, b)) < 0:
        b = tuple(-v for v in b)
    mixed = tuple(x + (y - x) * f for x, y in zip(a, b))
    if is_quat:
        n = sum(v * v for v in mixed) ** 0.5
        mixed = tuple(v / n for v in mixed)
    return mixed


def build_bone_list(verts, vgroups, rig_spec):
    """Build the 66-bone UE4 hierarchy matching FigureSkeleton exactly, in MakeHuman Y-up space."""
    # Exact bone ordering (parents before children)
    mpfb_to_name = {k: ("root" if k == "Root" else k) for k in rig_spec.keys()}
    positions = {}
    parents = {}
    for mpfb_name, info in rig_spec.items():
        name = mpfb_to_name[mpfb_name]
        p = info.get("parent") or ""
        parents[name] = mpfb_to_name[p] if p else None
        hcube = info["head"].get("cube_name")
        if hcube and hcube in vgroups:
            positions[name] = cube_center(verts, vgroups, hcube)
        else:
            dp = info["head"]["default_position"]
            # rig JSON default_position is Blender Z-up -> Y-up
            positions[name] = Vector((dp[0] * 10.0, dp[2] * 10.0, -dp[1] * 10.0))

    # Add the 13 leaf-tip bones expected by FigureSkeleton & DemoFigureTest
    leaf_specs = [
        ("head_leaf", "head", "joint-head-2"),
        ("ball_leaf_l", "ball_l", "joint-l-toe-2-4"),
        ("ball_leaf_r", "ball_r", "joint-r-toe-2-4"),
    ]
    finger_map = [
        ("thumb", 1),
        ("index", 2),
        ("middle", 3),
        ("ring", 4),
        ("pinky", 5),
    ]
    for side in ("l", "r"):
        for fname, fidx in finger_map:
            leaf_specs.append((f"{fname}_04_leaf_{side}", f"{fname}_03_{side}", f"joint-{side}-finger-{fidx}-4"))

    for lname, pname, cname in leaf_specs:
        parents[lname] = pname
        positions[lname] = cube_center(verts, vgroups, cname)

    # Topological order
    order = []
    done = set()
    while len(order) < len(parents):
        for name in sorted(parents.keys()):
            if name in done:
                continue
            p = parents[name]
            if p is None or p in done:
                order.append(name)
                done.add(name)

    return order, parents, positions


def compute_tpose_deltas(order, parents, pos):
    """Compute world-space delta rotations for each bone to turn MakeHuman's A-pose into a clean T-pose
    with horizontal arms, palms flat down (-Y), thumbs forward (+Z), and vertical straight legs."""
    deltas = {}  # bone -> Quaternion (world-space rotation applied around bone's world pivot)

    def chain_rot(bone, q_local_world_delta):
        deltas[bone] = q_local_world_delta

    # Helper: compute world-space position & accumulated rotation of a bone given current deltas
    def eval_world():
        wpos = {}
        wrot = {}
        for b in order:
            p = parents[b]
            if p is None:
                wrot[b] = deltas.get(b, Quaternion((1, 0, 0, 0)))
                wpos[b] = pos[b].copy()
            else:
                pr = wrot[p]
                wpos[b] = wpos[p] + pr @ (pos[b] - pos[p])
                wrot[b] = deltas.get(b, Quaternion((1, 0, 0, 0))) @ pr
        return wpos, wrot

    # 1. Straighten legs vertically (keep hip spacing, align thigh & calf straight down -Y)
    for side in ("l", "r"):
        ua = f"thigh_{side}"
        la = f"calf_{side}"
        ft = f"foot_{side}"
        wpos, _ = eval_world()
        v_thigh = (wpos[la] - wpos[ua]).normalized()
        # Only remove slight X splay, keep natural subtle Z posture
        target_thigh = Vector((0.0, -1.0, 0.0))
        q_th = v_thigh.rotation_difference(target_thigh)
        # Gentle 85% straightening so hip silhouette stays anatomical
        chain_rot(ua, Quaternion((1, 0, 0, 0)).slerp(q_th, 0.85))
        wpos, _ = eval_world()
        v_calf = (wpos[ft] - wpos[la]).normalized()
        q_ca = v_calf.rotation_difference(Vector((0.0, -1.0, 0.0)))
        chain_rot(la, q_ca)

    # 2. Arms to horizontal T-pose (+X for _l, -X for _r), palms flat down (-Y), thumbs forward (+Z)
    for side, sx in (("l", 1.0), ("r", -1.0)):
        ua = f"upperarm_{side}"
        la = f"lowerarm_{side}"
        hd = f"hand_{side}"

        # Aim upper arm straight along ±X
        wpos, _ = eval_world()
        v_ua = (wpos[la] - wpos[ua]).normalized()
        chain_rot(ua, v_ua.rotation_difference(Vector((sx, 0.0, 0.0))))

        # Aim forearm straight along ±X
        wpos, _ = eval_world()
        v_la = (wpos[hd] - wpos[la]).normalized()
        q_la_aim = v_la.rotation_difference(Vector((sx, 0.0, 0.0)))
        chain_rot(la, q_la_aim)

        # Twist forearm around ±X so palm faces straight DOWN (-Y) and thumb side faces FORWARD (+Z)!
        wpos, _ = eval_world()
        idx_pos = wpos[f"index_01_{side}"]
        mid_pos = wpos[f"middle_01_{side}"]
        pnk_pos = wpos[f"pinky_01_{side}"]
        f_dir = (mid_pos - wpos[hd]).normalized()
        across = idx_pos - pnk_pos
        thumb_side = (across - f_dir * across.dot(f_dir)).normalized()
        # Match FigureSkeleton's palm formula: f x thumbSide * (+1 for _l, -1 for _r)
        palm = f_dir.cross(thumb_side).normalized() * (1.0 if side == "l" else -1.0)
        # Rotate around axis = (sx, 0, 0) to bring palm to (0, -1, 0)
        axis = Vector((sx, 0.0, 0.0))
        p_perp = (palm - axis * palm.dot(axis)).normalized()
        t_perp = Vector((0.0, -1.0, 0.0))
        ang = math.atan2(axis.dot(p_perp.cross(t_perp)), p_perp.dot(t_perp))
        q_twist = Quaternion(axis, ang)
        chain_rot(la, q_twist @ q_la_aim)

        # Level hand along ±X so fingers point horizontally straight out with palm flat down
        wpos, _ = eval_world()
        f_dir = (wpos[f"middle_01_{side}"] - wpos[hd]).normalized()
        q_hd = f_dir.rotation_difference(Vector((sx, 0.0, 0.0)))
        # Ensure thumb side still faces +Z after leveling
        chain_rot(hd, q_hd)

        # Gently uncurl the 4 fingers slightly so rest hand is crisp & open (keeping thumb natural)
        for fname in ("index", "middle", "ring", "pinky"):
            for seg in (1, 2, 3):
                b = f"{fname}_0{seg}_{side}"
                child = f"{fname}_0{seg + 1}_{side}" if seg < 3 else f"{fname}_04_leaf_{side}"
                wpos, _ = eval_world()
                v_seg = (wpos[child] - wpos[b]).normalized()
                # Flatten Y dip of slightly curled rest fingers toward horizontal plane
                flat = Vector((v_seg.x, v_seg.y * 0.25, v_seg.z)).normalized()
                chain_rot(b, v_seg.rotation_difference(flat))

    return eval_world()


def load_obj(path: Path):
    """Vertices, texture coordinates, and faces as lists of (vertex, texture coordinate)."""
    verts, uvs, faces = [], [], []
    for line in path.read_text().splitlines():
        parts = line.split()
        if not parts:
            continue
        if parts[0] == "v":
            verts.append(Vector(map(float, parts[1:4])))
        elif parts[0] == "vt":
            uvs.append((float(parts[1]), float(parts[2])))
        elif parts[0] == "f":
            corners = [p.split("/") for p in parts[1:]]
            faces.append([(int(c[0]) - 1, int(c[1]) - 1 if len(c) > 1 and c[1] else -1) for c in corners])
    return verts, uvs, faces


def fit_part(name: str, body):
    """
    A MakeHuman part (hair, a shirt...) fitted to the [body]: each vertex rides three of the body's, plus an offset.
    Returns its vertices, texture coordinates, faces, and the body vertices each one rides with their shares.
    """
    lines = (PARTS_DIR / f"{name}.mhclo").read_text(errors="replace").splitlines()
    scale, rows, reading = {}, [], False
    for line in lines:
        parts = line.split()
        if not parts or line.startswith("#"):
            continue
        if parts[0] in ("x_scale", "y_scale", "z_scale"):
            axis = "xyz".index(parts[0][0])
            scale[axis] = abs(body[int(parts[1])][axis] - body[int(parts[2])][axis]) / float(parts[3])
        elif parts[0] == "verts":
            reading = True
        elif reading and parts[0].lstrip("-").isdigit():
            rows.append(parts)
        elif parts[0] == "delete_verts":
            reading = False
    verts, rides = [], []
    for row in rows:
        if len(row) == 1:
            verts.append(body[int(row[0])].copy())
            rides.append([(int(row[0]), 1.0)])
            continue
        i, w, d = [int(v) for v in row[:3]], [float(v) for v in row[3:6]], [float(v) for v in row[6:9]]
        at = body[i[0]] * w[0] + body[i[1]] * w[1] + body[i[2]] * w[2]
        verts.append(at + Vector((d[0] * scale[0], d[1] * scale[1], d[2] * scale[2])))
        rides.append(list(zip(i, w)))
    own, uvs, faces = load_obj(PARTS_DIR / f"{name}.obj")
    if len(own) != len(verts):
        raise ValueError(f"{name}: {len(verts)} fitted vertices for {len(own)} in the model")
    return verts, uvs, faces, rides


def shape_body(base, face_mix, muscle=1.0):
    """The base mesh with the athletic shape; [face_mix] weighs the three face types, [muscle] how muscular it is."""
    verts = [v.copy() for v in base]
    for kind, weight in zip(("african", "asian", "caucasian"), face_mix):
        apply_target(verts, MPFB_DIR / f"{kind}_male.target.gz", weight)
    apply_target(verts, MPFB_DIR / "maxmuscle_lean.target.gz", 0.85 * muscle)
    apply_target(verts, MPFB_DIR / "maxmuscle_avg.target.gz", 0.15 * muscle)
    apply_target(verts, MPFB_DIR / "ideal_props.target.gz", 0.90)
    return verts


class Rigid:
    """A bone's move from the bind stance to the T-pose."""

    def __init__(self, turn, bind, rest):
        self.turn, self.bind, self.rest = turn, bind, rest

    def __call__(self, p):
        return self.rest + self.turn @ (p - self.bind)

    def inverse_bind(self):
        """Column-major: bind space to the bone's own frame, whose rest rotation is the identity."""
        m = self.turn.to_matrix()
        t = -(m @ self.bind)
        return (m[0][0], m[1][0], m[2][0], 0.0, m[0][1], m[1][1], m[2][1], 0.0, m[0][2], m[1][2], m[2][2], 0.0, *t, 1.0)


def split_chain(bm, layer, order, parents, frames, bone_idx, first, end, names):
    """Cuts the bone [first] into equal lengths so a twist along it is shared, as the skin of a real limb shares it."""
    chain = [first] + names
    base = frames[first]
    axis = frames[end].bind - base.bind
    rest_axis = frames[end].rest - base.rest
    for i, name in enumerate(names, 1):
        parents[name] = chain[i - 1]
        frames[name] = Rigid(base.turn, base.bind + axis * (i / len(chain)), base.rest + rest_axis * (i / len(chain)))
        bone_idx[name] = len(order)
        order.append(name)
    parents[end] = chain[-1]
    for v in bm.verts:
        dv = v[layer]
        weight = dv.get(bone_idx[first], 0.0)
        if weight:
            along = (v.co - base.bind).dot(axis) / axis.length_squared
            position = clamp(along * len(chain) - 0.5, 0.0, len(chain) - 1)
            for i, name in enumerate(chain):
                share = weight * max(0.0, 1.0 - abs(position - i))
                if share > 0 or name == first:
                    dv[bone_idx[name]] = share


def support(verts, tpos):
    """
    The chest as a sports top holds it: one smooth, firm shape under everything worn over it. How far forward each point
    stands becomes the mean of the skin within a few [SUPPORT] metres, each point counting for the skin it stands for.
    """
    front = []
    for v in verts.values():
        x, y, z = v[tpos]
        if 1.02 < y < 1.50 and abs(x) < 0.24 and v.normal.z > 0:
            front.append((v, v.co.copy(), sum(f.calc_area() for f in v.link_faces) * v.normal.z))
    for v, p, _ in front:
        x, y, z = v[tpos]
        share = smoothstep(1.12, 1.19, y) * smoothstep(1.46, 1.38, y) * smoothstep(0.19, 0.14, abs(x)) * smoothstep(-0.02, 0.03, z)
        if share > 0:
            near = [(q.z, area * math.exp(-((q.x - p.x) ** 2 + (q.y - p.y) ** 2) / (2 * SUPPORT ** 2))) for _, q, area in front]
            v.co.z += (sum(z * w for z, w in near) / sum(w for _, w in near) - p.z) * share


def free_the_ribs(bm, layer, frames, bone_idx):
    """
    Takes the arm's pull off the skin far from its axis, so a raised arm draws the armpit up and leaves the ribs where
    they are; the rest of each vertex's bones share it.
    """
    for side in ("l", "r"):
        arm, start = bone_idx[f"upperarm_{side}"], frames[f"upperarm_{side}"].bind
        axis = (frames[f"lowerarm_{side}"].bind - start).normalized()
        for v in bm.verts:
            dv = v[layer]
            weight = dv.get(arm, 0.0)
            away = v.co - start
            keep = 1.0 - smoothstep(0.06, 0.11, (away - axis * away.dot(axis)).length)
            others = [(b, w) for b, w in dv.items() if b != arm]
            total = sum(w for _, w in others)
            if weight and keep < 1 and total > 0:
                dv[arm] = weight * keep
                for b, w in others:
                    dv[b] = w * (1 - weight * keep) / total


def seat_the_waist(bm, layer, tpos, bone_idx):
    """
    Binds the skin under a waistband to the pelvis alone, so shorts stay up when a thigh folds, and lets the seat stay
    with the pelvis further down than the lap does, so it keeps its roundness.
    """
    pelvis, thighs = bone_idx["pelvis"], (bone_idx["thigh_l"], bone_idx["thigh_r"])
    for v in bm.verts:
        dv = v[layer]
        behind = smoothstep(0.0, -0.06, v[tpos].z)
        seat = smoothstep(0.925 - 0.105 * behind, 0.985, v[tpos].y)
        band = smoothstep(1.10, 1.06, v[tpos].y) * behind
        for b, share in ((thighs[0], seat), (thighs[1], seat), (bone_idx["spine_01"], band)):
            if share and dv.get(b, 0.0):
                dv[pelvis] = dv.get(pelvis, 0.0) + dv[b] * share
                dv[b] *= 1 - share


def worn_height(p):
    """The height of [p] (T-pose) as the shorts count it: their waist runs higher at the back."""
    return p.y - WAIST_RISE * smoothstep(0.03, -0.09, p.z) * smoothstep(0.80, 0.98, p.y)


class Cloth:
    """The mesh every garment is added to, with what its faces and vertices carry."""

    def __init__(self, bm, order, frames):
        self.bm, self.order, self.frames = bm, order, frames
        self.weights = bm.verts.layers.deform.new()
        self.rest = bm.verts.layers.float_vector.new("rest")  # where the vertex lies in the T-pose
        self.uv = bm.loops.layers.uv.new("uv")
        self.kind = bm.faces.layers.int.new("kind")
        self.layer = bm.faces.layers.int.new("layer")

    def to_rest(self, p, weights):
        return sum((self.frames[self.order[b]](p) * w for b, w in weights.items()), Vector())

    def main_bone(self, v):
        dv = v[self.weights]
        return self.order[max(dv.items(), key=lambda kv: kv[1])[0]] if dv else None

    def skin(self):
        return [f for f in self.bm.faces if f[self.kind] == SKIN]


def shell(c, zone, limits, slack, kind, layer, turn_in, snug=24, even=0):
    """
    Lays a tight garment over the skin of the bones in [zone], where every one of [limits] (T-pose place to metres
    inside) is positive. It stands [slack] off the skin, spans the hollows of the body, and its edges turn in to the
    skin by [turn_in]. [even] rounds of smoothing take the body's fine shapes out of the cloth first. Returns the skin
    faces well under it.
    """
    bm = c.bm

    def worn(v):
        return c.main_bone(v) in zone

    for limit in limits:
        # Cut where the garment ends, in the T-pose, where the limbs hang straight.
        skin = {v for f in c.skin() for v in f.verts if worn(v)}
        inside = {v: limit(v[c.rest]) for v in skin}
        edges = [e for e in bm.edges if e.verts[0] in skin and e.verts[1] in skin and inside[e.verts[0]] * inside[e.verts[1]] < -1e-9]
        cut = [v for v, d in inside.items() if abs(d) < 1e-5]
        for e in edges:
            a, b = e.verts
            t = clamp(inside[a] / (inside[a] - inside[b]), 0.001, 0.999)
            _, made = bmesh.utils.edge_split(e, a, t)
            cut.append(made)
        bmesh.ops.connect_verts(bm, verts=list(set(cut)))
    bmesh.ops.triangulate(bm, faces=bm.faces[:])
    bm.normal_update()

    def depth(p):
        return min(limit(p) for limit in limits)

    def middle(f):
        return sum((v[c.rest] for v in f.verts), Vector()) / len(f.verts)

    cover = [f for f in c.skin() if all(worn(v) for v in f.verts) and depth(middle(f)) > 0]
    made = bmesh.ops.duplicate(bm, geom=list({v for f in cover for v in f.verts}) + list({e for f in cover for e in f.edges}) + cover)
    twin = made["vert_map"]
    faces = [g for g in made["geom"] if isinstance(g, bmesh.types.BMFace)]
    cloth = [g for g in made["geom"] if isinstance(g, bmesh.types.BMVert)]
    for step in (0.5, -0.53) * even:
        # In and back out by turns (Taubin): the whole keeps its size.
        smooth = {v: sum((e.other_vert(v).co for e in v.link_edges), Vector()) / len(v.link_edges) for v in cloth if not v.is_boundary}
        for v, at in smooth.items():
            v.co += (at - v.co) * step
    body = {v: (v.co.copy(), twin[v].normal.copy()) for v in cloth}
    stand = {v: slack(v[c.rest], body[v][1]) for v in cloth}
    for v in cloth:
        v.co = body[v][0] + body[v][1] * stand[v]
    # Cloth spans the hollows of the body: relax it, then push it back out wherever it touches the skin.
    for _ in range(snug):
        smooth = {v: sum((e.other_vert(v).co for e in v.link_edges), Vector()) / len(v.link_edges) for v in cloth if not v.is_boundary}
        for v, at in smooth.items():
            v.co = v.co.lerp(at, 0.5)
            p, n = body[v]
            short = stand[v] * 0.6 - (v.co - p).dot(n)
            if short > 0:
                v.co += n * short
    if even:
        for v in cloth:
            short = 0.0015 - (v.co - twin[v].co).dot(twin[v].normal)
            if short > 0:
                v.co += twin[v].normal * short
    # Turn the edges in to the skin, so the cloth has a thickness and no gap shows under it.
    rim = [e for e in {e for f in faces for e in f.edges} if e.is_boundary]
    inner = {}
    for v in {v for e in rim for v in e.verts}:
        n = bm.verts.new(v.co, v)
        n.co = body[v][0] - body[v][1] * 0.001 + turn_in(v[c.rest])
        inner[v] = n
    for e in rim:
        loop = next(l for l in e.link_faces[0].loops if l.edge == e)
        a, b = loop.vert, loop.link_loop_next.vert
        faces.append(bm.faces.new((b, a, inner[a], inner[b])))
    # Where the relaxed cloth lies in the T-pose: its band, seams and hems are drawn there.
    for v in cloth:
        v[c.rest] = c.to_rest(v.co, dict(v[c.weights].items()))
    for f in faces:
        f[c.kind], f[c.layer] = kind, LAYERS.index(layer)
        for loop in f.loops:
            loop[c.uv].uv = (loop.vert[c.rest].x, worn_height(loop.vert[c.rest]))
    deep = [f for f in cover if min(depth(v[c.rest]) for v in f.verts) > 0.006 and
            min(limits[-1](v[c.rest]) for v in f.verts) > 0.045]
    bmesh.ops.triangulate(bm, faces=[f for f in faces if len(f.verts) > 3])
    bm.normal_update()
    return deep


def under(p, n, waist=0.95, hem=0.69):
    """How far shorts stand off the skin: snug at the waist, loose at the hem, close between the legs."""
    y = worn_height(p)
    loose = 0.0045 + 0.013 * smoothstep(waist, hem, y)
    inner = smoothstep(0.25, 0.85, -n.x if p.x > 0 else n.x) * smoothstep(0.74, 0.82, y)
    return loose * (1 - 0.8 * inner)


def pieces(faces):
    """The faces of a model, one list for each piece that hangs together."""
    joined = {}

    def root(v):
        while joined.setdefault(v, v) != v:
            v = joined[v]
        return v

    for face in faces:
        for v, _ in face[1:]:
            joined[root(v)] = root(face[0][0])
    found = {}
    for face in faces:
        found.setdefault(root(face[0][0]), []).append(face)
    return list(found.values())


def hang(verts, top, share):
    """Lets cloth below [top] hang past the hollow of the waist: [share] of the way to a straight fall from chest to hip."""
    low = [v for v in verts if v.co.y < top and abs(v.co.x) < 0.24]
    mid_z = sum(v.co.z for v in low) / len(low)
    around = [(math.atan2(v.co.x, v.co.z - mid_z), v.co.y, math.hypot(v.co.x, v.co.z - mid_z)) for v in low]
    for v, (angle, y, r) in zip(low, around):
        line = sorted((h, d) for a, h, d in around if abs((a - angle + math.pi) % (2 * math.pi) - math.pi) < 0.09)
        above, below = [p for p in line if p[0] >= y], [p for p in line if p[0] <= y]
        straight = max((b[1] + (a[1] - b[1]) * ((y - b[0]) / (a[0] - b[0]) if a[0] > b[0] else 0) for a in above for b in below), default=r)
        k = 1 + share * max(0.0, straight / r - 1)
        v.co.x, v.co.z = v.co.x * k, mid_z + (v.co.z - mid_z) * k


def wear(c, fitted, chosen, kind, layer, place, whole, gap, cuts, hold):
    """
    Adds a modelled garment: [fitted] as fit_part gives it, only the pieces [chosen] picks.
    It is cut finer [cuts] times, moves with the skin of [whole] nearest it, and is kept [gap] clear of what it covers.
    [place] turns its texture coordinates into the packed picture's; [hold] moves its points before they are bound.
    """
    bm = c.bm
    verts, uvs, faces, _ = fitted
    part = bmesh.new()
    t_layer = part.loops.layers.uv.new("uv")
    ids = {}
    for face in (f for piece in pieces(faces) if chosen(piece, uvs) for f in piece):
        for v, _ in face:
            if v not in ids:
                ids[v] = part.verts.new(verts[v])
        f = part.faces.new([ids[v] for v, _ in face])
        for loop, (_, t) in zip(f.loops, face):
            loop[t_layer].uv = uvs[t]
    for _ in range(cuts):
        bmesh.ops.subdivide_edges(part, edges=part.edges[:], cuts=1, use_grid_fill=True, smooth=0.6)
    part.normal_update()
    for v in part.verts:
        v.co = hold(v.co.copy())

    def beneath(tree, v):
        """What of [tree] a point of the garment lies over: near it and facing its way, so a sleeve is not taken for the ribs."""
        near = tree.find_nearest_range(v.co, 0.09) or [tree.find_nearest(v.co)]
        return min(near, key=lambda hit: hit[3] + 0.05 * (1 - hit[1].dot(v.normal)))

    # Off the skin, and off whatever is already worn there.
    def keep_clear(tree, room):
        for v in part.verts:
            at, n, _, _ = beneath(tree, v)
            short = room - (v.co - at).dot(n)
            if 0 < short < 0.05:
                v.co += n * short

    if gap:
        below = BVHTree.FromBMesh(bm)
        near = {v: [e.other_vert(v) for e in v.link_edges if e.is_boundary or not v.is_boundary] for v in part.verts}
        for turn in range(30):
            if turn == 20:
                hang(part.verts, 1.26, 0.75)
            part.normal_update()
            keep_clear(below, gap)
            smooth = {v: sum((n.co for n in others), Vector()) / len(others) for v, others in near.items()}
            for v, at in smooth.items():
                v.co = v.co.lerp(at, 0.4)
        keep_clear(below, gap * 0.8)
    part.normal_update()

    # Bound to the bones as the skin under it is.
    tree = BVHTree.FromBMesh(whole.bm)
    whole.bm.faces.ensure_lookup_table()
    bound = {}
    for v in part.verts:
        at, _, index, _ = beneath(tree, v)
        corners = whole.bm.faces[index].verts
        shares = poly_3d_calc([w.co for w in corners], at)
        mixed = {}
        for w, share in zip(corners, shares):
            for b, x in w[whole.weights].items():
                mixed[b] = mixed.get(b, 0.0) + x * share
        bound[v] = mixed
    for _ in range(6 if gap else 0):
        bound = {v: blend([bound[v]] * 2 + [bound[e.other_vert(v)] for e in v.link_edges]) for v in part.verts}

    twin, made = {}, []
    for v in part.verts:
        n = twin[v] = bm.verts.new(v.co)
        for b, x in bound[v].items():
            if x > 1e-3:
                n[c.weights][b] = x
        n[c.rest] = c.to_rest(v.co, bound[v])

    def add(corners, at):
        f = bm.faces.new(corners)
        f[c.kind], f[c.layer] = kind, LAYERS.index(layer)
        f.smooth = True
        for loop, uv in zip(f.loops, at):
            loop[c.uv].uv = uv
        made.append(f)

    for f in part.faces:
        add([twin[v] for v in f.verts], [place(*loop[t_layer].uv) for loop in f.loops])
    # Its edges turn in toward the skin, so it has a thickness and no gap shows behind it.
    rim = [e for e in part.edges if e.is_boundary]
    inner = {}
    for v in {v for e in rim for v in e.verts}:
        at, _, _, away = beneath(tree, v)
        inward = sum(((e.other_vert(v).co - v.co).normalized() for e in v.link_edges if not e.is_boundary), Vector()).normalized()
        p = v.co + (at - v.co).normalized() * min(0.010, away + 0.001) + inward * 0.006
        i = inner[v] = bm.verts.new(p)
        for b, x in twin[v][c.weights].items():
            i[c.weights][b] = x
        i[c.rest] = c.to_rest(p, bound[v])
    for e in rim:
        loop = next(l for l in e.link_faces[0].loops if l.edge == e)
        a, b = loop.vert, loop.link_loop_next.vert
        ua, ub = place(*loop[t_layer].uv), place(*loop.link_loop_next[t_layer].uv)
        add([twin[b], twin[a], inner[a], inner[b]], [ub, ua, ua, ub])
    bmesh.ops.triangulate(bm, faces=[f for f in made if len(f.verts) > 3])
    bm.normal_update()
    part.free()
    return {f for f in bm.faces if f[c.kind] == kind and f[c.layer] == LAYERS.index(layer)}


def blend(shares):
    total = {}
    for one in shares:
        for b, x in one.items():
            total[b] = total.get(b, 0.0) + x / len(shares)
    return total


def hide_under(c, garment, band, layer):
    """
    Moves the skin a [garment] always covers to [layer]: all that cannot be reached over the skin from the head, a hand or
    a foot without crossing within [band] metres of one of its openings.
    """
    edges = [e for f in garment for e in f.edges]
    rims = KDTree(len(edges))
    for i, e in enumerate(edges):
        rims.insert(sum((v.co for v in e.verts), Vector()) / 2 if len({g for g in e.link_faces if g in garment}) < 2 else Vector((99, 99, 99)), i)
    rims.balance()
    skin = [f for f in c.skin() if f[c.layer] == LAYERS.index(ALWAYS)]
    verts = {v for f in skin for v in f.verts}
    wall = {v for v in verts if rims.find(v.co)[2] < band}
    top = max(v[c.rest].y for f in garment for v in f.verts)
    ends = ("head", "hand", "calf", "foot")
    reached = {v for v in verts if v not in wall and (c.main_bone(v).startswith(ends) if layer == BARE else v[c.rest].y > top)}
    todo = list(reached)
    while todo:
        v = todo.pop()
        for e in v.link_edges:
            n = e.other_vert(v)
            if n in verts and n not in wall and n not in reached:
                reached.add(n)
                todo.append(n)
    hidden = [f for f in skin if not any(v in reached or v in wall for v in f.verts)]
    for f in hidden:
        f[c.layer] = LAYERS.index(layer)
    # What still shows just inside an opening is drawn in a little, so it does not come through the cloth when it moves.
    index = {}
    corners = [[index.setdefault(v, len(index)) for v in f.verts] for f in garment]
    cover = BVHTree.FromPolygons([v.co for v in index], corners)
    c.bm.normal_update()
    under = [v for v in wall if cover.ray_cast(v.co, v.normal, 0.04)[0] is not None]
    for v in under:
        v.co -= v.normal * 0.004
        v[c.rest] = c.to_rest(v.co, dict(v[c.weights].items()))
    return len(hidden)


def bake_occlusion(c):
    """How open each vertex is to the room, 0..1, from 48 rays over its hemisphere, with only what it is seen with."""
    trees = {}
    for layer in LAYERS:
        shown = {ALWAYS, layer if layer in (DRESSED, BARE) else DRESSED, layer if layer in (SHOD, BAREFOOT) else BAREFOOT}
        index, corners = {}, []
        for f in c.bm.faces:
            if LAYERS[f[c.layer]] in shown:
                corners.append([index.setdefault(v, len(index)) for v in f.verts])
        trees[layer] = BVHTree.FromPolygons([v.co for v in index], corners)
    golden = (1.0 + 5.0 ** 0.5) * 0.5
    rays = []
    for i in range(48):
        u, phi = (i + 0.5) / 48, 2.0 * math.pi * i / golden
        rays.append((math.sqrt(u) * math.cos(phi), math.sqrt(u) * math.sin(phi), math.sqrt(1.0 - u)))
    reach = 0.14
    out = []
    for v in c.bm.verts:
        layers = {LAYERS[f[c.layer]] for f in v.link_faces}
        tree = trees[next(k for k in LAYERS if k in layers)]
        n = v.normal.normalized() if v.normal.length > 0.5 else Vector((0, 0, 1))
        across = (Vector((1, 0, 0)) if abs(n.y) > 0.9 else Vector((0, 1, 0))).cross(n).normalized()
        along = n.cross(across)
        blocked = 0.0
        for x, y, z in rays:
            hit = tree.ray_cast(v.co + n * 0.002, across * x + along * y + n * z, reach)
            if hit[0] is not None:
                blocked += 1.0 - hit[3] / reach
        out.append(1.0 - 0.75 * blocked / len(rays))
    return out


def fibre(p, bone):
    """The muscle fibre pattern of the anatomy view, 0..1, running the way the muscle under [p] (T-pose) does."""
    x, y, z = p
    ax = abs(x)
    if bone.startswith(("upperarm", "lowerarm")):
        phase = math.atan2(y - 1.44, z) * 11.0 + ax * 18.0
    elif bone.startswith(("thigh", "calf")):
        phase = math.atan2(x - (0.095 if x > 0 else -0.095), z) * 12.0 + y * 9.0
    elif z > 0.02 and 1.24 < y < 1.47 and ax < 0.20:
        phase = math.atan2(y - 1.39, max(0.01, 0.22 - ax)) * 22.0
    elif z > 0.02 and 1.00 < y < 1.26 and ax < 0.09:
        phase = ax * 165.0 + math.sin(y * 78.0) * 1.4
    elif 1.00 < y < 1.36 and ax >= 0.085:
        phase = (y * 0.72 + ax * 0.69) * 145.0
    elif z < -0.02 and 1.26 < y < 1.54:
        phase = math.atan2(y - 1.42, ax + 0.02) * 18.0
    elif z < -0.02 and 0.80 < y < 1.04:
        phase = (y * 0.65 - ax * 0.76) * 130.0
    else:
        phase = ax * 120.0 + y * 45.0
    return 0.22 + 0.78 * (0.5 + 0.5 * math.sin(phase)) ** 0.75


def relax_amount(bone, weights, p):
    """
    How much skinning is relaxed at a vertex, 0..1. The large joints fold and stretch the flesh around them; the hands,
    feet and head keep their fine shape.
    """
    fine = sum(w for b, w in weights if b.startswith(("hand", "thumb", "index", "middle", "ring", "pinky", "ball", "head")))
    foot = sum(w for b, w in weights if b.startswith("foot"))
    return clamp(1.0 - fine * 1.6 - foot * 1.2, 0.0, 1.0)


def pixels(coach, name):
    """An asset picture as rows of RGBA, 0..255, top row first."""
    picture = bpy.data.images.load(str(OUT_DIR / coach / f"{name}.webp"))
    w, h = picture.size
    values = np.empty(w * h * 4, dtype=np.float32)
    picture.pixels.foreach_get(values)
    return (values.reshape(h, w, 4)[::-1] * 255).round().astype(np.uint8)


def jack_support(phase, rotations, bind):
    """Keep the captured upper body. Solve two symmetric push-offs on the new leg lengths."""
    def turn(axis, degrees):
        return Matrix.Rotation(math.radians(degrees), 3, axis).to_quaternion()

    # One contact straddles each reversal. Feet change width only in flight.
    step = (phase * 2) % 1
    flight = clamp((step - 0.24) / 0.52, 0.0, 1.0)
    spread = flight * flight * (3 - 2 * flight)
    if phase >= 0.5:
        spread = 1 - spread
    load = max(0.0, 1 - min(step, 1 - step) / 0.24)
    compression = math.sin(load * math.pi / 2)
    bend = 6 + 15 * compression
    point = 12 * (1 - compression)
    arc = 4 * flight * (1 - flight)
    rotations["pelvis"] = turn("X", 5 * compression)

    for side, sign in (("l", 1), ("r", -1)):
        s = "_" + side
        outward = turn("Z", sign * (1 + 21 * spread))
        rotations["thigh" + s] = outward @ turn("X", -bend)
        rotations["calf" + s] = outward @ turn("X", bend)
        rotations["foot" + s] = turn("Y", sign * 12 * spread) @ turn("X", point)
        rotations["ball" + s] = turn("Y", sign * 12 * spread) @ turn("X", point * arc)
        rotations["ball_leaf" + s] = rotations["ball" + s]

    # Ground the ball of the foot through the entire compression. The hips follow a
    # free-flight arc from the narrow support height to the wide one (and back).
    chain = ["pelvis", "thigh_l", "calf_l", "foot_l", "ball_l"]
    delta = sum(((bind[b] - bind[a]) - rotations[a] @ (bind[b] - bind[a])).y
                for a, b in zip(chain, chain[1:]))
    return Vector((0, delta + 0.075 * arc, 0))


def retarget_clips(order, parents, bind):
    """Retarget existing CC0 Mesh2Motion clips from tools/figure/source/clips/ onto our identity-rest skeleton."""
    m2m_doc, m2m_blob = load_glb(SOURCE / "mannequin.glb")
    m2m_skin = m2m_doc["skins"][0]
    m2m_joints = m2m_skin["joints"]
    m2m_nodes = m2m_doc["nodes"]
    m2m_names = [m2m_nodes[n]["name"] for n in m2m_joints]
    m2m_parent_node = {c: n for n, nd in enumerate(m2m_nodes) for c in nd.get("children", [])}
    m2m_bone_of = {n: i for i, n in enumerate(m2m_joints)}
    m2m_parent = [m2m_bone_of.get(m2m_parent_node.get(n), -1) for n in m2m_joints]

    # Compute old rest global rotations (glTF quats are xyzw; Blender Quaternion is wxyz)
    def to_q(xyzw):
        return Quaternion((xyzw[3], xyzw[0], xyzw[1], xyzw[2])).normalized()

    def to_xyzw(q):
        q = q.normalized()
        return (q.x, q.y, q.z, q.w)

    old_rest_local = [to_q(m2m_nodes[n].get("rotation", (0, 0, 0, 1))) for n in m2m_joints]
    old_rest_global = [None] * len(m2m_joints)
    # Topological eval
    while any(g is None for g in old_rest_global):
        for i in range(len(m2m_joints)):
            if old_rest_global[i] is not None:
                continue
            p = m2m_parent[i]
            if p < 0:
                old_rest_global[i] = old_rest_local[i]
            elif old_rest_global[p] is not None:
                old_rest_global[i] = (old_rest_global[p] @ old_rest_local[i]).normalized()

    old_idx = {name: i for i, name in enumerate(m2m_names)}
    old_pelvis_rest = Vector(m2m_nodes[m2m_joints[old_idx["pelvis"]]].get("translation", (0, 0, 0)))

    clips_out = []
    for path in sorted((SOURCE / "clips").glob("*.glb")):
        cdoc, cblob = load_glb(path)
        anim = cdoc["animations"][0]
        tracks = {}
        end = 0.0
        for ch in anim["channels"]:
            tgt = ch["target"]
            bname = cdoc["nodes"][tgt["node"]].get("name")
            if bname not in old_idx or tgt["path"] not in ("rotation", "translation"):
                continue
            smp = anim["samplers"][ch["sampler"]]
            times = accessor(cdoc, cblob, smp["input"])
            vals = accessor(cdoc, cblob, smp["output"])
            tracks[(bname, tgt["path"])] = (times, vals)
            end = max(end, times[-1])
        frame_count = max(2, round(end * CLIP_FPS) + 1)
        frames = []
        for f in range(frame_count):
            phase = (f / (frame_count - 1)) % 1.0
            # Align hands down with the first (feet together) cue.
            t = ((phase + 0.57) % 1.0) * end if path.stem == "jumping-jacks" else f / CLIP_FPS
            # Pelvis translation delta from old rest
            ptrack = tracks.get(("pelvis", "translation"))
            p_delta = (Vector(sample_track(*ptrack, t, False)) - old_pelvis_rest) if ptrack else Vector((0, 0, 0))
            # Eval old global rotations at frame f
            cur_local = []
            for i, name in enumerate(m2m_names):
                tr = tracks.get((name, "rotation"))
                cur_local.append(to_q(sample_track(*tr, t, True)) if tr else old_rest_local[i])
            cur_global = [None] * len(m2m_joints)
            while any(g is None for g in cur_global):
                for i in range(len(m2m_joints)):
                    if cur_global[i] is not None:
                        continue
                    p = m2m_parent[i]
                    if p < 0:
                        cur_global[i] = cur_local[i]
                    elif cur_global[p] is not None:
                        cur_global[i] = (cur_global[p] @ cur_local[i]).normalized()
            # World-space delta of each bone: D_b = cur_global[b] * old_rest_global[b]^-1
            world_delta = {name: (cur_global[i] @ old_rest_global[i].inverted()).normalized() for i, name in enumerate(m2m_names)}
            if path.stem == "jumping-jacks":
                p_delta = jack_support(phase, world_delta, bind)
            # Captured clips already carry the whole palm turn on the forearm.
            # The twist joints inherit it, preserving the captured wrist path.
            for side in ("r", "l"):
                for limb in ("lowerarm", "upperarm", "thigh"):
                    for i in (1, 2):
                        world_delta[f"{limb}_twist{i}_{side}"] = world_delta[f"{limb}_{side}"]
            # In our identity-rest skeleton, new_local[b] = D_parent^-1 * D_b
            rots = []
            for name in order:
                d_b = world_delta.get(name, Quaternion((1, 0, 0, 0)))
                p = parents[name]
                d_p = world_delta.get(p, Quaternion((1, 0, 0, 0))) if p else Quaternion((1, 0, 0, 0))
                local_q = (d_p.inverted() @ d_b).normalized()
                rots.append(to_xyzw(local_q))
            frames.append((p_delta, rots))
        clips_out.append((path.stem, CLIP_FPS, frames))
        print(f"Retargeted clip '{path.stem}': {frame_count} frames")
    return clips_out


def points_at(order, parents):
    """The bone each one points at, to line two bodies up."""
    aim = {"pelvis": None, "spine_03": "neck_01", "head": "head_leaf", "root": None}
    for side in ("l", "r"):
        aim[f"hand_{side}"] = f"middle_01_{side}"
    for bone in order:
        if bone not in aim:
            aim[bone] = next((n for n in order if parents[n] == bone), None)
    return aim


def onto_joints(order, parents, own, wanted):
    """For each bone, the move that brings a body with joints at [own] onto the joints [wanted]."""
    aim = points_at(order, parents)
    turns, moves = {}, {}
    for bone in order:
        turn = turns[parents[bone]] if parents[bone] else Quaternion()
        to = aim[bone]
        size, along = Vector((1, 1, 1)), None
        if bone == "pelvis":
            wide = (wanted["thigh_l"] - wanted["thigh_r"]).x / (own["thigh_l"] - own["thigh_r"]).x
            size.x = wide
        elif to:
            a, b = own[to] - own[bone], wanted[to] - wanted[bone]
            turn = (turn @ a).rotation_difference(b) @ turn
            if bone.startswith("hand"):
                side = bone[-1]
                across = [j[f"index_01_{side}"] - j[f"pinky_01_{side}"] for j in (own, wanted)]
                axis = b.normalized()
                p, q = turn @ across[0], across[1]
                p, q = p - axis * p.dot(axis), q - axis * q.dot(axis)
                turn = Quaternion(axis, math.atan2(axis.dot(p.cross(q)), p.dot(q))) @ turn
            ratio = b.length / a.length
            if bone.startswith(("hand", "thumb", "index", "middle", "ring", "pinky", "head", "foot", "ball")):
                size *= ratio
            else:
                along = (a.normalized(), ratio)
        elif parents[bone]:
            size = moves[parents[bone]][2]
        turns[bone] = turn
        moves[bone] = (turn, along, size, own[bone], wanted[bone])

    def move(bone, p):
        turn, along, size, start, end = moves[bone]
        d = p - start
        d = Vector((d.x * size.x, d.y * size.y, d.z * size.z))
        if along:
            d += along[0] * (d.dot(along[0]) * (along[1] - 1))
        return end + turn @ d

    return move


def build(name, coach):
    base, body_uvs, all_faces = load_obj(MPFB_DIR / "base.obj")
    groups = json.loads((MPFB_DIR / "vertex_groups.json").read_text())
    rig_spec = json.loads((MPFB_DIR / "rig.game_engine.json").read_text())
    weight_data = json.loads((MPFB_DIR / "weights.game_engine.json").read_text())["weights"]

    # The man's body, on an even mix of face types: the joints and hand contacts of every pose were solved for it.
    shaped = shape_body(base, (0.34, 0.33, 0.33))
    order, parents, bind_raw = build_bone_list(shaped, groups, rig_spec)
    bone_idx = {bone: i for i, bone in enumerate(order)}
    weights = {}
    for bone, pairs in weight_data.items():
        bone = "root" if bone == "Root" else bone
        if bone in bone_idx:
            for vi, w in pairs:
                if w > 1e-4:
                    weights.setdefault(vi, []).append((bone_idx[bone], float(w)))
    for vi, pairs in weights.items():
        total = sum(w for _, w in pairs)
        weights[vi] = [(b, w / total) for b, w in pairs]

    body = [vi for lo, hi in groups["body"] for vi in range(lo, hi + 1)]
    rest_raw, turns = compute_tpose_deltas(order, parents, bind_raw)

    def to_rest(vi, p):
        return sum(((rest_raw[order[b]] + turns[order[b]] @ (p - bind_raw[order[b]])) * w for b, w in weights[vi]), Vector())

    # Metres, soles on the floor, centred; measured on the original mix so the bones stay where they were.
    standing = [to_rest(vi, shaped[vi]) for vi in body]
    low = min(v.y for v in standing)
    scale = TARGET_HEIGHT / (max(v.y for v in standing) - low)
    mid_x = 0.5 * (min(v.x for v in standing) + max(v.x for v in standing))

    def metres(v):
        return Vector(((v.x - mid_x) * scale, (v.y - low) * scale, v.z * scale))

    rest = {n: metres(p) for n, p in rest_raw.items()}
    bind = {n: metres(p) for n, p in bind_raw.items()}
    # Lengthen the arms to the span of the height, hands included, about the shoulder midline.
    shoulder = rest["upperarm_l"].copy()
    centre = Vector((0, shoulder.y, shoulder.z))
    xs = [metres(v).x for v in standing]
    span = TARGET_HEIGHT * 1.015 / (max(xs) - min(xs))
    print(f"{name}: scale {scale:.5f}, arm span x{span:.4f}")
    arm_bones = {n for n in order if n.startswith(("upperarm", "lowerarm", "hand", "thumb", "index", "middle", "ring", "pinky"))}

    def reach(p, side):
        s = "_l" if side > 0 else "_r"
        out = (rest["upperarm" + s] - centre).x * (span - 1)
        return bind["upperarm" + s] + Vector((out, 0, 0)) + (p - bind["upperarm" + s]) * span

    rest_final = {n: centre + (p - centre) * span if n in arm_bones else p for n, p in rest.items()}
    bind_final = {n: reach(p, 1 if n.endswith("_l") else -1) if n in arm_bones else p for n, p in bind.items()}
    rest_final["root"] = bind_final["root"] = Vector()
    frames = {n: Rigid(Quaternion() if n == "root" else turns[n], bind_final[n], rest_final[n]) for n in order}

    # Every vertex of the base mesh, the unseen ones clothes are fitted to included, where the bones will find it.
    if coach.shapes:
        own = [v.copy() for v in base]
        for kind, weight in zip(("african", "asian", "caucasian"), coach.face):
            apply_target(own, MPFB_DIR / f"{kind}_female.target.gz", weight)
        for shape, weight in coach.shapes:
            apply_target(own, MPFB_DIR / f"{shape}.target.gz", weight)
        for look, weight in coach.look:
            apply_target(own, MPFB_DIR / f"{look}.target.gz", weight)
        _, _, joints = build_bone_list(own, groups, rig_spec)
        feet, head = min(own[vi].y for vi in body), max(own[vi].y for vi in body)
        size = TARGET_HEIGHT / (head - feet)
        fit = lambda v: Vector((v.x * size, (v.y - feet) * size, v.z * size))
        move = onto_joints(order, parents, {n: fit(p) for n, p in joints.items()}, {**bind_final, "root": Vector()})
        placed = [sum((move(order[b], fit(p)) * w for b, w in weights.get(vi, [(0, 1.0)])), Vector()) for vi, p in enumerate(own)]
    else:
        # The body keeps the even mix of face types; the head leans to one.
        soft = shape_body(base, (0.34, 0.33, 0.33), MUSCLE)
        faced = shape_body(base, coach.face, MUSCLE)
        for look, weight in coach.look:
            apply_target(faced, MPFB_DIR / f"{look}.target.gz", weight)
        chin, top = bind_raw["neck_01"].y, bind_raw["head"].y
        lift = cube_center(shaped, groups, "joint-head") - cube_center(faced, groups, "joint-head") if "joint-head" in groups else Vector()
        placed = []
        for vi, (s, f) in enumerate(zip(soft, faced)):
            p = metres(s.lerp(f + lift, smoothstep(chin, top, s.y)))
            arm = {1: 0.0, -1: 0.0}
            for b, w in weights.get(vi, ()):
                if order[b] in arm_bones:
                    arm[1 if order[b].endswith("_l") else -1] += w
            for side, w in arm.items():
                if w:
                    p = p.lerp(reach(p, side), w)
            placed.append(p)

    bm = bmesh.new()
    c = Cloth(bm, order, frames)
    made = {}
    for vi in body:
        v = made[vi] = bm.verts.new(placed[vi])
        for b, w in weights[vi]:
            v[c.weights][b] = w
        v[c.rest] = c.to_rest(v.co, dict(weights[vi]))
    for face in all_faces:
        if all(vi in made for vi, _ in face):
            f = bm.faces.new([made[vi] for vi, _ in face])
            f[c.kind], f[c.layer] = SKIN, LAYERS.index(ALWAYS)
            for loop, (_, t) in zip(f.loops, face):
                loop[c.uv].uv = body_uvs[t]
    bm.normal_update()
    if coach.leggings:
        support(made, c.rest)
        for vi, v in made.items():
            placed[vi] = v.co.copy()
    bm.normal_update()
    free_the_ribs(bm, c.weights, frames, bone_idx)
    seat_the_waist(bm, c.weights, c.rest, bone_idx)
    whole = Cloth.__new__(Cloth)
    whole.bm = bm.copy()
    whole.weights = whole.bm.verts.layers.deform.verify()

    hips = {"pelvis", "spine_01", "thigh_l", "thigh_r"}
    waist = lambda p: WAIST_TOP - worn_height(p)
    fold = lambda p: Vector((0, 0.014 if p.y < 0.8 else -0.008, 0))
    shorts = shell(c, hips, [waist, lambda p: worn_height(p) - HEM], under, SHORTS, BARE if coach.leggings else ALWAYS, fold)
    if coach.leggings:
        # Under the leggings, what the full anatomy view leaves on: shorts and a short top.
        top = shell(c, {"spine_01", "spine_02", "spine_03", "clavicle_l", "clavicle_r", "neck_01", "upperarm_l", "upperarm_r"},
                    [lambda p: 0.150 - abs(p.x), lambda p: 1.405 + 22 * max(0, abs(p.x) - 0.03) ** 2 - p.y, lambda p: p.y - 1.17],
                    lambda p, n: 0.007, SHORTS, BARE, lambda p: Vector(), snug=60, even=60)
        legs = shell(c, hips | {"calf_l", "calf_r"}, [lambda p: worn_height(p) - LEGGINGS_END, waist],
                     lambda p, n: 0.0022, LEGGINGS, DRESSED, lambda p: Vector(), snug=12)
        for f in legs:
            f[c.layer] = LAYERS.index(BARE)
        shorts += top
    # Skin that nothing ever uncovers.
    bmesh.ops.delete(bm, geom=list({f for f in shorts if f.is_valid}), context="FACES")

    def packed(box, size):
        x, y, w, h = box
        return lambda u, v: ((x + clamp(u, 0, 1) * w) / size[0], 1 - (y + (1 - clamp(v, 0, 1)) * h) / size[1])

    # The shirts come with jeans, whose picture is lower down.
    is_shirt = lambda piece, uvs: sum(uvs[t][1] for f in piece for _, t in f) > 0.5 * sum(len(f) for f in piece)
    let_down = lambda p: p - Vector((0, coach.hem * smoothstep(1.20, 1.00, p.y), 0))
    shirt = wear(c, fit_part(coach.shirt, placed), is_shirt, WEAR, DRESSED, packed(SHIRT_AT, WEAR_SIZE), whole, 0.007, 1, let_down)
    print("skin under the shirt:", hide_under(c, shirt, 0.022, BARE))

    # A sole's thickness is pressed into the shoe above it, so shod and bare feet stand on the same floor.
    shoes = fit_part("shoes05", placed)
    sole = min(v.y for v in shoes[0])
    floor = min(v.co.y for v in bm.verts)
    press = lambda p: p + Vector((0, (floor - sole) * (1 - smoothstep(0.0, 0.075, p.y - sole)), 0))
    worn_shoes = wear(c, shoes, lambda piece, uvs: True, WEAR, SHOD, packed(SHOES_AT, WEAR_SIZE), whole, 0, 0, press)
    print("sole pressed in by", round(floor - sole, 4), "skin in the shoes:", hide_under(c, worn_shoes, 0.02, BAREFOOT))

    for side in ("r", "l"):
        split_chain(bm, c.weights, order, parents, frames, bone_idx, f"lowerarm_{side}", f"hand_{side}", [f"lowerarm_twist{i}_{side}" for i in (1, 2)])
    for side in ("r", "l"):
        split_chain(bm, c.weights, order, parents, frames, bone_idx, f"upperarm_{side}", f"lowerarm_{side}", [f"upperarm_twist{i}_{side}" for i in (1, 2)])
        split_chain(bm, c.weights, order, parents, frames, bone_idx, f"thigh_{side}", f"calf_{side}", [f"thigh_twist{i}_{side}" for i in (1, 2)])
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_faces], context="VERTS")
    bm.normal_update()
    occlusion = bake_occlusion(c)
    pictures = {kind: pixels(name, picture) for kind, picture in ((SKIN, "skin"), (WEAR, "wear"), (HAIR, "parts"))}

    # One output vertex for each place and texture coordinate.
    out, solid, hair = [], {k: [] for k in LAYERS}, []
    bm.verts.index_update()

    def colour(kind, u, v):
        if kind in (SHORTS, LEGGINGS):
            return (38, 43, 54)
        picture = pictures.get(kind, pictures[HAIR])
        h, w = picture.shape[:2]
        return tuple(int(x) for x in picture[min(h - 1, int(clamp(1 - v, 0, 1) * h)), min(w - 1, int(clamp(u, 0, 1) * w))][:3])

    first_at, seen = {}, {}

    def emit(place, p, n, t, joints, kind, ao, fib, relax):
        key = (place, round(t[0], 5), round(t[1], 5))
        if key not in seen:
            seen[key] = len(out)
            first_at.setdefault(place, len(out))
            # Copies: a part's own vectors are gone once its mesh is freed.
            out.append((p.copy(), n.copy(), t, joints, kind, ao, fib, colour(kind, *t), first_at[place], relax))
        return seen[key]

    for f in bm.faces:
        kind, layer = f[c.kind], LAYERS[f[c.layer]]
        for loop in f.loops:
            v = loop.vert
            pairs = sorted(((b, w) for b, w in v[c.weights].items() if w > 1e-4), key=lambda kv: -kv[1])[:4]
            total = sum(w for _, w in pairs)
            pairs = [(b, w / total) for b, w in pairs]
            named = [(order[b], w) for b, w in pairs]
            solid[layer].append(emit((v.index, kind), v.co, v.normal, tuple(loop[c.uv].uv), pairs, kind, occlusion[v.index],
                                     fibre(v[c.rest], named[0][0]), relax_amount(named[0][0], named, v[c.rest])))

    head_bone = [(bone_idx["head"], 1.0)]

    def clear(face, uvs):
        """The eye's outer shell is glass, painted fully transparent."""
        x, y, w, h = PARTS[EYE]
        u, v = (sum(uvs[t][i] for _, t in face) / len(face) for i in (0, 1))
        return pictures[HAIR][y + min(h - 1, int((1 - v) * h)), x + min(w - 1, int(u * w)), 3] < 128

    for kind, part_name in ((EYE, EYE_ASSET), (HAIR, coach.hair), (BROW, coach.brow), (LASH, coach.lash)):
        verts, uvs, faces, _ = fit_part(part_name, placed)
        part = bmesh.new()
        ids = [part.verts.new(v) for v in verts]
        t_layer = part.loops.layers.uv.new("uv")
        for face in faces:
            if len({v for v, _ in face}) < 3:
                continue
            if kind == EYE and clear(face, uvs):
                continue
            try:
                f = part.faces.new([ids[v] for v, _ in face])
            except ValueError:
                continue
            for loop, (_, t) in zip(f.loops, face):
                loop[t_layer].uv = uvs[t]
        bmesh.ops.triangulate(part, faces=part.faces[:])
        part.verts.index_update()
        part.normal_update()
        at = packed(PARTS[kind], PARTS_SIZE)
        target = solid[ALWAYS] if kind == EYE else hair
        for f in part.faces:
            for loop in f.loops:
                target.append(emit((part_name, loop.vert.index), loop.vert.co, loop.vert.normal, at(*loop[t_layer].uv), head_bone, kind, 1.0, 0.5, 0.0))
        print(f"{part_name}: {len(part.verts)} vertices, {len(part.faces)} triangles")

    clips = retarget_clips(order, parents, rest_final)
    write_model(OUT_DIR / name / "figure.bin", order, parents, frames, out, [solid[k] for k in LAYERS] + [hair], clips)
    bm.free()
    whole.bm.free()


def write_model(target, order, parents, frames, verts, layers, clips):
    if len(verts) > 32767:
        raise ValueError(f"{len(verts)} vertices are more than the format holds")
    data = io.BytesIO()

    def put(fmt, *values):
        data.write(struct.pack("<" + fmt, *values))

    def text(s):
        raw = s.encode()
        put("B", len(raw))
        data.write(raw)

    data.write(b"ATFG")
    put("II", VERSION, len(order))
    index = {n: i for i, n in enumerate(order)}
    for name in order:
        p = parents[name]
        at = frames[name].rest - (frames[p].rest if p else Vector())
        text(name)
        put("h", index[p] if p else -1)
        put("3f4f3f", *at, 0, 0, 0, 1, 1, 1, 1)
        put("16f", *frames[name].inverse_bind())
    put("I", len(verts))
    for p, n, t, pairs, kind, ao, fib, colour, twin, relax in verts:
        pairs = pairs + [(pairs[0][0], 0.0)] * (4 - len(pairs))
        put("3f3f2f", *p, *(n.normalized() if n.length > 0 else Vector((0, 0, 1))), *t)
        put("4B4f", *(b for b, _ in pairs), *(w for _, w in pairs))
        put("3B3BHB", kind, round(clamp(ao, 0, 1) * 255), round(clamp(fib, 0, 1) * 255), *colour, twin, round(relax * 255))
    put(f"{len(layers)}I", *(len(corners) for corners in layers))
    for corners in layers:
        put(f"{len(corners)}H", *corners)
    put("I", len(clips))
    rest_pelvis = frames["pelvis"].rest
    for name, fps, motion in clips:
        text(name)
        put("fI", fps, len(motion))
        for shift, turns in motion:
            put("3f", *(rest_pelvis + shift))
            for q in turns:
                put("4f", *q)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data.getvalue())
    sizes = ", ".join(f"{k} {len(v) // 3}" for k, v in zip([*LAYERS, "hair"], layers))
    print(f"Wrote {target.parent.name}/{target.name} v{VERSION}: {len(order)} bones, {len(verts)} vertices, triangles {sizes}, {len(clips)} clips, {target.stat().st_size:,} bytes")


if __name__ == "__main__":
    chosen = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else list(COACHES)
    for one in chosen:
        build(one, COACHES[one])
