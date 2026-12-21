"""Build the CC0 sculpted athletic studio figure (mannequin.bin v2) from MakeHuman hm08 + MPFB2 assets.

Run inside Blender (for fast BVH raycast Ambient Occlusion & smooth normals):
    blender --background --python tools/figure/build_athlete.py

Inputs (in tools/figure/source/mpfb/, from github.com/makehumancommunity/mpfb2 src/mpfb/data; MPFB_DIR overrides):
  - base.obj (MakeHuman hm08, CC0 1.0)
  - maxmuscle_lean.target.gz, maxmuscle_avg.target.gz, ideal_props.target.gz (CC0 1.0)
  - vertex_groups.json, rig.game_engine.json, weights.game_engine.json (CC0 1.0)
  - tools/figure/source/mannequin.glb & tools/figure/source/clips/*.glb (for retargeting CC0 clips)

Output:
  - app/src/main/assets/figure/mannequin.bin (ATFG version 2: positions, normals, joints, weights,
    material [0=skin, 1=shorts, 2=waistband], baked AO [0..255], muscle fiber striation [0..255],
    indices, and retargeted clips).
"""

import gzip
import io
import json
import math
import os
import struct
import sys
from collections import defaultdict
from pathlib import Path

import bmesh
import bpy
from mathutils import Matrix, Quaternion, Vector
from mathutils.bvhtree import BVHTree

VERSION = 2
CLIP_FPS = 30.0
TARGET_HEIGHT = 1.83

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "tools/figure/source"
MPFB_DIR = Path(os.environ.get("MPFB_DIR", str(SOURCE / "mpfb")))
OUT = ROOT / "app/src/main/assets/figure/mannequin.bin"
PREVIEW_OUT = Path(os.environ.get("PREVIEW_OUT", str(ROOT / "build/figure/athlete_preview.png")))

COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}
FORMATS = {5120: "b", 5121: "B", 5122: "h", 5123: "H", 5125: "I", 5126: "f"}
NORMALIZE = {"b": 127.0, "B": 255.0, "h": 32767.0, "H": 65535.0}


def clamp(v, lo, hi):
    return lo if v < lo else (hi if v > hi else v)


def smoothstep(e0, e1, x):
    t = clamp((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def load_obj(path: Path):
    verts = []
    faces = []
    with path.open("r") as f:
        for line in f:
            if line.startswith("v "):
                parts = line.split()
                verts.append(Vector((float(parts[1]), float(parts[2]), float(parts[3]))))
            elif line.startswith("f "):
                parts = line.split()[1:]
                idx = [int(p.split("/")[0]) - 1 for p in parts]
                faces.append(idx)
    return verts, faces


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


def smooth_armpits(bm):
    """Smooth the slight armpit crease left by raising MakeHuman's A-pose arms to a horizontal T-pose."""
    bm.verts.ensure_lookup_table()
    bm.normal_update()
    armpit_verts = [
        v for v in bm.verts
        if 1.30 < v.co.y < 1.44 and 0.14 < abs(v.co.x) < 0.25 and abs(v.co.z) < 0.09
    ]
    for _ in range(5):
        bmesh.ops.smooth_vert(bm, verts=armpit_verts, factor=0.45, use_axis_x=True, use_axis_y=True, use_axis_z=True)
    bm.normal_update()


def cut_clean_shorts_and_sculpt(bm, dvert_layer, order):
    """Cut razor-sharp horizontal edge loops for the fitted dark gym shorts waistband & leg hems,
    split material boundaries so zero Gouraud color bleeds across seams, and add subtle anatomical muscle relief."""
    WAIST_TOP = 0.990
    WAIST_BOT = 0.956
    HEM_Y = 0.750

    shorts_bones = {i for i, n in enumerate(order) if n in ("pelvis", "spine_01", "thigh_l", "thigh_r")}

    def is_shorts_zone(v):
        # Exclude hands/arms/forearms (which in T-pose are at y ~ 1.44 anyway, well above 0.99)
        dv = v[dvert_layer]
        if not dv:
            return False
        best_b = max(dv.items(), key=lambda kv: kv[1])[0]
        return best_b in shorts_bones

    # 1. Cut exact horizontal loops at WAIST_TOP, WAIST_BOT, and HEM_Y (plus 2mm bevel loops)
    for cut_y in (WAIST_TOP, WAIST_BOT, HEM_Y):
        geom = [f for f in bm.faces if any(is_shorts_zone(v) for v in f.verts)]
        edges = list({e for f in geom for e in f.edges})
        verts = list({v for f in geom for v in f.verts})
        bmesh.ops.bisect_plane(
            bm,
            geom=geom + edges + verts,
            plane_co=Vector((0.0, cut_y, 0.0)),
            plane_no=Vector((0.0, 1.0, 0.0)),
            dist=1e-4,
        )
        bm.verts.ensure_lookup_table()
        bm.edges.ensure_lookup_table()
        bm.faces.ensure_lookup_table()

    # 2. Triangulate cleanly after plane cuts
    bmesh.ops.triangulate(bm, faces=bm.faces[:])
    bm.verts.ensure_lookup_table()
    bm.edges.ensure_lookup_table()
    bm.faces.ensure_lookup_table()

    # 3. Classify each face by its centroid Y -> razor-clean material assignment!
    face_mat = {}
    for f in bm.faces:
        cy = sum(v.co.y for v in f.verts) / len(f.verts)
        in_zone = any(is_shorts_zone(v) for v in f.verts)
        if in_zone and HEM_Y <= cy <= WAIST_TOP:
            face_mat[f] = 2 if cy >= WAIST_BOT else 1
        else:
            face_mat[f] = 0

    # 4. Split edges where adjacent faces have different materials -> ZERO color bleed in Gouraud drawVertices!
    seam_edges = []
    for e in bm.edges:
        if len(e.link_faces) == 2 and face_mat[e.link_faces[0]] != face_mat[e.link_faces[1]]:
            seam_edges.append(e)
    if seam_edges:
        bmesh.ops.split_edges(bm, edges=seam_edges)
        bm.verts.ensure_lookup_table()
        bm.faces.ensure_lookup_table()

    bm.verts.index_update()
    bm.normal_update()

    # Re-resolve material per vertex from its linked faces (now every vertex has a single unambiguous material!)
    materials = [0] * len(bm.verts)
    for f in bm.faces:
        cy = sum(v.co.y for v in f.verts) / len(f.verts)
        in_zone = any(is_shorts_zone(v) for v in f.verts)
        m = (2 if cy >= WAIST_BOT else 1) if (in_zone and HEM_Y <= cy <= WAIST_TOP) else 0
        for v in f.verts:
            materials[v.index] = m

    # 5. Subtle 3D relief: crisp shorts rim + sculpted anatomical muscle contours (pecs, 6-pack abs, delts, quads, calves, back)
    v_bone_name = []
    for v in bm.verts:
        dv = v[dvert_layer]
        best_b = max(dv.items(), key=lambda kv: kv[1])[0] if dv else 0
        v_bone_name.append(order[best_b])

    for v in bm.verts:
        x, y, z = v.co.x, v.co.y, v.co.z
        ax = abs(x)
        n = v.normal
        bone = v_bone_name[v.index]
        mat = materials[v.index]

        if mat == 2:
            v.co += n * 0.0036
            continue
        elif mat == 1:
            v.co += n * 0.0026
            continue

        disp = 0.0
        # Pectorals (broad athletic chest shelf + sternum separation)
        if z > 0.04 and 1.24 < y < 1.46 and ax < 0.20:
            pec_h = smoothstep(1.245, 1.275, y) * (1.0 - smoothstep(1.42, 1.46, y))
            pec_x = smoothstep(0.012, 0.040, ax) * (1.0 - smoothstep(0.155, 0.195, ax))
            sternum_groove = (1.0 - smoothstep(0.0, 0.020, ax)) * pec_h
            under_pec = math.exp(-((y - 1.268) / 0.011) ** 2) * pec_x
            disp += 0.0040 * pec_h * pec_x - 0.0024 * sternum_groove - 0.0022 * under_pec

        # 6-pack rectus abdominis & linea alba
        if z > 0.03 and 0.995 < y < 1.255 and ax < 0.095:
            ab_env = smoothstep(1.00, 1.03, y) * (1.0 - smoothstep(1.23, 1.255, y))
            ab_col = smoothstep(0.010, 0.026, ax) * (1.0 - smoothstep(0.062, 0.088, ax))
            wave = 0.5 + 0.5 * math.cos((y - 1.18) * 2.0 * math.pi / 0.076)
            linea_alba = (1.0 - smoothstep(0.0, 0.015, ax)) * ab_env
            semilunaris = math.exp(-((ax - 0.075) / 0.012) ** 2) * ab_env
            disp += (0.0030 * wave * ab_col * ab_env) - 0.0020 * linea_alba - 0.0016 * semilunaris

        # Obliques & serratus
        if 1.00 < y < 1.27 and 0.085 < ax < 0.185 and z > -0.05:
            ob_env = smoothstep(1.00, 1.05, y) * (1.0 - smoothstep(1.23, 1.27, y))
            disp += 0.0020 * ob_env * smoothstep(0.085, 0.12, ax)

        # Deltoid cap & arm separation
        if bone in ("upperarm_l", "upperarm_r", "clavicle_l", "clavicle_r") and 1.34 < y < 1.55 and 0.17 < ax < 0.35:
            delt_cap = smoothstep(0.18, 0.23, ax) * (1.0 - smoothstep(0.30, 0.35, ax))
            delt_groove = math.exp(-((ax - 0.320) / 0.015) ** 2)
            disp += 0.0032 * delt_cap - 0.0020 * delt_groove

        # Quadriceps sweep above knee
        if bone in ("thigh_l", "thigh_r") and 0.49 < y < 0.695 and z > 0.0:
            q_env = smoothstep(0.495, 0.54, y) * (1.0 - smoothstep(0.68, 0.695, y))
            disp += 0.0024 * q_env * smoothstep(0.0, 0.06, z)

        # Calves gastrocnemius
        if bone in ("calf_l", "calf_r") and 0.24 < y < 0.45 and z < -0.02:
            c_env = smoothstep(0.24, 0.31, y) * (1.0 - smoothstep(0.41, 0.45, y))
            disp += 0.0024 * c_env * smoothstep(-0.02, -0.07, z)

        # Mid-back spine furrow
        if z < -0.05 and 1.00 < y < 1.48 and ax < 0.045:
            furrow = (1.0 - smoothstep(0.0, 0.028, ax)) * smoothstep(1.00, 1.08, y) * (1.0 - smoothstep(1.44, 1.49, y))
            disp -= 0.0030 * furrow

        if disp != 0.0:
            v.co += n * disp

    bm.normal_update()
    return materials, v_bone_name


def bake_ao_and_fibers(bm, materials, v_bone_name):
    """Bake per-vertex Studio Ambient Occlusion + subtle anatomical cavity + directional muscle fiber striations."""
    bvh = BVHTree.FromBMesh(bm)
    bm.verts.ensure_lookup_table()
    bm.normal_update()

    # Deterministic Fibonacci hemisphere sample directions (40 rays per vertex -> fast & noise-free!)
    N_RAYS = 40
    hemi_dirs = []
    golden = (1.0 + 5.0 ** 0.5) * 0.5
    for i in range(N_RAYS):
        # Cosine-weighted hemisphere around +Z
        u = (i + 0.5) / N_RAYS
        phi = 2.0 * math.pi * i / golden
        r = math.sqrt(u)
        z = math.sqrt(max(0.0, 1.0 - u))
        hemi_dirs.append(Vector((r * math.cos(phi), r * math.sin(phi), z)))

    ao = [1.0] * len(bm.verts)
    fiber = [0.5] * len(bm.verts)
    MAX_DIST = 0.22

    for v in bm.verts:
        p = v.co
        n = v.normal.normalized()
        if n.length < 0.5:
            n = Vector((0.0, 0.0, 1.0))

        # Tangent frame around n
        up = Vector((0.0, 1.0, 0.0)) if abs(n.y) < 0.9 else Vector((1.0, 0.0, 0.0))
        t1 = up.cross(n).normalized()
        t2 = n.cross(t1).normalized()

        origin = p + n * 0.0025
        occ = 0.0
        for d in hemi_dirs:
            ray = t1 * d.x + t2 * d.y + n * d.z
            hit_loc, _, _, dist = bvh.ray_cast(origin, ray, MAX_DIST)
            if hit_loc is not None:
                # Smooth distance falloff so close folds (armpits, fingers, thighs, muscle grooves) darken nicely
                occ += 1.0 - (dist / MAX_DIST)
        ray_ao = 1.0 - 0.62 * (occ / N_RAYS)

        # Discrete mean-curvature cavity: concave creases (between abs, pecs, delts, fingers, spine) get crisp studio depth
        nbrs = [e.other_vert(v) for e in v.link_edges]
        cavity = 0.0
        if nbrs:
            avg_pos = sum((u.co for u in nbrs), Vector((0.0, 0.0, 0.0))) / len(nbrs)
            # Positive when vertex sits IN a groove (average of neighbors is in front of vertex along normal)
            concavity = (avg_pos - p).dot(n)
            cavity = clamp(concavity * 42.0, -0.10, 0.26)

        ao[v.index] = clamp(ray_ao - cavity * 0.65, 0.36, 1.0)

        # ---- Directional anatomical muscle fiber striation (0..1) ----
        x, y, z = p.x, p.y, p.z
        ax = abs(x)
        bone = v_bone_name[v.index]
        # Compute phase along the TRUE physiological muscle fiber direction for each anatomical zone
        if bone in ("upperarm_l", "upperarm_r", "lowerarm_l", "lowerarm_r"):
            # Arms in T-pose run along X; fibers run longitudinally along X -> stripes oscillate across Y/Z angle
            ang = math.atan2(y - 1.44, z)
            phase = ang * 11.0 + ax * 18.0
        elif bone in ("thigh_l", "thigh_r", "calf_l", "calf_r"):
            # Legs run vertically along Y; fibers run longitudinally along Y -> stripes oscillate around circumference
            cx = 0.095 if x > 0 else -0.095
            ang = math.atan2(x - cx, z)
            phase = ang * 12.0 + y * 9.0
        elif z > 0.02 and 1.24 < y < 1.47 and ax < 0.20:
            # Pectorals: fan-shaped fibers radiating from humerus insertion toward sternum!
            ang = math.atan2(y - 1.39, max(0.01, 0.22 - ax))
            phase = ang * 22.0
        elif z > 0.02 and 1.00 < y < 1.26 and ax < 0.09:
            # Abs: vertical longitudinal fibers + subtle horizontal tendinous bands
            phase = ax * 165.0 + math.sin(y * 78.0) * 1.4
        elif 1.00 < y < 1.36 and ax >= 0.085:
            # Obliques & Lats: diagonal 45-degree fibers sweeping toward ribs/pelvis
            phase = (y * 0.72 + ax * 0.69) * 145.0
        elif z < -0.02 and 1.26 < y < 1.54:
            # Upper back & traps: radiating from spine outward toward shoulders
            ang = math.atan2(y - 1.42, ax + 0.02)
            phase = ang * 18.0
        elif z < -0.02 and 0.80 < y < 1.04:
            # Glutes: sweeping diagonally from sacrum toward outer hip
            phase = (y * 0.65 - ax * 0.76) * 130.0
        else:
            phase = (ax * 120.0 + y * 45.0)

        # Crisp striated fiber wave (mostly bright belly with slim dark perimysium lines)
        s = 0.5 + 0.5 * math.sin(phase)
        fiber[v.index] = 0.22 + 0.78 * (s ** 0.75)

    return ao, fiber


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
            # The two new joints inherit it, preserving the captured wrist path.
            for side in ("r", "l"):
                for i in (1, 2):
                    world_delta[f"lowerarm_twist{i}_{side}"] = world_delta[f"lowerarm_{side}"]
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


def render_preview(verts, normals, indices, materials, ao, fiber, out_path: Path):
    """Render a quick 4-panel studio preview directly using the exact shading math we'll put in FigureRenderer.kt!"""
    from PIL import Image, ImageDraw

    W, H = 1400, 760
    img = Image.new("RGB", (W, H), (14, 17, 23))
    draw = ImageDraw.Draw(img)

    panels = [
        ("FRONT (STUDIO PEARL)", 0.0, 0.0, False, False),
        ("3/4 ACTIVE CHEST + ABS + DELTS", 24.0, 6.0, True, False),
        ("BACK ACTIVE LATS + GLUTES", 162.0, 5.0, True, False),
        ("3/4 FULL ANATOMY (ECORCHE)", -22.0, 6.0, True, True),
    ]
    pw = W // 4

    for idx_p, (title, yaw_deg, pitch_deg, show_active, ecorche) in enumerate(panels):
        cx = idx_p * pw + pw // 2
        cy = H // 2 + 20
        scale = 330.0
        yaw = math.radians(yaw_deg)
        pit = math.radians(pitch_deg)
        cyw, syw = math.cos(yaw), math.sin(yaw)
        cpt, spt = math.cos(pit), math.sin(pit)

        # Transform vertices
        v_view = []
        v_scr = []
        v_col = []
        # Lighting vectors
        lx, ly, lz = -0.38, 0.70, 0.60
        ln = math.sqrt(lx * lx + ly * ly + lz * lz)
        lx, ly, lz = lx / ln, ly / ln, lz / ln
        # Fill light (cool steel blue from opposite side)
        fx, fy, fz = 0.62, 0.28, 0.48
        fn = math.sqrt(fx * fx + fy * fy + fz * fz)
        fx, fy, fz = fx / fn, fy / fn, fz / fn
        # Half vector for key specular
        hx, hy, hz = lx, ly, lz + 1.0
        hn = math.sqrt(hx * hx + hy * hy + hz * hz)
        hx, hy, hz = hx / hn, hy / hn, hz / hn

        for vi, (p, n) in enumerate(zip(verts, normals)):
            # Center around mid-body y=0.92
            px, py, pz = p.x, p.y - 0.92, p.z
            # Yaw around Y
            vx = px * cyw + pz * syw
            vz = -px * syw + pz * cyw
            vy = py
            # Pitch around X
            vy2 = vy * cpt - vz * spt
            vz2 = vy * spt + vz * cpt
            v_view.append((vx, vy2, vz2))

            # Mild perspective
            persp = 4.2 / (4.2 - vz2)
            v_scr.append((cx + vx * scale * persp, cy - vy2 * scale * persp))

            nx = n.x * cyw + n.z * syw
            nz = -n.x * syw + n.z * cyw
            ny = n.y
            ny2 = ny * cpt - nz * spt
            nz2 = ny * spt + nz * cpt

            # Studio 3-point lighting
            ndotl = max(0.0, nx * lx + ny2 * ly + nz2 * lz)
            wrap = 0.25 + 0.75 * ((nx * lx + ny2 * ly + nz2 * lz) * 0.5 + 0.5) ** 1.35
            fill = max(0.0, nx * fx + ny2 * fy + nz2 * fz) * 0.24
            spec = max(0.0, nx * hx + ny2 * hy + nz2 * hz) ** 22.0
            rim = (1.0 - max(0.0, nz2)) ** 2.6

            mat = materials[vi]
            a = ao[vi]
            fib = fiber[vi]

            # Active muscle demo weights
            act = 0.0
            if show_active and mat == 0:
                if idx_p in (1, 3):
                    # Chest + Abs + Delts
                    if p.z > 0.02 and 1.24 < p.y < 1.46 and abs(p.x) < 0.19:
                        act = max(act, smoothstep(1.24, 1.28, p.y) * (1.0 - smoothstep(1.42, 1.46, p.y)))
                    if p.z > 0.02 and 1.00 < p.y < 1.25 and abs(p.x) < 0.085:
                        act = max(act, 0.85 * smoothstep(1.00, 1.03, p.y) * (1.0 - smoothstep(1.22, 1.25, p.y)))
                    if 1.34 < p.y < 1.54 and 0.17 < abs(p.x) < 0.34:
                        act = max(act, 0.9 * smoothstep(0.17, 0.22, abs(p.x)) * (1.0 - smoothstep(0.29, 0.34, abs(p.x))))
                elif idx_p == 2:
                    # Lats + Upper back
                    if p.z < -0.02 and 1.05 < p.y < 1.48 and abs(p.x) < 0.20:
                        act = max(act, smoothstep(1.05, 1.12, p.y) * (1.0 - smoothstep(1.43, 1.49, p.y)))

            if mat == 1:
                br, bg, bb = 38.0, 44.0, 54.0
                sp_gain = 0.08
                rim_gain = 0.20
            elif mat == 2:
                br, bg, bb = 26.0, 31.0, 39.0
                sp_gain = 0.18
                rim_gain = 0.26
            elif ecorche:
                # Deep anatomical muscle red with pale tendons at extremities
                tendon = 0.25 if (p.y < 0.14 or abs(p.x) > 0.68 or p.y > 1.56) else 0.0
                if tendon > 0:
                    br, bg, bb = 212.0, 214.0, 220.0
                else:
                    fmod = 0.62 + 0.38 * fib
                    br, bg, bb = 172.0 * fmod, 48.0 * fmod, 46.0 * fmod
                sp_gain = 0.28
                rim_gain = 0.30
            else:
                # Matte pearl-white studio mannequin
                br, bg, bb = 232.0, 236.0, 244.0
                sp_gain = 0.22
                rim_gain = 0.34

            if act > 0.02 and mat == 0:
                fmod = 0.68 + 0.32 * fib
                mr, mg, mb = 248.0 * fmod, 66.0 * fmod, 64.0 * fmod
                br = br * (1.0 - act) + mr * act
                bg = bg * (1.0 - act) + mg * act
                bb = bb * (1.0 - act) + mb * act
                sp_gain += 0.18 * act

            emissive = 0.18 * act
            r = (br * (wrap * a + emissive) + br * fill * 0.78 * a) + spec * sp_gain * 255.0 + rim * rim_gain * 185.0
            g = (bg * (wrap * a + emissive) + bg * fill * 0.90 * a) + spec * sp_gain * 255.0 + rim * rim_gain * 220.0
            b = (bb * (wrap * a + emissive) + bb * fill * 1.12 * a) + spec * sp_gain * 255.0 + rim * rim_gain * 255.0
            v_col.append((int(clamp(r, 0, 255)), int(clamp(g, 0, 255)), int(clamp(b, 0, 255))))

        # Backface cull & painter's sort
        tris = []
        for t in range(0, len(indices), 3):
            a_i, b_i, c_i = indices[t], indices[t + 1], indices[t + 2]
            ax, ay, az = v_view[a_i]
            bx, by, bz = v_view[b_i]
            cxv, cyv, cz = v_view[c_i]
            if (bx - ax) * (cyv - ay) - (by - ay) * (cxv - ax) <= 0.0:
                continue
            tris.append(((az + bz + cz), a_i, b_i, c_i))
        tris.sort(key=lambda item: item[0])

        for _, a_i, b_i, c_i in tris:
            c0, c1, c2 = v_col[a_i], v_col[b_i], v_col[c_i]
            col = ((c0[0] + c1[0] + c2[0]) // 3, (c0[1] + c1[1] + c2[1]) // 3, (c0[2] + c1[2] + c2[2]) // 3)
            draw.polygon([v_scr[a_i], v_scr[b_i], v_scr[c_i]], fill=col)

        draw.text((idx_p * pw + 18, 18), title, fill=(220, 226, 236))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    img.save(out_path)
    print(f"Saved preview to {out_path}")


def main():
    print("Loading MakeHuman CC0 hm08 base mesh & athletic morph targets...")
    all_verts, all_faces = load_obj(MPFB_DIR / "base.obj")
    vgroups = json.loads((MPFB_DIR / "vertex_groups.json").read_text())
    rig_spec = json.loads((MPFB_DIR / "rig.game_engine.json").read_text())
    weight_data = json.loads((MPFB_DIR / "weights.game_engine.json").read_text())["weights"]

    # Apply universal athletic male base + lean max-muscle + ideal proportions morphs (all CC0 1.0)
    apply_target(all_verts, MPFB_DIR / "african_male.target.gz", 0.34)
    apply_target(all_verts, MPFB_DIR / "asian_male.target.gz", 0.33)
    apply_target(all_verts, MPFB_DIR / "caucasian_male.target.gz", 0.33)
    apply_target(all_verts, MPFB_DIR / "maxmuscle_lean.target.gz", 0.85)
    apply_target(all_verts, MPFB_DIR / "maxmuscle_avg.target.gz", 0.15)
    apply_target(all_verts, MPFB_DIR / "ideal_props.target.gz", 0.90)

    # Keep the body (0..13379) and the two eyeballs MakeHuman fits into the eye sockets; drop the other helpers.
    kept = [vi for lo, hi in vgroups["body"] for vi in range(lo, hi + 1)]
    for group in ("helper-l-eye", "helper-r-eye"):
        kept += [vi for lo, hi in vgroups[group] for vi in range(lo, hi + 1)]
    remap = {vi: k for k, vi in enumerate(kept)}
    source_verts = all_verts
    all_verts = [source_verts[vi] for vi in kept]
    body_count = len(kept)
    body_faces = [[remap[vi] for vi in f] for f in all_faces if all(vi in remap for vi in f)]
    print(f"Body mesh: {body_count} verts (with eyes), {len(body_faces)} faces")

    # Build 66-bone hierarchy from morphed joint cubes
    order, parents, rest_a_pos = build_bone_list(source_verts, vgroups, rig_spec)
    bone_idx = {name: i for i, name in enumerate(order)}
    print(f"Skeleton: {len(order)} bones")

    # Gather top-4 bone weights per body vertex from weights.game_engine.json
    per_vert_w = [[] for _ in range(body_count)]
    for mpfb_bname, pairs in weight_data.items():
        bname = "root" if mpfb_bname == "Root" else mpfb_bname
        if bname not in bone_idx:
            continue
        bi = bone_idx[bname]
        for vi, w in pairs:
            k = remap.get(vi)
            if k is not None and w > 1e-4:
                per_vert_w[k].append((bi, float(w)))

    # Normalize to top 4 influences per vertex
    skin_j = []
    skin_w = []
    for vi in range(body_count):
        lst = sorted(per_vert_w[vi], key=lambda item: -item[1])[:4]
        if not lst:
            lst = [(bone_idx["pelvis"], 1.0)]
        tot = sum(w for _, w in lst) or 1.0
        lst = [(bi, w / tot) for bi, w in lst]
        while len(lst) < 4:
            lst.append((lst[0][0], 0.0))
        skin_j.append([bi for bi, _ in lst])
        skin_w.append([w for _, w in lst])

    # Pose cleanly from A-pose to T-pose (arms horizontal, palms down, thumbs forward, straight legs)
    t_wpos, t_wrot = compute_tpose_deltas(order, parents, rest_a_pos)

    # Skin body vertices into T-pose
    t_verts = []
    for vi in range(body_count):
        p0 = all_verts[vi]
        acc = Vector((0.0, 0.0, 0.0))
        for k in range(4):
            w = skin_w[vi][k]
            if w == 0.0:
                continue
            bi = skin_j[vi][k]
            bname = order[bi]
            # Transform vertex by bone's A->T rigid transform
            dp = p0 - rest_a_pos[bname]
            acc += (t_wpos[bname] + t_wrot[bname] @ dp) * w
        t_verts.append(acc)

    # Normalize scale to exact TARGET_HEIGHT (1.83m), soles at Y=0, X centered
    min_y = min(v.y for v in t_verts)
    max_y = max(v.y for v in t_verts)
    scale = TARGET_HEIGHT / (max_y - min_y)
    mid_x = 0.5 * (min(v.x for v in t_verts) + max(v.x for v in t_verts))

    def norm_pt(v: Vector) -> Vector:
        return Vector(((v.x - mid_x) * scale, (v.y - min_y) * scale, v.z * scale))

    t_verts = [norm_pt(v) for v in t_verts]
    bone_pos = {name: norm_pt(t_wpos[name]) for name in order}
    # Scale the complete arm chains about the shoulder midline, including the
    # finger offsets. Uniform scaling preserves both hands' solved contacts.
    shoulder = bone_pos["upperarm_l"]
    centre = Vector((0, shoulder.y, shoulder.z))
    span_scale = (TARGET_HEIGHT * 1.015) / (max(v.x for v in t_verts) - min(v.x for v in t_verts))

    def fit_span(v):
        # Feather into the chest and leave the neck, trunk and lower body alone.
        blend = clamp((abs(v.x) - 0.10) / (abs(shoulder.x) - 0.10), 0, 1) * clamp((v.y - 1.18) / 0.14, 0, 1)
        return v + (v - centre) * ((span_scale - 1) * blend * blend * (3 - 2 * blend))

    t_verts = [fit_span(v) for v in t_verts]
    bone_pos = {name: fit_span(v) for name, v in bone_pos.items()}
    # Place root cleanly at floor origin (0, 0, 0)
    bone_pos["root"] = Vector((0.0, 0.0, 0.0))

    # Build Blender BMesh with real deform layer so bisect_plane & split_edges interpolate bone weights automatically!
    bm = bmesh.new()
    dvert_layer = bm.verts.layers.deform.new()
    for vi, p in enumerate(t_verts):
        bv = bm.verts.new(p)
        dv = bv[dvert_layer]
        for k in range(4):
            if skin_w[vi][k] > 0.0:
                dv[skin_j[vi][k]] = skin_w[vi][k]
    bm.verts.ensure_lookup_table()

    for f in body_faces:
        bm.faces.new([bm.verts[vi] for vi in f])
    bm.verts.ensure_lookup_table()
    bm.faces.ensure_lookup_table()
    bm.normal_update()

    # 1. Smooth the armpit crease left by raising the arms; the head stays MakeHuman's own sculpted head.
    smooth_armpits(bm)

    # 2. Razor-sharp bisected shorts seams + subtle anatomical muscle relief
    materials, v_bone_name = cut_clean_shorts_and_sculpt(bm, dvert_layer, order)

    # Split each forearm into thirds. The pose solver shares palm roll across this
    # straight chain so the skin near the elbow need not follow the entire turn.
    for side in ("r", "l"):
        forearm, hand = f"lowerarm_{side}", f"hand_{side}"
        chain = [forearm, f"lowerarm_twist1_{side}", f"lowerarm_twist2_{side}"]
        axis = bone_pos[hand] - bone_pos[forearm]
        for i, name in enumerate(chain[1:], 1):
            parents[name] = chain[i - 1]
            bone_pos[name] = bone_pos[forearm] + axis * (i / len(chain))
            bone_idx[name] = len(order)
            order.append(name)
        parents[hand] = chain[-1]
        for v in bm.verts:
            dv = v[dvert_layer]
            weight = dv.get(bone_idx[forearm], 0.0)
            if weight:
                along = (v.co - bone_pos[forearm]).dot(axis) / axis.length_squared
                position = clamp(along * len(chain) - 0.5, 0.0, len(chain) - 1)
                for i, name in enumerate(chain):
                    dv[bone_idx[name]] = weight * max(0.0, 1.0 - abs(position - i))

    # 3. Extract normalized top-4 skin weights for every final vertex
    pelvis_id = bone_idx["pelvis"]
    final_j = []
    final_w = []
    for v in bm.verts:
        dv = v[dvert_layer]
        lst = sorted(((bi, float(w)) for bi, w in dv.items() if w > 1e-4), key=lambda kv: -kv[1])[:4]
        if not lst:
            lst = [(pelvis_id, 1.0)]
        tot = sum(w for _, w in lst) or 1.0
        lst = [(bi, w / tot) for bi, w in lst]
        while len(lst) < 4:
            lst.append((lst[0][0], 0.0))
        final_j.append([bi for bi, _ in lst])
        final_w.append([w for _, w in lst])

    # Bake real multi-ray Studio Ambient Occlusion + cavity + directional muscle fiber striations
    print("Baking 40-ray hemisphere Ambient Occlusion, cavity shading & directional muscle fibers...")
    ao, fiber = bake_ao_and_fibers(bm, materials, v_bone_name)

    # Extract final arrays (ensure consistent outward CCW winding)
    bm.normal_update()
    final_verts = [v.co.copy() for v in bm.verts]
    final_normals = [v.normal.normalized() for v in bm.verts]
    final_indices = []
    for f in bm.faces:
        if len(f.verts) != 3:
            continue
        a, b, c = f.verts[0], f.verts[1], f.verts[2]
        # Verify triangle winding matches vertex normal
        fn = (b.co - a.co).cross(c.co - a.co)
        vn = a.normal + b.normal + c.normal
        if fn.dot(vn) < 0:
            final_indices.extend([a.index, c.index, b.index])
        else:
            final_indices.extend([a.index, b.index, c.index])

    bm.free()

    # Verify rest palm direction matches FigureSkeleton's expectation!
    for side, sgn in (("r", -1.0), ("l", 1.0)):
        f_vec = (bone_pos[f"middle_01_{side}"] - bone_pos[f"hand_{side}"]).normalized()
        across = bone_pos[f"index_01_{side}"] - bone_pos[f"pinky_01_{side}"]
        ts = (across - f_vec * across.dot(f_vec)).normalized()
        palm = f_vec.cross(ts).normalized() * sgn
        thumb_tip = bone_pos[f"thumb_04_leaf_{side}"] - bone_pos[f"hand_{side}"]
        print(f"Rest hand_{side}: fingers={tuple(round(x,3) for x in f_vec)}, palm={tuple(round(x,3) for x in palm)}, thumb.palm={round(thumb_tip.dot(palm), 4)}")
        assert palm.y < -0.9, f"hand_{side} palm not facing down: {palm}"

    if "PREVIEW_OUT" in os.environ:
        render_preview(final_verts, final_normals, final_indices, materials, ao, fiber, PREVIEW_OUT)

    # Retarget CC0 clips
    clips = retarget_clips(order, parents, bone_pos)

    # Write mannequin.bin v2
    out = io.BytesIO()
    out.write(b"ATFG")
    out.write(struct.pack("<II", VERSION, len(order)))
    for i, name in enumerate(order):
        p = parents[name]
        p_idx = bone_idx[p] if p is not None else -1
        local_t = bone_pos[name] - bone_pos[p] if p is not None else bone_pos[name]
        # Identity rest rotation & scale, pure translation inverse bind matrix (column-major)!
        wp = bone_pos[name]
        ibm = (
            1.0, 0.0, 0.0, 0.0,
            0.0, 1.0, 0.0, 0.0,
            0.0, 0.0, 1.0, 0.0,
            -wp.x, -wp.y, -wp.z, 1.0,
        )
        nb = name.encode("utf-8")
        out.write(struct.pack("<B", len(nb)) + nb)
        out.write(struct.pack("<h", p_idx))
        out.write(struct.pack("<3f", local_t.x, local_t.y, local_t.z))
        out.write(struct.pack("<4f", 0.0, 0.0, 0.0, 1.0))
        out.write(struct.pack("<3f", 1.0, 1.0, 1.0))
        out.write(struct.pack("<16f", *ibm))

    out.write(struct.pack("<I", len(final_verts)))
    for i in range(len(final_verts)):
        p = final_verts[i]
        n = final_normals[i]
        ao_b = int(round(clamp(ao[i], 0.0, 1.0) * 255.0))
        fib_b = int(round(clamp(fiber[i], 0.0, 1.0) * 255.0))
        out.write(struct.pack("<3f3f", p.x, p.y, p.z, n.x, n.y, n.z))
        out.write(struct.pack("<4B", *final_j[i]))
        out.write(struct.pack("<4f", *final_w[i]))
        out.write(struct.pack("<3B", materials[i], ao_b, fib_b))

    out.write(struct.pack("<I", len(final_indices)))
    out.write(struct.pack(f"<{len(final_indices)}H", *final_indices))

    out.write(struct.pack("<I", len(clips)))
    pelvis_local_rest = bone_pos["pelvis"] - bone_pos["root"]
    for cname, fps, frames in clips:
        nb = cname.encode("utf-8")
        out.write(struct.pack("<B", len(nb)) + nb)
        out.write(struct.pack("<fI", fps, len(frames)))
        for p_delta, rots in frames:
            pt = pelvis_local_rest + p_delta
            out.write(struct.pack("<3f", pt.x, pt.y, pt.z))
            for q in rots:
                out.write(struct.pack("<4f", *q))

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_bytes(out.getvalue())
    shorts_n = sum(1 for m in materials if m > 0)
    print(
        f"Wrote {OUT.relative_to(ROOT)} (v{VERSION}): {len(order)} bones, {len(final_verts)} verts "
        f"({shorts_n} shorts), {len(final_indices) // 3} tris, {len(clips)} clips, {OUT.stat().st_size:,} bytes"
    )


if __name__ == "__main__":
    main()
