"""Build the demo athlete (mannequin.bin v3 and its textures) from CC0 MakeHuman assets.

    uv run --with pillow tools/figure/build_textures.py
    blender --background --factory-startup --python-exit-code 1 --python tools/figure/build_athlete.py

Inputs, all CC0 1.0, in tools/figure/source/ (see mpfb/README.md for where each comes from):
  - the MakeHuman hm08 body, its shape targets, game-engine rig and skin weights;
  - a photographed skin with its normal and specular maps, short hair, eyebrows, eyelashes and eyes;
  - the Mesh2Motion mannequin and clips, retargeted onto our rig.

Outputs in app/src/main/assets/figure/:
  - mannequin.bin (ATFG 3, little-endian): the bones; for each vertex its bind position and normal, texture
    coordinate, four joints and weights, material, occlusion, muscle fibre, flat colour, the vertex it shares its
    place with, and how far skinning is relaxed there; the solid triangles, then the hair; and the clips.
It reads the pictures build_textures.py writes there, to give each vertex its flat colour.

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

sys.path.insert(0, str(Path(__file__).resolve().parent))
from athlete_parts import *  # noqa: E402,F403

VERSION = 3
CLIP_FPS = 30.0
TARGET_HEIGHT = 1.83

COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}
FORMATS = {5120: "b", 5121: "B", 5122: "h", 5123: "H", 5125: "I", 5126: "f"}
NORMALIZE = {"b": 127.0, "B": 255.0, "h": 32767.0, "H": 65535.0}

# How muscular the skin is, 0..1 of MakeHuman's most: fit, not a bodybuilder. The bones keep the shape at 1.
MUSCLE = 0.75

# The shorts, in metres up the standing body.
WAIST_TOP, HEM = 1.032, 0.690
# How much higher the waistband sits at the back, so a forward bend stays covered.
WAIST_RISE = 0.048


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
    """A MakeHuman part (hair, eyes...) fitted to the [body]: each vertex rides three of the body's, plus an offset."""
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
    verts = []
    for row in rows:
        if len(row) == 1:
            verts.append(body[int(row[0])].copy())
            continue
        i, w, d = [int(v) for v in row[:3]], [float(v) for v in row[3:6]], [float(v) for v in row[6:9]]
        at = body[i[0]] * w[0] + body[i[1]] * w[1] + body[i[2]] * w[2]
        verts.append(at + Vector((d[0] * scale[0], d[1] * scale[1], d[2] * scale[2])))
    own, uvs, faces = load_obj(PARTS_DIR / f"{name}.obj")
    if len(own) != len(verts):
        raise ValueError(f"{name}: {len(verts)} fitted vertices for {len(own)} in the model")
    return verts, uvs, faces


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


def dress(bm, layer, tpos, frames, order):
    """Lays shorts over the hips: a cloth layer that hangs clear of the skin and closes at the waist and the hems."""
    zone = {i for i, n in enumerate(order) if n in ("pelvis", "spine_01", "thigh_l", "thigh_r")}

    def worn(v):
        dv = v[layer]
        return bool(dv) and max(dv.items(), key=lambda kv: kv[1])[0] in zone

    for height in (WAIST_TOP, HEM):
        # Cut along the T-pose height, where the legs hang straight.
        edges = [e for e in bm.edges if all(worn(v) for v in e.verts) and (worn_height(e.verts[0][tpos]) - height) * (worn_height(e.verts[1][tpos]) - height) < -1e-9]
        cut = []
        for e in edges:
            a, b = e.verts
            t = (height - worn_height(a[tpos])) / (worn_height(b[tpos]) - worn_height(a[tpos]))
            t = clamp(t, 0.001, 0.999)
            _, made = bmesh.utils.edge_split(e, a, t)
            cut.append(made)
        cut += [v for v in bm.verts if worn(v) and abs(worn_height(v[tpos]) - height) < 1e-5 and v not in set(cut)]
        bmesh.ops.connect_verts(bm, verts=list(set(cut)))
    bmesh.ops.triangulate(bm, faces=bm.faces[:])
    bm.normal_update()

    def middle(f):
        return sum(worn_height(v[tpos]) for v in f.verts) / len(f.verts)

    cover = [f for f in bm.faces if all(worn(v) for v in f.verts) and HEM < middle(f) < WAIST_TOP]
    made = bmesh.ops.duplicate(bm, geom=list({v for f in cover for v in f.verts}) + list({e for f in cover for e in f.edges}) + cover)
    twin = made["vert_map"]
    cloth_faces = [g for g in made["geom"] if isinstance(g, bmesh.types.BMFace)]
    cloth = [g for g in made["geom"] if isinstance(g, bmesh.types.BMVert)]
    body = {v: (twin[v].co.copy(), twin[v].normal.copy()) for v in cloth}

    def slack(v):
        """How far the cloth stands off the skin: snug at the waist, loose at the hem, close between the legs."""
        y = worn_height(v[tpos])
        loose = 0.0045 + 0.013 * smoothstep(0.95, HEM, y)
        x, n = v[tpos].x, body[v][1]
        inner = smoothstep(0.25, 0.85, -n.x if x > 0 else n.x) * smoothstep(0.74, 0.82, y)
        return loose * (1 - 0.8 * inner)

    for v in cloth:
        v.co = body[v][0] + body[v][1] * slack(v)
    # Cloth spans the hollows of the body: relax it, then push it back out wherever it touches the skin.
    for _ in range(24):
        smooth = {v: sum((e.other_vert(v).co for e in v.link_edges), Vector()) / len(v.link_edges) for v in cloth if not v.is_boundary}
        for v, at in smooth.items():
            v.co = v.co.lerp(at, 0.5)
            p, n = body[v]
            short = slack(v) * 0.6 - (v.co - p).dot(n)
            if short > 0:
                v.co += n * short
    # Turn the edges in to the skin, so the cloth has a thickness and no gap shows under it.
    rim = [e for e in {e for f in cloth_faces for e in f.edges} if e.is_boundary]
    inner = {}
    for v in {v for e in rim for v in e.verts}:
        n = bm.verts.new(v.co, v)
        up = 0.014 if v[tpos].y < 0.8 else -0.008
        n.co = body[v][0] - body[v][1] * 0.001 + Vector((0, up, 0))
        inner[v] = n
    for e in rim:
        loop = next(l for l in e.link_faces[0].loops if l.edge == e)
        a, b = loop.vert, loop.link_loop_next.vert
        bm.faces.new((b, a, inner[a], inner[b]))
    # Where the relaxed cloth lies in the T-pose: its band, seams and hems are drawn there.
    for v in cloth:
        v[tpos] = sum((frames[order[b]](v.co) * w for b, w in v[layer].items()), Vector())
    # The skin well under the cloth is never seen.
    hidden = [f for f in cover if HEM + 0.045 < min(v[tpos].y for v in f.verts) and max(worn_height(v[tpos]) for v in f.verts) < WAIST_TOP - 0.006]
    bmesh.ops.delete(bm, geom=hidden, context="FACES")
    bmesh.ops.triangulate(bm, faces=[f for f in bm.faces if len(f.verts) > 3])
    bm.verts.ensure_lookup_table()
    bm.normal_update()
    return set(cloth) | set(inner.values())


def bake_occlusion(bm):
    """How open each vertex is to the room, 0..1, from 48 rays over its hemisphere."""
    tree = BVHTree.FromBMesh(bm)
    golden = (1.0 + 5.0 ** 0.5) * 0.5
    rays = []
    for i in range(48):
        u, phi = (i + 0.5) / 48, 2.0 * math.pi * i / golden
        rays.append((math.sqrt(u) * math.cos(phi), math.sqrt(u) * math.sin(phi), math.sqrt(1.0 - u)))
    reach = 0.14
    out = []
    for v in bm.verts:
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


def pixels(name):
    """An asset picture as rows of RGBA, 0..255, top row first."""
    picture = bpy.data.images.load(str(OUT_DIR / name))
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


def main():
    base, body_uvs, all_faces = load_obj(MPFB_DIR / "base.obj")
    groups = json.loads((MPFB_DIR / "vertex_groups.json").read_text())
    rig_spec = json.loads((MPFB_DIR / "rig.game_engine.json").read_text())
    weight_data = json.loads((MPFB_DIR / "weights.game_engine.json").read_text())["weights"]

    # The body keeps the even mix of face types its joints and hand contacts were solved for. The head leans to one.
    shaped = shape_body(base, (0.34, 0.33, 0.33))
    soft = shape_body(base, (0.34, 0.33, 0.33), MUSCLE)
    faced = shape_body(base, (0.10, 0.08, 0.82), MUSCLE)
    order, parents, bind_raw = build_bone_list(shaped, groups, rig_spec)
    chin = bind_raw["neck_01"].y
    top = bind_raw["head"].y
    lift = cube_center(shaped, groups, "joint-head") - cube_center(faced, groups, "joint-head") if "joint-head" in groups else Vector()
    source = [s.lerp(f + lift, smoothstep(chin, top, s.y)) for s, f in zip(soft, faced)]
    bone_idx = {name: i for i, name in enumerate(order)}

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
    print(f"scale {scale:.5f}, arm span x{span:.4f}")
    arm_bones = {n for n in order if n.startswith(("upperarm", "lowerarm", "hand", "thumb", "index", "middle", "ring", "pinky"))}

    def reach(p, side):
        s = "_l" if side > 0 else "_r"
        out = (rest["upperarm" + s] - centre).x * (span - 1)
        return bind["upperarm" + s] + Vector((out, 0, 0)) + (p - bind["upperarm" + s]) * span

    rest_final = {n: centre + (p - centre) * span if n in arm_bones else p for n, p in rest.items()}
    bind_final = {n: reach(p, 1 if n.endswith("_l") else -1) if n in arm_bones else p for n, p in bind.items()}
    rest_final["root"] = bind_final["root"] = Vector()
    frames = {n: Rigid(Quaternion() if n == "root" else turns[n], bind_final[n], rest_final[n]) for n in order}

    bm = bmesh.new()
    layer = bm.verts.layers.deform.new()
    tpos = bm.verts.layers.float_vector.new("rest")
    uv = bm.loops.layers.uv.new("uv")
    made = {}
    for vi in body:
        p = metres(source[vi])
        arm = {1: 0.0, -1: 0.0}
        for b, w in weights[vi]:
            if order[b] in arm_bones:
                arm[1 if order[b].endswith("_l") else -1] += w
        for side, w in arm.items():
            if w:
                p = p.lerp(reach(p, side), w)
        v = bm.verts.new(p)
        for b, w in weights[vi]:
            v[layer][b] = w
        v[tpos] = sum((frames[order[b]](p) * w for b, w in weights[vi]), Vector())
        made[vi] = v
    for face in all_faces:
        if all(vi in made for vi, _ in face):
            f = bm.faces.new([made[vi] for vi, _ in face])
            for loop, (_, t) in zip(f.loops, face):
                loop[uv].uv = body_uvs[t]
    bm.normal_update()
    free_the_ribs(bm, layer, frames, bone_idx)
    seat_the_waist(bm, layer, tpos, bone_idx)
    cloth = dress(bm, layer, tpos, frames, order)

    for side in ("r", "l"):
        split_chain(bm, layer, order, parents, frames, bone_idx, f"lowerarm_{side}", f"hand_{side}", [f"lowerarm_twist{i}_{side}" for i in (1, 2)])
    for side in ("r", "l"):
        split_chain(bm, layer, order, parents, frames, bone_idx, f"upperarm_{side}", f"lowerarm_{side}", [f"upperarm_twist{i}_{side}" for i in (1, 2)])
        split_chain(bm, layer, order, parents, frames, bone_idx, f"thigh_{side}", f"calf_{side}", [f"thigh_twist{i}_{side}" for i in (1, 2)])
    occlusion = bake_occlusion(bm)
    skin_pixels, part_pixels = pixels("skin.webp"), pixels("parts.webp")

    # One output vertex for each place and texture coordinate.
    out, solid, hair = [], [], []
    bm.verts.index_update()

    def pixel(kind, u, v):
        picture = skin_pixels if kind == SKIN else part_pixels
        h, w = picture.shape[:2]
        return picture[min(h - 1, int(clamp(1 - v, 0, 1) * h)), min(w - 1, int(clamp(u, 0, 1) * w))]

    def colour(kind, u, v):
        if kind == SHORTS:
            return (38, 43, 54)
        return tuple(int(c) for c in pixel(kind, u, v)[:3])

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
        corners = []
        for loop in f.loops:
            v = loop.vert
            kind = SHORTS if v in cloth else SKIN
            pairs = sorted(((b, w) for b, w in v[layer].items() if w > 1e-4), key=lambda kv: -kv[1])[:4]
            total = sum(w for _, w in pairs)
            pairs = [(b, w / total) for b, w in pairs]
            named = [(order[b], w) for b, w in pairs]
            t = loop[uv].uv if kind == SKIN else (v[tpos].x, worn_height(v[tpos]))
            corners.append(emit((v.index, kind), v.co, v.normal, tuple(t), pairs, kind, occlusion[v.index],
                                fibre(v[tpos], named[0][0]), relax_amount(named[0][0], named, v[tpos])))
        solid += corners

    head = [(bone_idx["head"], 1.0)]

    def clear(face, uvs):
        """The eye's outer shell is glass, painted fully transparent."""
        x, y, w, h = PARTS[EYE]
        u, v = (sum(uvs[t][i] for _, t in face) / len(face) for i in (0, 1))
        return part_pixels[y + min(h - 1, int((1 - v) * h)), x + min(w - 1, int(u * w)), 3] < 128

    for kind, name in ((EYE, EYE_ASSET), (HAIR, HAIR_ASSET), (BROW, BROW_ASSET), (LASH, LASH_ASSET)):
        verts, uvs, faces = fit_part(name, source)
        part = bmesh.new()
        ids = [part.verts.new(metres(v)) for v in verts]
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
        x, y, w, h = PARTS[kind]
        target = solid if kind == EYE else hair
        for f in part.faces:
            for loop in f.loops:
                u, v = loop[t_layer].uv
                at = ((x + clamp(u, 0, 1) * w) / PARTS_SIZE[0], 1 - (y + (1 - clamp(v, 0, 1)) * h) / PARTS_SIZE[1])
                target.append(emit((name, loop.vert.index), loop.vert.co, loop.vert.normal, at, head, kind, 1.0, 0.5, 0.0))
        print(f"{name}: {len(part.verts)} vertices, {len(part.faces)} triangles")

    clips = retarget_clips(order, parents, rest_final)
    write_model(order, parents, frames, out, solid, hair, clips)
    bm.free()


def write_model(order, parents, frames, verts, solid, hair, clips):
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
    put("II", len(solid), len(hair))
    put(f"{len(solid) + len(hair)}H", *solid, *hair)
    put("I", len(clips))
    rest_pelvis = frames["pelvis"].rest
    for name, fps, motion in clips:
        text(name)
        put("fI", fps, len(motion))
        for shift, turns in motion:
            put("3f", *(rest_pelvis + shift))
            for q in turns:
                put("4f", *q)
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    target = OUT_DIR / "mannequin.bin"
    target.write_bytes(data.getvalue())
    print(f"Wrote {target.name} v{VERSION}: {len(order)} bones, {len(verts)} vertices, {len(solid) // 3} + {len(hair) // 3} triangles, {len(clips)} clips, {target.stat().st_size:,} bytes")


if __name__ == "__main__":
    main()
