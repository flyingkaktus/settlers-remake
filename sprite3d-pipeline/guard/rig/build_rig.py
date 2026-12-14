"""
Blender 5.1 script: Build a clean, game-ready, rigged & animated Low-Poly
Roman Swordsman L1 (Settlers III proportions & design) with baked textures & GLB export.

Outputs in sprite3d-pipeline/guard/rig/:
  - Legionaer_Rig.blend       (editable scene: 9 clean meshes, armature, 3 actions, packed textures)
  - Legionaer_Rig.glb         (game-ready glTF 2.0 with skeleton, baked textures, Idle/Walk/Attack)
  - Legionaer_Albedo.png      (baked 1024x1024 color texture)
  - Legionaer_TorsoMask.png   (player-color mask for dynamic team tinting)
  - Turntable.png             (4 high-res 3D studio views)
  - Animationen.png           (Idle / Walk / Attack pose verification strip)
  - Sprites_6Richtungen.png   (6 Settlers III game directions at 1x & 4x vs original sprites)
"""
import math
from pathlib import Path

import bpy
import bmesh
from mathutils import Euler, Matrix, Vector

OUT_DIR = Path(__file__).resolve().parent
REFS_DIR = OUT_DIR.parent / "legion" / "refs"


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------
def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.context.preferences.filepaths.save_version = 0


def ensure_collection(name, parent=None):
    col = bpy.data.collections.new(name)
    (parent or bpy.context.scene.collection).children.link(col)
    return col


def set_smooth(mesh):
    mesh.polygons.foreach_set("use_smooth", [True] * len(mesh.polygons))
    mesh.update()


def make_mesh_obj(name, bm, col, mat=None):
    mesh = bpy.data.meshes.new(name)
    bm.normal_update()
    bm.to_mesh(mesh)
    bm.free()
    set_smooth(mesh)
    obj = bpy.data.objects.new(name, mesh)
    col.objects.link(obj)
    if mat is not None:
        obj.data.materials.append(mat)
    return obj


def add_uv_sphere(bm, center, radii, segs=16, rings=10, mat_index=0, rot=None):
    r_mat = rot.to_matrix().to_4x4() if rot is not None else Matrix.Identity(4)
    scale = Matrix.Diagonal((radii[0], radii[1], radii[2], 1.0))
    xf = Matrix.Translation(center) @ r_mat @ scale
    res = bmesh.ops.create_uvsphere(bm, u_segments=segs, v_segments=rings, radius=1.0, matrix=xf)
    verts = set(res["verts"])
    for f in bm.faces:
        if all(v in verts for v in f.verts):
            f.material_index = mat_index
    return res["verts"]


def add_lathe(bm, profile_rz, segs=16, center=(0, 0, 0), scale_xy=(1.0, 1.0),
              rot=None, cap_bottom=True, cap_top=True, mat_index=0):
    """Create a clean quad-ring body of revolution from [(r, z), ...] bottom-to-top."""
    r_mat = rot.to_matrix().to_4x4() if rot is not None else Matrix.Identity(4)
    c_vec = Vector(center)
    rings = []
    for r, z in profile_rz:
        ring = []
        for i in range(segs):
            a = 2.0 * math.pi * i / segs
            p = Vector((math.cos(a) * r * scale_xy[0], math.sin(a) * r * scale_xy[1], z))
            p = (r_mat @ p) + c_vec
            ring.append(bm.verts.new(p))
        rings.append(ring)
    new_faces = []
    for k in range(len(rings) - 1):
        r0, r1 = rings[k], rings[k + 1]
        for i in range(segs):
            j = (i + 1) % segs
            f = bm.faces.new((r0[i], r0[j], r1[j], r1[i]))
            f.material_index = mat_index
            new_faces.append(f)
    if cap_bottom and profile_rz[0][0] > 1e-4:
        f = bm.faces.new(list(reversed(rings[0])))
        f.material_index = mat_index
        new_faces.append(f)
    if cap_top and profile_rz[-1][0] > 1e-4:
        f = bm.faces.new(rings[-1])
        f.material_index = mat_index
        new_faces.append(f)
    return rings, new_faces


def add_arc_shell(bm, profile_rz, ang_start_deg, ang_end_deg, segs=12, thickness=0.024,
                  center=(0, 0, 0), scale_xy=(1.0, 1.0), rot=None, mat_index=0):
    """Create a solidified curved armor plate along an azimuth arc (0 deg = +Y back, 180 = -Y front)."""
    r_mat = rot.to_matrix().to_4x4() if rot is not None else Matrix.Identity(4)
    c_vec = Vector(center)
    outer_rings = []
    inner_rings = []
    for r, z in profile_rz:
        ro, ri = [], []
        for i in range(segs):
            a = math.radians(ang_start_deg + (ang_end_deg - ang_start_deg) * i / (segs - 1))
            sx, sy = math.sin(a), math.cos(a)
            po = (r_mat @ Vector((sx * r * scale_xy[0], sy * r * scale_xy[1], z))) + c_vec
            pi = (r_mat @ Vector((sx * max(0.02, r - thickness) * scale_xy[0],
                                  sy * max(0.02, r - thickness) * scale_xy[1], z))) + c_vec
            ro.append(bm.verts.new(po))
            ri.append(bm.verts.new(pi))
        outer_rings.append(ro)
        inner_rings.append(ri)

    nr = len(profile_rz)
    for k in range(nr - 1):
        ro0, ro1 = outer_rings[k], outer_rings[k + 1]
        ri0, ri1 = inner_rings[k], inner_rings[k + 1]
        for i in range(segs - 1):
            bm.faces.new((ro0[i], ro0[i + 1], ro1[i + 1], ro1[i])).material_index = mat_index
            bm.faces.new((ri0[i + 1], ri0[i], ri1[i], ri1[i + 1])).material_index = mat_index
        bm.faces.new((ri0[0], ro0[0], ro1[0], ri1[0])).material_index = mat_index
        bm.faces.new((ro0[-1], ri0[-1], ri1[-1], ro1[-1])).material_index = mat_index
    for i in range(segs - 1):
        bm.faces.new((inner_rings[0][i], inner_rings[0][i + 1],
                      outer_rings[0][i + 1], outer_rings[0][i])).material_index = mat_index
        bm.faces.new((outer_rings[-1][i], outer_rings[-1][i + 1],
                      inner_rings[-1][i + 1], inner_rings[-1][i])).material_index = mat_index
    return outer_rings


def add_tube(bm, points_radii, segs=12, cap_start=True, cap_end=True, mat_index=0, scale_n=1.0, scale_b=1.0):
    """Sweep an elliptical/circular cross section cleanly along 3D polyline [(Vector, radius), ...]."""
    pts = [Vector(p) for p, _ in points_radii]
    rads = [r for _, r in points_radii]
    rings = []
    prev_n = None
    for idx, (p, r) in enumerate(zip(pts, rads)):
        if idx == 0:
            t = (pts[1] - pts[0]).normalized()
        elif idx == len(pts) - 1:
            t = (pts[-1] - pts[-2]).normalized()
        else:
            t = (pts[idx + 1] - pts[idx - 1]).normalized()
        if prev_n is None:
            ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0))
            n = (ref - t * ref.dot(t)).normalized()
        else:
            n = (prev_n - t * prev_n.dot(t)).normalized()
        b = t.cross(n).normalized()
        prev_n = n
        ring = []
        for i in range(segs):
            a = 2.0 * math.pi * i / segs
            v = p + (n * (math.cos(a) * scale_n) + b * (math.sin(a) * scale_b)) * r
            ring.append(bm.verts.new(v))
        rings.append(ring)
    for k in range(len(rings) - 1):
        r0, r1 = rings[k], rings[k + 1]
        for i in range(segs):
            j = (i + 1) % segs
            f = bm.faces.new((r0[i], r0[j], r1[j], r1[i]))
            f.material_index = mat_index
    if cap_start and rads[0] > 1e-4:
        f = bm.faces.new(list(reversed(rings[0])))
        f.material_index = mat_index
    if cap_end and rads[-1] > 1e-4:
        f = bm.faces.new(rings[-1])
        f.material_index = mat_index
    return rings


def add_box(bm, center, size, rot_mat=None, mat_index=0, bevel=0.0):
    existing = set(bm.faces)
    r4 = rot_mat.to_4x4() if rot_mat is not None else Matrix.Identity(4)
    xf = Matrix.Translation(center) @ r4 @ Matrix.Diagonal((size[0], size[1], size[2], 1.0))
    res = bmesh.ops.create_cube(bm, size=1.0, matrix=xf)
    verts = set(res["verts"])
    edges = [e for e in bm.edges if e.verts[0] in verts and e.verts[1] in verts]
    if bevel > 0:
        bmesh.ops.bevel(bm, geom=edges, offset=bevel, segments=2, affect="EDGES", clamp_overlap=True)
    for f in bm.faces:
        if f not in existing:
            f.material_index = mat_index
    return res["verts"]


# ---------------------------------------------------------------------------
# Materials (1999 Blue Byte high-contrast iron Phong sheen + Settlers palette)
# ---------------------------------------------------------------------------
def make_pbr_mat(name, color, metallic=0.0, roughness=0.55, image_path=None,
                 spec=0.5, emission=0.0):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    out.location = (420, 0)
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.location = (80, 0)
    bsdf.inputs["Base Color"].default_value = (*color, 1.0)
    bsdf.inputs["Metallic"].default_value = metallic
    bsdf.inputs["Roughness"].default_value = roughness
    if "Specular IOR Level" in bsdf.inputs:
        bsdf.inputs["Specular IOR Level"].default_value = spec
    if "Emission Strength" in bsdf.inputs and emission > 0:
        bsdf.inputs["Emission Color"].default_value = (*color, 1.0)
        bsdf.inputs["Emission Strength"].default_value = emission
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    if image_path is not None:
        tex = nt.nodes.new("ShaderNodeTexImage")
        tex.location = (-260, 40)
        im = bpy.data.images.load(str(image_path))
        im.pack()
        tex.image = im
        nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
        if "Emission Color" in bsdf.inputs and emission > 0:
            nt.links.new(tex.outputs["Color"], bsdf.inputs["Emission Color"])
    return mat


def create_materials():
    shield_png = OUT_DIR / "_shield_face.png"
    face_png = OUT_DIR / "_face_albedo.png"
    return {
        "skin":        make_pbr_mat("Haut", (0.76, 0.38, 0.13), metallic=0.0, roughness=0.56, spec=0.28),
        "face":        make_pbr_mat("Gesicht", (0.76, 0.38, 0.13), metallic=0.0, roughness=0.54, spec=0.26,
                                    image_path=face_png if face_png.exists() else None),
        "eye_dark":    make_pbr_mat("Augen_Dunkel", (0.022, 0.010, 0.006), metallic=0.0, roughness=0.16, spec=0.85),
        "eye_glint":   make_pbr_mat("Augen_Glanz", (0.96, 0.94, 0.90), metallic=0.0, roughness=0.20, emission=0.35),
        "brow_dark":   make_pbr_mat("Brauen_Dunkel", (0.075, 0.035, 0.014), metallic=0.0, roughness=0.72, spec=0.18),
        # Deep royal-blue player tunic (matches original reference sprites AND bakes white into TorsoMask!)
        "tunic":       make_pbr_mat("Tunika_Spielerfarbe", (0.015, 0.036, 0.34), metallic=0.0, roughness=0.74, spec=0.25),
        # Luminous warm cream-ivory chest yoke, sleeve trim & asymmetric hip sash
        "cream":       make_pbr_mat("Elfenbein_Besatz", (0.98, 0.94, 0.42), metallic=0.0, roughness=0.48, spec=0.28, emission=0.12),
        # Deep midnight-navy Roman chest harness straps
        "harness":     make_pbr_mat("Riemen_Dunkel", (0.010, 0.018, 0.11), metallic=0.0, roughness=0.68, spec=0.22),
        # Authentic 1999 high-contrast slate iron: deep charcoal-blue shadows + ONE broad bright ice-white Phong sheen!
        "steel":       make_pbr_mat("Stahl_Ruestung", (0.24, 0.32, 0.44), metallic=0.88, roughness=0.22, spec=1.0),
        "steel_dark":  make_pbr_mat("Stahl_Dunkel", (0.070, 0.098, 0.16), metallic=0.82, roughness=0.28, spec=0.80),
        "steel_rim":   make_pbr_mat("Stahl_Schildrand", (0.72, 0.84, 0.96), metallic=0.52, roughness=0.18, spec=0.95, emission=0.12),
        # Two-tone faceted Gladius steel: gleaming bright ice-white outer (-X) bevels + cool dark slate inner (+X) bevels
        "blade":       make_pbr_mat("Klinge_Stahl_Hell", (0.84, 0.93, 1.00), metallic=0.42, roughness=0.15, spec=1.0, emission=0.22),
        "blade_inner": make_pbr_mat("Klinge_Stahl_Schatten", (0.16, 0.21, 0.29), metallic=0.78, roughness=0.26, spec=0.75),
        # Rich golden-amber Roman hilt guard & pommel
        "brass":       make_pbr_mat("Bronze_Gold", (0.94, 0.50, 0.06), metallic=0.55, roughness=0.23, spec=0.85, emission=0.06),
        # Warm chestnut-ochre Settlers leather boots, sword grip & wrist bracer
        "leather":     make_pbr_mat("Leder_Braun", (0.36, 0.155, 0.048), metallic=0.0, roughness=0.62, spec=0.28),
        "leather_dark":make_pbr_mat("Leder_Sohle", (0.085, 0.036, 0.014), metallic=0.0, roughness=0.82, spec=0.15),
        "shield_face": make_pbr_mat("Schild_Vorderseite", (0.98, 0.95, 0.62), metallic=0.02, roughness=0.48, spec=0.24,
                                    image_path=shield_png if shield_png.exists() else None, emission=0.12),
        # Deep midnight-navy shield inner back (makes golden-tan nose & face pop cleanly in O & SO!)
        "shield_back": make_pbr_mat("Schild_Rueckseite", (0.005, 0.010, 0.085), metallic=0.04, roughness=0.74, spec=0.18),
    }


# ---------------------------------------------------------------------------
# Geometry Construction (Calibrated to Settlers III 3D visual hull, feet at Z=0, facing -Y)
# ---------------------------------------------------------------------------
def build_geometry(col, mats):
    objs = {}

    # --- 1. KOPF (Seamless Sculpted Settlers Head: wedge nose, eye sockets, plump cheeks, 3D eyes & brows) ---
    bm = bmesh.new()
    hc = Vector((0.0, -0.055, 1.305))
    # Higher-density clean quad sphere so nose, brow, eye sockets & cheeks sculpt seamlessly out of ONE mesh!
    head_verts = add_uv_sphere(bm, hc, (0.214, 0.212, 0.198), segs=36, rings=24, mat_index=0)

    for v in head_verts:
        p = v.co - hc
        if p.y < -0.02:
            # 1) Recessed eye sockets around x = ±0.080, z = +0.038 (world Z = 1.343)
            for sx in (-1.0, 1.0):
                d_eye = ((p.x - sx * 0.080) / 0.056) ** 2 + ((p.z - 0.038) / 0.038) ** 2
                if d_eye < 1.0:
                    v.co.y += 0.026 * (1.0 - d_eye)

            # 2) Strong brow ridge right above eyes (world Z = 1.382)
            d_brow = (p.x / 0.155) ** 2 + ((p.z - 0.076) / 0.030) ** 2
            if d_brow < 1.0:
                v.co.y -= 0.020 * (1.0 - d_brow)

            # 3) Seamless iconic Settlers Roman nose (smooth bridge -> rounded classic Settlers tip, NOT pointy!)
            if -0.052 < p.z < 0.072 and abs(p.x) < 0.092:
                tz = (p.z - 0.004) / (0.068 if p.z >= 0.004 else 0.054)
                tx = p.x / 0.076
                r2 = tx * tx + tz * tz
                if r2 < 1.0:
                    # Smooth plateau/dome profile (1 - r2^1.4)^0.85 gives a rounded nose tip instead of a sharp cone!
                    w = (1.0 - (r2 ** 1.35)) ** 0.85
                    v.co.y -= 0.092 * w
                    v.co.z -= 0.006 * w

            # 4) Plump warm Settlers cheeks around x = ±0.135, z = -0.042 (world Z = 1.263)
            for sx in (-1.0, 1.0):
                d_chk = ((p.x - sx * 0.135) / 0.082) ** 2 + ((p.z + 0.042) / 0.062) ** 2
                if d_chk < 1.0:
                    v.co.y -= 0.022 * (1.0 - d_chk)
                    v.co.x += sx * 0.015 * (1.0 - d_chk)

            # 5) Sturdy rounded chin at x = 0, z = -0.122 (world Z = 1.183)
            d_chin = (p.x / 0.092) ** 2 + ((p.z + 0.122) / 0.052) ** 2
            if d_chin < 1.0:
                v.co.y -= 0.018 * (1.0 - d_chin)

    # Soft rounded nasal bulb embedded right at the tip so profile in W & O is warm and rounded
    add_uv_sphere(bm, (0.0, -0.312, 1.304), (0.044, 0.048, 0.038), segs=14, rings=10, mat_index=1)

    # Real 3D dark glossy Settlers eyes + crisp tiny top-left glint + sculpted dark eyebrows
    for sx in (-1, 1):
        add_uv_sphere(bm, (sx * 0.082, -0.236, 1.342), (0.030, 0.022, 0.032), segs=12, rings=8, mat_index=2)
        add_uv_sphere(bm, (sx * 0.082 + 0.008, -0.254, 1.350), (0.008, 0.006, 0.008), segs=8, rings=6, mat_index=4)
        add_tube(bm, [
            ((sx * 0.042, -0.252, 1.375), 0.014),
            ((sx * 0.084, -0.257, 1.380), 0.016),
            ((sx * 0.122, -0.238, 1.368), 0.012),
        ], segs=8, mat_index=3)

    # Ears tucked neatly under helmet rim + sturdy compact neck sitting right on chest yoke
    for sx in (-1, 1):
        add_uv_sphere(bm, (sx * 0.212, -0.025, 1.305), (0.036, 0.048, 0.056), segs=10, rings=8, mat_index=1)
    add_lathe(bm, [(0.142, 1.11), (0.134, 1.21)], segs=16, center=(0, -0.035, 0), mat_index=1)

    head_obj = make_mesh_obj("Kopf", bm, col)
    head_obj.data.materials.append(mats["face"])       # 0
    head_obj.data.materials.append(mats["skin"])       # 1
    head_obj.data.materials.append(mats["eye_dark"])   # 2
    head_obj.data.materials.append(mats["brow_dark"])  # 3
    head_obj.data.materials.append(mats["eye_glint"])  # 4

    # Cylindrical UV projection around Z: Blender v=1.0 is TOP of image (y_pil=0), v=0.0 is BOTTOM (y_pil=size)!
    uv_layer = head_obj.data.uv_layers.new(name="UVMap")
    for poly in head_obj.data.polygons:
        for li in poly.loop_indices:
            co = head_obj.data.vertices[head_obj.data.loops[li].vertex_index].co
            angle = math.atan2(co.x, -(co.y + 0.055))
            u = 0.5 + angle / (2.0 * math.pi)
            v_uv = 0.5 + (co.z - 1.305) / 0.40
            uv_layer.data[li].uv = (u, max(0.02, min(0.98, v_uv)))
    objs["Kopf"] = head_obj

    # --- 2. HELM (Roman Galea: open face, solid forged crest blade with ZERO gap, deep flared back neck guard) ---
    bm = bmesh.new()
    helm_tilt = Euler((-0.10, 0.0, 0.0))
    dome_prof = [
        (0.234, 0.000),
        (0.244, 0.075),
        (0.232, 0.155),
        (0.190, 0.225),
        (0.116, 0.275),
        (0.020, 0.298),
    ]
    add_lathe(bm, dome_prof, segs=24, center=(0.0, -0.032, 1.384), scale_xy=(1.02, 1.06),
              rot=helm_tilt, cap_bottom=False, cap_top=True, mat_index=0)

    # Crisp dark-steel brow reinforcement rim
    rim_prof = [
        (0.232, -0.011),
        (0.252, -0.003),
        (0.252,  0.022),
        (0.236,  0.030),
    ]
    add_lathe(bm, rim_prof, segs=24, center=(0.0, -0.034, 1.384), scale_xy=(1.02, 1.07),
              rot=helm_tilt, cap_bottom=True, cap_top=True, mat_index=1)

    # SOLID forged Roman crest fin blade (bottom edge anchored deep at Z=1.56 inside dome -> arched ridge Z=1.752!)
    crest_profile = [
        # (y_pos, z_top, half_thick)
        (-0.125, 1.635, 0.012),
        (-0.075, 1.698, 0.022),
        (-0.015, 1.744, 0.026),
        ( 0.035, 1.755, 0.026),
        ( 0.085, 1.712, 0.021),
        ( 0.130, 1.625, 0.012),
    ]
    c_rings = []
    z_base = 1.555
    for yp, zt, ht in crest_profile:
        ring = [
            bm.verts.new(Vector(( 0.0,      yp, zt))),            # 0: top ridge
            bm.verts.new(Vector(( ht,       yp, (zt + z_base)*0.5))),  # 1: right mid
            bm.verts.new(Vector(( ht*0.85,  yp, z_base))),        # 2: right base inside dome
            bm.verts.new(Vector((-ht*0.85,  yp, z_base))),        # 3: left base inside dome
            bm.verts.new(Vector((-ht,       yp, (zt + z_base)*0.5))),  # 4: left mid
        ]
        c_rings.append(ring)
    for k in range(len(c_rings) - 1):
        r0, r1 = c_rings[k], c_rings[k + 1]
        for i in range(5):
            j = (i + 1) % 5
            bm.faces.new((r0[i], r0[j], r1[j], r1[i])).material_index = 0
    bm.faces.new(list(reversed(c_rings[0]))).material_index = 0
    bm.faces.new(c_rings[-1]).material_index = 0

    # Deep flared Roman steel neck & upper-back guard (strictly in back +Y, cheeks & ears open!)
    n_segs = 13
    g_rings = []
    for rad, z, y_off in [
        (0.228, 1.375, -0.01),
        (0.248, 1.290,  0.01),
        (0.272, 1.205,  0.03),
        (0.286, 1.135,  0.045),
    ]:
        ro, ri = [], []
        for i in range(n_segs):
            ang = math.radians(-64 + i * (128.0 / (n_segs - 1)))
            x = math.sin(ang) * rad
            y = math.cos(ang) * rad + y_off
            ro.append(bm.verts.new(Vector((x, y, z))))
            ri.append(bm.verts.new(Vector((x * 0.90, y * 0.90, z))))
        g_rings.append((ro, ri))
    for k in range(len(g_rings) - 1):
        ro0, ri0 = g_rings[k]
        ro1, ri1 = g_rings[k + 1]
        for i in range(n_segs - 1):
            bm.faces.new((ro0[i], ro0[i + 1], ro1[i + 1], ro1[i])).material_index = 0
            bm.faces.new((ri0[i + 1], ri0[i], ri1[i], ri1[i + 1])).material_index = 1
        bm.faces.new((ri0[0], ro0[0], ro1[0], ri1[0])).material_index = 1
        bm.faces.new((ro0[-1], ri0[-1], ri1[-1], ro1[-1])).material_index = 1
    ro_b, ri_b = g_rings[-1]
    for i in range(n_segs - 1):
        bm.faces.new((ro_b[i], ro_b[i + 1], ri_b[i + 1], ri_b[i])).material_index = 1

    helm_obj = make_mesh_obj("Helm", bm, col)
    helm_obj.data.materials.append(mats["steel"])       # 0
    helm_obj.data.materials.append(mats["steel_dark"])  # 1
    objs["Helm"] = helm_obj

    # --- 3. KOERPER (Authentic Settlers III Roman L1 Armor: Royal-Blue Tunic + Cream Yoke & Back Sash + Steel Pectoral & Backplate) ---
    bm = bmesh.new()
    torso_center = (0.0, -0.025, 0.0)
    torso_xy = (1.03, 0.88)

    # A. Base Royal-Blue Tunic (player-colored skirt Z=0.38..0.74 + under-tunic torso Z=0.74..1.15)
    tunic_prof = [
        (0.264, 0.385),
        (0.282, 0.485),
        (0.276, 0.600),
        (0.262, 0.715),
        (0.272, 0.840),
        (0.278, 0.985),
        (0.252, 1.095),
        (0.165, 1.155),
    ]
    add_lathe(bm, tunic_prof, segs=24, center=torso_center, scale_xy=torso_xy,
              cap_bottom=True, cap_top=True, mat_index=0)

    # B. Luminous Cream-Ivory Upper Front Chest Yoke (Z=0.98..1.155 across front -Y, seen in SW, W, SO!)
    yoke_prof = [
        (0.284, 0.980),
        (0.285, 1.045),
        (0.260, 1.108),
        (0.180, 1.158),
    ]
    add_arc_shell(bm, yoke_prof, 114, 246, segs=13, thickness=0.022,
                  center=torso_center, scale_xy=torso_xy, mat_index=1)

    # C. Sculpted Gleaming Steel Pectoral Breastplate (angled slightly upward to catch bright chest steel highlight in SW & SO!)
    pec_prof = [
        (0.278, 0.740),
        (0.308, 0.815),
        (0.304, 0.905),
        (0.286, 0.988),
    ]
    add_arc_shell(bm, pec_prof, 120, 240, segs=13, thickness=0.032,
                  center=torso_center, scale_xy=torso_xy, mat_index=2)

    # Dark midnight-navy Roman chest harness straps framing the breastplate & crossing shoulders
    for sx in (-1, 1):
        add_tube(bm, [
            ((sx * 0.145, -0.175, 1.145), 0.024),
            ((sx * 0.162, -0.244, 1.020), 0.024),
            ((sx * 0.152, -0.274, 0.880), 0.022),
            ((sx * 0.128, -0.260, 0.745), 0.022),
        ], segs=8, mat_index=4)
    add_tube(bm, [
        ((-0.172, -0.252, 0.975), 0.020),
        (( 0.000, -0.280, 0.965), 0.021),
        (( 0.172, -0.252, 0.975), 0.020),
    ], segs=8, mat_index=4)

    # D. Sculpted Dark Slate-Steel Dorsal Backplate (extends seamlessly down to Z=0.730 behind waist sash!)
    back_prof = [
        (0.272, 0.730),
        (0.288, 0.840),
        (0.295, 0.985),
        (0.268, 1.105),
        (0.205, 1.148),
    ]
    add_arc_shell(bm, back_prof, -78, 78, segs=14, thickness=0.026,
                  center=torso_center, scale_xy=torso_xy, mat_index=2)
    for rz in (0.865, 0.975):
        add_arc_shell(bm, [(0.294, rz - 0.012), (0.304, rz), (0.294, rz + 0.012)],
                      -74, 74, segs=12, thickness=0.014,
                      center=torso_center, scale_xy=torso_xy, mat_index=3)

    # E. Asymmetric Cream-Ivory Roman Waist/Hip Sash across back & left shield-flank (matches NO & O without front hula-hoop in SO!)
    sash_prof = [
        (0.274, -0.034),
        (0.288, -0.022),
        (0.288,  0.024),
        (0.274,  0.034),
    ]
    add_arc_shell(bm, sash_prof, -22, 118, segs=14, thickness=0.022,
                  center=(0.0, -0.025, 0.722), scale_xy=torso_xy,
                  rot=Euler((0.04, 0.10, 0.0)), mat_index=1)

    # F. Compact Low-Profile Shoulders (Royal-blue short sleeve + cream cuff + sleek curved steel shoulder guard)
    for sx in (-1, 1):
        add_tube(bm, [
            ((sx * 0.205, -0.025, 1.065), 0.104),
            ((sx * 0.270, -0.025, 0.985), 0.096),
        ], segs=14, mat_index=0)
        add_tube(bm, [
            ((sx * 0.264, -0.025, 0.992), 0.100),
            ((sx * 0.278, -0.025, 0.968), 0.097),
        ], segs=14, mat_index=1)
        add_uv_sphere(bm, (sx * 0.232, -0.020, 1.095), (0.086, 0.112, 0.050),
                      segs=12, rings=8, mat_index=2, rot=Euler((0.0, sx * 0.32, 0.0)))

    body_obj = make_mesh_obj("Koerper", bm, col)
    body_obj.data.materials.append(mats["tunic"])       # 0 (player color -> white in TorsoMask)
    body_obj.data.materials.append(mats["cream"])       # 1
    body_obj.data.materials.append(mats["steel"])       # 2
    body_obj.data.materials.append(mats["steel_dark"])  # 3
    body_obj.data.materials.append(mats["harness"])     # 4
    objs["Koerper"] = body_obj

    # --- 4. ARME (Compact muscular Settlers arms calibrated to exact hand positions) ---
    bm = bmesh.new()
    add_tube(bm, [
        ((-0.265, -0.025, 0.985), 0.086),
        ((-0.325, -0.030, 0.855), 0.084),
        ((-0.342, -0.095, 0.760), 0.078),
        ((-0.345, -0.145, 0.700), 0.070),
    ], segs=14, mat_index=0)
    add_tube(bm, [
        ((-0.338, -0.075, 0.785), 0.083),
        ((-0.344, -0.125, 0.726), 0.077),
    ], segs=14, mat_index=1)
    add_uv_sphere(bm, (-0.345, -0.155, 0.695), (0.074, 0.082, 0.074), segs=12, rings=8, mat_index=0)
    arm_r = make_mesh_obj("Arm.R", bm, col)
    arm_r.data.materials.append(mats["skin"])     # 0
    arm_r.data.materials.append(mats["leather"])  # 1
    objs["Arm.R"] = arm_r

    bm = bmesh.new()
    add_tube(bm, [
        ((0.265, -0.020, 0.985), 0.084),
        ((0.305,  0.015, 0.865), 0.080),
        ((0.285, -0.065, 0.790), 0.072),
    ], segs=14, mat_index=0)
    add_uv_sphere(bm, (0.282, -0.080, 0.785), (0.070, 0.074, 0.070), segs=12, rings=8, mat_index=0)
    arm_l = make_mesh_obj("Arm.L", bm, col)
    arm_l.data.materials.append(mats["skin"])
    objs["Arm.L"] = arm_l

    # --- 5. BEINE & STIEFEL (Sturdy Settlers Legs & Chunky Brown Boots resting cleanly on Z=0.0) ---
    for side, sx in [("R", -0.122), ("L", 0.122)]:
        bm = bmesh.new()
        add_tube(bm, [
            ((sx, -0.015, 0.44), 0.098),
            ((sx, -0.020, 0.32), 0.090),
            ((sx, -0.015, 0.22), 0.086),
        ], segs=14, mat_index=0)
        add_lathe(bm, [
            (0.094, 0.09),
            (0.096, 0.20),
            (0.112, 0.27),
            (0.110, 0.31),
            (0.090, 0.32),
        ], segs=14, center=(sx, -0.015, 0.0), mat_index=1)
        add_uv_sphere(bm, (sx, -0.075, 0.102), (0.106, 0.172, 0.094), segs=14, rings=10, mat_index=1)
        add_lathe(bm, [(0.096, 0.0), (0.104, 0.018), (0.098, 0.036)], segs=14,
                  center=(sx, -0.075, 0.0), scale_xy=(1.0, 1.56), mat_index=2)
        for v in bm.verts:
            if v.co.z < 0.0:
                v.co.z = 0.0
        leg = make_mesh_obj("Bein." + side, bm, col)
        leg.data.materials.append(mats["skin"])
        leg.data.materials.append(mats["leather"])
        leg.data.materials.append(mats["leather_dark"])
        objs["Bein." + side] = leg

    # --- 6. SCHILD (Snug Curved Tall Roman Scutum: top below helmet dome, deep dark navy back, crisp rim) ---
    bm = bmesh.new()
    sh_n = Vector((0.905, -0.400, -0.145)).normalized()
    v_raw = Vector((-0.045, -0.285, 0.957))
    sh_v = (v_raw - sh_n * v_raw.dot(sh_n)).normalized()
    sh_u = sh_v.cross(sh_n).normalized()
    sh_basis = Matrix((sh_n, sh_u, sh_v)).transposed()

    # Tucked snugly against left flank without intersecting tunic skirt (Z_top ~ 1.29 below helmet dome!)
    sh_center = Vector((0.408, -0.095, 0.782))
    half_w = 0.370
    half_h = 0.530
    curve_depth = 0.145
    thickness = 0.038
    se_power = 2.35

    rim_segs = 36
    rad_steps = 6
    front_rings = []
    back_rings = []

    def shield_pt(ux, vz, front=True):
        x_curve = -curve_depth * (ux * ux)
        x_thick = (thickness * 0.5) if front else (-thickness * 0.5)
        local = Vector((x_curve + x_thick, ux * half_w, vz * half_h))
        return sh_basis @ local + sh_center

    c_front = bm.verts.new(shield_pt(0.0, 0.0, True))
    c_back = bm.verts.new(shield_pt(0.0, 0.0, False))

    for r_i in range(1, rad_steps + 1):
        rr = r_i / rad_steps
        fr, br = [], []
        for s_i in range(rim_segs):
            a = 2.0 * math.pi * s_i / rim_segs
            ca, sa = math.cos(a), math.sin(a)
            ux = rr * (1.0 if ca >= 0 else -1.0) * (abs(ca) ** (2.0 / se_power))
            vz = rr * (1.0 if sa >= 0 else -1.0) * (abs(sa) ** (2.0 / se_power))
            fr.append(bm.verts.new(shield_pt(ux, vz, True)))
            br.append(bm.verts.new(shield_pt(ux, vz, False)))
        front_rings.append(fr)
        back_rings.append(br)

    # Front faces = shield_face (0), ENTIRE inner back face = deep midnight navy shield_back (1)!
    for s_i in range(rim_segs):
        s_j = (s_i + 1) % rim_segs
        bm.faces.new((c_front, front_rings[0][s_i], front_rings[0][s_j])).material_index = 0
        bm.faces.new((c_back, back_rings[0][s_j], back_rings[0][s_i])).material_index = 1
    for r_i in range(rad_steps - 1):
        for s_i in range(rim_segs):
            s_j = (s_i + 1) % rim_segs
            bm.faces.new((front_rings[r_i][s_i], front_rings[r_i + 1][s_i],
                          front_rings[r_i + 1][s_j], front_rings[r_i][s_j])).material_index = 0
            bm.faces.new((back_rings[r_i][s_j], back_rings[r_i + 1][s_j],
                          back_rings[r_i + 1][s_i], back_rings[r_i][s_i])).material_index = 1
    # Gleaming pale steel rim ONLY on the 3D outer edge strip!
    for s_i in range(rim_segs):
        s_j = (s_i + 1) % rim_segs
        bm.faces.new((front_rings[-1][s_i], back_rings[-1][s_i],
                      back_rings[-1][s_j], front_rings[-1][s_j])).material_index = 2

    # Compact central steel boss (Umbo) on front face
    umbo_pos = sh_basis @ Vector((thickness * 0.5 + 0.014, 0.0, 0.0)) + sh_center
    add_uv_sphere(bm, umbo_pos, (0.044, 0.062, 0.066), segs=14, rings=10,
                  mat_index=2, rot=sh_basis.to_euler())
    # Inner shield grip bar right in Arm.L fist
    h0 = sh_basis @ Vector((-thickness * 0.5 - 0.044, -0.02, -0.09)) + sh_center
    h1 = sh_basis @ Vector((-thickness * 0.5 - 0.044, -0.02,  0.09)) + sh_center
    add_tube(bm, [(h0, 0.022), (h1, 0.022)], segs=8, mat_index=3)

    shield_obj = make_mesh_obj("Schild", bm, col)
    shield_obj.data.materials.append(mats["shield_face"])  # 0
    shield_obj.data.materials.append(mats["shield_back"])  # 1
    shield_obj.data.materials.append(mats["steel_rim"])    # 2
    shield_obj.data.materials.append(mats["leather"])      # 3

    uv_layer = shield_obj.data.uv_layers.new(name="UVMap")
    inv_basis = sh_basis.transposed()
    for poly in shield_obj.data.polygons:
        for li in poly.loop_indices:
            co = shield_obj.data.vertices[shield_obj.data.loops[li].vertex_index].co
            loc = inv_basis @ (co - sh_center)
            u = max(0.01, min(0.99, 0.5 + loc.y / (2.0 * half_w)))
            v = max(0.01, min(0.99, 0.5 + loc.z / (2.0 * half_h)))
            uv_layer.data[li].uv = (u, v)
    objs["Schild"] = shield_obj

    # --- 7. SCHWERT (Exact 3D Inward Angle, Gleaming Outer -X Bevels in NO/O/SO, Cool Dark Steel in SW/W) ---
    bm = bmesh.new()
    sw_grip = Vector((-0.345, -0.150, 0.695))
    sw_fwd = Vector((0.300, -0.953, -0.025)).normalized()  # +17.5° inward yaw, slight -1.4° downward tip pitch
    up_raw = Vector((-0.15, 0.0, 1.0))
    sw_up = (up_raw - sw_fwd * up_raw.dot(sw_fwd)).normalized()
    # IMPORTANT: sw_fwd x sw_up points toward -X (OUTER right side of soldier, visible in NO, O, SO)!
    sw_out = sw_fwd.cross(sw_up).normalized()
    sw_basis = Matrix((sw_out, sw_fwd, sw_up)).transposed()

    def sw_pt(x_out, s_fwd, z_up):
        return sw_basis @ Vector((x_out, s_fwd, z_up)) + sw_grip

    # Broad, sturdy 4-bevel diamond Roman Gladius blade
    blade_sections = [
        (0.075, 0.092, 0.036),
        (0.240, 0.084, 0.032),
        (0.460, 0.090, 0.030),
        (0.600, 0.068, 0.022),
    ]
    b_rings = []
    for s_f, hw, ht in blade_sections:
        # [0: top edge, 1: outer (-X) ridge, 2: bottom edge, 3: inner (+X) ridge]
        ring = [
            bm.verts.new(sw_pt(0.0,  s_f,  hw)),
            bm.verts.new(sw_pt( ht,  s_f,  0.0)),
            bm.verts.new(sw_pt(0.0,  s_f, -hw)),
            bm.verts.new(sw_pt(-ht,  s_f,  0.0)),
        ]
        b_rings.append(ring)
    tip_v = bm.verts.new(sw_pt(0.0, 0.735, 0.0))

    # Facets 0 & 1 face OUTER (-X, seen in NO, O, SO) -> gleaming bright ice-white steel (0)!
    # Facets 2 & 3 face INNER (+X, seen in SW, W) -> cool dark slate steel (1)!
    facet_mats = [0, 0, 1, 1]
    for k in range(len(b_rings) - 1):
        r0, r1 = b_rings[k], b_rings[k + 1]
        for i in range(4):
            j = (i + 1) % 4
            bm.faces.new((r0[i], r0[j], r1[j], r1[i])).material_index = facet_mats[i]
    for i in range(4):
        j = (i + 1) % 4
        bm.faces.new((b_rings[-1][i], b_rings[-1][j], tip_v)).material_index = facet_mats[i]
    bm.faces.new(list(reversed(b_rings[0]))).material_index = 0

    # Bold golden-amber Roman crossguard right ahead of fist
    add_box(bm, sw_pt(0.0, 0.062, 0.0), (0.092, 0.058, 0.258),
            rot_mat=sw_basis, mat_index=2, bevel=0.015)
    # Warm chestnut-leather grip extending behind fist (clearly visible in O & SO!)
    add_tube(bm, [(sw_pt(0, 0.035, 0), 0.038), (sw_pt(0, -0.160, 0), 0.040)], segs=10, mat_index=3)
    # Prominent round golden-amber pommel behind fist
    add_uv_sphere(bm, sw_pt(0.0, -0.200, 0.0), (0.060, 0.064, 0.060),
                  segs=12, rings=8, mat_index=2, rot=sw_basis.to_euler())

    sword_obj = make_mesh_obj("Schwert", bm, col)
    for poly in sword_obj.data.polygons:
        if poly.material_index in (0, 1):
            poly.use_smooth = False
    sword_obj.data.materials.append(mats["blade"])        # 0
    sword_obj.data.materials.append(mats["blade_inner"])  # 1
    sword_obj.data.materials.append(mats["brass"])        # 2
    sword_obj.data.materials.append(mats["leather"])      # 3
    objs["Schwert"] = sword_obj

    return objs


# ---------------------------------------------------------------------------
# Armature Rigging + Clean Vertex Weights
# ---------------------------------------------------------------------------
def build_armature(col, objs):
    arm_data = bpy.data.armatures.new("Armatur_Legionaer")
    arm_obj = bpy.data.objects.new("Armatur_Legionaer", arm_data)
    col.objects.link(arm_obj)
    bpy.context.view_layer.objects.active = arm_obj
    arm_obj.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")
    eb = arm_data.edit_bones

    def bone(name, head, tail, parent=None, connect=False, roll_axis=(0.0, -1.0, 0.0)):
        b = eb.new(name)
        b.head = Vector(head)
        b.tail = Vector(tail)
        if parent is not None:
            b.parent = eb[parent]
            b.use_connect = connect
        b.align_roll(Vector(roll_axis))
        return b

    bone("Root",        (0.0, 0.0, 0.0),         (0.0, 0.0, 0.28))
    bone("Pelvis",      (0.0, -0.02, 0.56),      (0.0, -0.02, 0.74),      "Root")
    bone("Spine",       (0.0, -0.02, 0.74),      (0.0, -0.03, 1.14),      "Pelvis", True)
    bone("Head",        (0.0, -0.03, 1.14),      (0.0, -0.04, 1.62),      "Spine",  True)

    bone("UpperArm.R",  (-0.24, -0.025, 1.04),   (-0.325, -0.030, 0.855), "Spine")
    bone("Forearm.R",   (-0.325, -0.030, 0.855), (-0.345, -0.150, 0.695), "UpperArm.R", True)
    bone("Weapon.R",    (-0.345, -0.150, 0.695), (-0.125, -0.850, 0.677), "Forearm.R",  True, (0.0, 0.0, 1.0))

    bone("UpperArm.L",  ( 0.24, -0.020, 1.04),   ( 0.305,  0.015, 0.865), "Spine")
    bone("Forearm.L",   ( 0.305,  0.015, 0.865), ( 0.282, -0.080, 0.785), "UpperArm.L", True)
    bone("Shield.L",    ( 0.282, -0.080, 0.785), ( 0.415, -0.095, 0.782), "Forearm.L",  True, (0.0, 0.0, 1.0))

    bone("Thigh.R",     (-0.122, -0.015, 0.56),  (-0.122, -0.020, 0.31),  "Pelvis")
    bone("Shin.R",      (-0.122, -0.020, 0.31),  (-0.122, -0.015, 0.09),  "Thigh.R", True)
    bone("Foot.R",      (-0.122, -0.015, 0.09),  (-0.122, -0.185, 0.04),  "Shin.R",  True, (0.0, 0.0, 1.0))

    bone("Thigh.L",     ( 0.122, -0.015, 0.56),  ( 0.122, -0.020, 0.31),  "Pelvis")
    bone("Shin.L",      ( 0.122, -0.020, 0.31),  ( 0.122, -0.015, 0.09),  "Thigh.L", True)
    bone("Foot.L",      ( 0.122, -0.015, 0.09),  ( 0.122, -0.185, 0.04),  "Shin.L",  True, (0.0, 0.0, 1.0))

    bpy.ops.object.mode_set(mode="OBJECT")

    def bind_rigid(obj, bone_name):
        obj.parent = arm_obj
        mod = obj.modifiers.new("Armature", "ARMATURE")
        mod.object = arm_obj
        vg = obj.vertex_groups.new(name=bone_name)
        vg.add(list(range(len(obj.data.vertices))), 1.0, "REPLACE")

    def bind_blend_z(obj, low_bone, high_bone, z0, z1):
        obj.parent = arm_obj
        mod = obj.modifiers.new("Armature", "ARMATURE")
        mod.object = arm_obj
        vg_low = obj.vertex_groups.new(name=low_bone)
        vg_high = obj.vertex_groups.new(name=high_bone)
        for v in obj.data.vertices:
            t = max(0.0, min(1.0, (v.co.z - z0) / max(1e-5, z1 - z0)))
            if t < 1.0:
                vg_low.add([v.index], 1.0 - t, "REPLACE")
            if t > 0.0:
                vg_high.add([v.index], t, "REPLACE")

    def bind_arm(obj, side):
        obj.parent = arm_obj
        mod = obj.modifiers.new("Armature", "ARMATURE")
        mod.object = arm_obj
        vg_u = obj.vertex_groups.new(name="UpperArm." + side)
        vg_f = obj.vertex_groups.new(name="Forearm." + side)
        for v in obj.data.vertices:
            s_val = (0.86 - v.co.z) * 5.0
            t = max(0.0, min(1.0, 0.5 + s_val * 0.5))
            if t < 1.0:
                vg_u.add([v.index], 1.0 - t, "REPLACE")
            if t > 0.0:
                vg_f.add([v.index], t, "REPLACE")

    def bind_leg(obj, side):
        obj.parent = arm_obj
        mod = obj.modifiers.new("Armature", "ARMATURE")
        mod.object = arm_obj
        vg_t = obj.vertex_groups.new(name="Thigh." + side)
        vg_s = obj.vertex_groups.new(name="Shin." + side)
        vg_f = obj.vertex_groups.new(name="Foot." + side)
        for v in obj.data.vertices:
            z = v.co.z
            if z >= 0.35:
                vg_t.add([v.index], 1.0, "REPLACE")
            elif z >= 0.27:
                t = (z - 0.27) / 0.08
                vg_t.add([v.index], t, "REPLACE")
                vg_s.add([v.index], 1.0 - t, "REPLACE")
            elif z >= 0.13:
                vg_s.add([v.index], 1.0, "REPLACE")
            elif z >= 0.07:
                t = (z - 0.07) / 0.06
                vg_s.add([v.index], t, "REPLACE")
                vg_f.add([v.index], 1.0 - t, "REPLACE")
            else:
                vg_f.add([v.index], 1.0, "REPLACE")

    bind_rigid(objs["Kopf"], "Head")
    bind_rigid(objs["Helm"], "Head")
    bind_blend_z(objs["Koerper"], "Pelvis", "Spine", 0.66, 0.80)
    bind_arm(objs["Arm.R"], "R")
    bind_arm(objs["Arm.L"], "L")
    bind_leg(objs["Bein.R"], "R")
    bind_leg(objs["Bein.L"], "L")
    bind_rigid(objs["Schild"], "Shield.L")
    bind_rigid(objs["Schwert"], "Weapon.R")

    return arm_obj


# ---------------------------------------------------------------------------
# Animations: Idle, Walk, Attack (Actions + NLA tracks for GLB export)
# ---------------------------------------------------------------------------
def key_pose(arm_obj, frame, rotations_deg, pelvis_loc=None):
    bpy.context.scene.frame_set(frame)
    for pb in arm_obj.pose.bones:
        pb.rotation_mode = "XYZ"
        rot = rotations_deg.get(pb.name, (0.0, 0.0, 0.0))
        pb.rotation_euler = Euler(tuple(math.radians(a) for a in rot), "XYZ")
        pb.keyframe_insert(data_path="rotation_euler", frame=frame)
        if pb.name == "Pelvis":
            pb.location = Vector(pelvis_loc) if pelvis_loc is not None else Vector((0, 0, 0))
            pb.keyframe_insert(data_path="location", frame=frame)


def build_animations(arm_obj):
    arm_obj.animation_data_create()
    actions = {}

    def make_action(name, keyframes):
        act = bpy.data.actions.new(name)
        arm_obj.animation_data.action = act
        for frame, rots, ploc in keyframes:
            key_pose(arm_obj, frame, rots, ploc)
        actions[name] = act
        return act

    # Note on aligned bone axes (roll_axis = (0, -1, 0) for vertical bones):
    #   Upward bones (Pelvis, Spine, Head): +X pitches backward, -X pitches forward; +Y/-Y twists torso/head yaw!
    #   Downward limb bones (Thigh, Shin, UpperArm, Forearm): +X swings FORWARD (-Y), -X swings BACKWARD (+Y)!
    make_action("Idle", [
        (1,  {"Spine": (0, 0, 0),    "Head": (0, 0, 0),   "UpperArm.R": (0, 0, 0),  "UpperArm.L": (0, 0, 0)}, (0, 0, 0.0)),
        (13, {"Spine": (-2, 1.5, 0), "Head": (2, -2, 0),  "UpperArm.R": (3, 0, 0),  "UpperArm.L": (-2, 0, 0)}, (0, 0, 0.015)),
        (25, {"Spine": (0, 0, 0),    "Head": (0, 0, 0),   "UpperArm.R": (0, 0, 0),  "UpperArm.L": (0, 0, 0)}, (0, 0, 0.0)),
    ])

    make_action("Walk", [
        (1,  {"Pelvis": (0,  6, 0), "Spine": (5, -8, 0),  "Head": (-3, 5, 0),
              "Thigh.R": ( 26, 0, 0), "Shin.R": (-10, 0, 0), "Foot.R": (-10, 0, 0),
              "Thigh.L": (-24, 0, 0), "Shin.L": (-18, 0, 0), "Foot.L": (  8, 0, 0),
              "UpperArm.R": (-16, 0, 0), "Forearm.R": (10, 0, 0),
              "UpperArm.L": (  6, 0, 0), "Forearm.L": ( 3, 0, 0)}, (0, 0, -0.020)),
        (7,  {"Pelvis": (0,  0, 0), "Spine": (4,  0, 0),  "Head": (-3, 0, 0),
              "Thigh.R": (  4, 0, 0), "Shin.R": ( -4, 0, 0), "Foot.R": (  0, 0, 0),
              "Thigh.L": ( 10, 0, 0), "Shin.L": (-34, 0, 0), "Foot.L": (-10, 0, 0),
              "UpperArm.R": (  0, 0, 0), "Forearm.R": ( 5, 0, 0),
              "UpperArm.L": (  0, 0, 0), "Forearm.L": ( 2, 0, 0)}, (0, 0,  0.024)),
        (13, {"Pelvis": (0, -6, 0), "Spine": (5,  8, 0),  "Head": (-3, -5, 0),
              "Thigh.R": (-24, 0, 0), "Shin.R": (-18, 0, 0), "Foot.R": (  8, 0, 0),
              "Thigh.L": ( 26, 0, 0), "Shin.L": (-10, 0, 0), "Foot.L": (-10, 0, 0),
              "UpperArm.R": ( 16, 0, 0), "Forearm.R": (12, 0, 0),
              "UpperArm.L": ( -6, 0, 0), "Forearm.L": ( 2, 0, 0)}, (0, 0, -0.020)),
        (19, {"Pelvis": (0,  0, 0), "Spine": (4,  0, 0),  "Head": (-3, 0, 0),
              "Thigh.R": ( 10, 0, 0), "Shin.R": (-34, 0, 0), "Foot.R": (-10, 0, 0),
              "Thigh.L": (  4, 0, 0), "Shin.L": ( -4, 0, 0), "Foot.L": (  0, 0, 0),
              "UpperArm.R": (  0, 0, 0), "Forearm.R": ( 5, 0, 0),
              "UpperArm.L": (  0, 0, 0), "Forearm.L": ( 2, 0, 0)}, (0, 0,  0.024)),
        (25, {"Pelvis": (0,  6, 0), "Spine": (5, -8, 0),  "Head": (-3, 5, 0),
              "Thigh.R": ( 26, 0, 0), "Shin.R": (-10, 0, 0), "Foot.R": (-10, 0, 0),
              "Thigh.L": (-24, 0, 0), "Shin.L": (-18, 0, 0), "Foot.L": (  8, 0, 0),
              "UpperArm.R": (-16, 0, 0), "Forearm.R": (10, 0, 0),
              "UpperArm.L": (  6, 0, 0), "Forearm.L": ( 3, 0, 0)}, (0, 0, -0.020)),
    ])

    # Authentic Roman legionary combat thrust: torso twists around Spine.Y while shield stays upright & Gladius thrusts forward!
    make_action("Attack", [
        (1,  {"Spine": (0, 0, 0),     "UpperArm.R": (0, 0, 0),    "Forearm.R": (0, 0, 0),
              "UpperArm.L": (0, 0, 0), "Thigh.R": (0, 0, 0),      "Thigh.L": (0, 0, 0)}, (0, 0, 0)),
        (8,  {"Spine": (-6, -18, 0),  "Head": (5, 15, 0),
              "UpperArm.R": (-32, 0, 0), "Forearm.R": (26, 0, 0), "Weapon.R": (10, 0, 0),
              "UpperArm.L": (10, 0, 0),
              "Thigh.R": (-12, 0, 0), "Thigh.L": (16, 0, 0)}, (0, 0.03, -0.02)),
        (14, {"Spine": (12, 22, 0),   "Head": (-8, -18, 0),
              "UpperArm.R": (48, 0, 0),  "Forearm.R": (14, 0, 0), "Weapon.R": (-32, 0, 0),
              "UpperArm.L": (-8, 0, 0),
              "Thigh.R": (22, 0, 0), "Shin.R": (-16, 0, 0),
              "Thigh.L": (-18, 0, 0)}, (0, -0.07, -0.03)),
        (25, {"Spine": (0, 0, 0),     "UpperArm.R": (0, 0, 0),    "Forearm.R": (0, 0, 0),
              "UpperArm.L": (0, 0, 0), "Thigh.R": (0, 0, 0),      "Thigh.L": (0, 0, 0)}, (0, 0, 0)),
    ])

    for name, act in actions.items():
        track = arm_obj.animation_data.nla_tracks.new()
        track.name = name
        strip = track.strips.new(name, 1, act)
        strip.action_frame_start = 1
        strip.action_frame_end = 25
        track.mute = True

    arm_obj.animation_data.action = actions["Idle"]
    bpy.context.scene.frame_start = 1
    bpy.context.scene.frame_end = 25
    bpy.context.scene.frame_set(1)
    return actions


# ---------------------------------------------------------------------------
# Bake unified 1024x1024 Albedo + TorsoMask & Export GLB
# ---------------------------------------------------------------------------
def bake_textures_and_export_glb(arm_obj, objs, mats):
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.device = "CPU"
    scene.cycles.samples = 16
    scene.cycles.use_denoising = False

    bpy.ops.object.select_all(action="DESELECT")
    dups = []
    for o in objs.values():
        d = o.copy()
        d.data = o.data.copy()
        scene.collection.objects.link(d)
        dups.append(d)
    for d in dups:
        d.select_set(True)
    bpy.context.view_layer.objects.active = dups[0]
    bpy.ops.object.join()
    combined = bpy.context.view_layer.objects.active
    combined.name = "Legionaer_L1_Baked"

    bake_uv = combined.data.uv_layers.new(name="BakeUV")
    combined.data.uv_layers.active = bake_uv
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=math.radians(66), island_margin=0.02)
    bpy.ops.object.mode_set(mode="OBJECT")

    albedo_img = bpy.data.images.new("Legionaer_Albedo", width=1024, height=1024, alpha=False)
    albedo_path = OUT_DIR / "Legionaer_Albedo.png"
    albedo_img.filepath_raw = str(albedo_path)
    albedo_img.file_format = "PNG"

    temp_nodes = []
    saved_emissions = []
    for mat in combined.data.materials:
        nt = mat.node_tree
        bsdf = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
        em_val = bsdf.inputs["Emission Strength"].default_value if "Emission Strength" in bsdf.inputs else 0.0
        saved_emissions.append((bsdf, em_val))
        if "Emission Strength" in bsdf.inputs:
            bsdf.inputs["Emission Strength"].default_value = 0.0
        node = nt.nodes.new("ShaderNodeTexImage")
        node.image = albedo_img
        nt.nodes.active = node
        temp_nodes.append((nt, node))

    bpy.ops.object.select_all(action="DESELECT")
    combined.select_set(True)
    bpy.context.view_layer.objects.active = combined
    scene.render.bake.use_pass_direct = False
    scene.render.bake.use_pass_indirect = False
    scene.render.bake.use_pass_color = True
    scene.render.bake.margin = 6
    bpy.ops.object.bake(type="DIFFUSE")
    albedo_img.save()

    mask_img = bpy.data.images.new("Legionaer_TorsoMask", width=512, height=512, alpha=False)
    mask_path = OUT_DIR / "Legionaer_TorsoMask.png"
    mask_img.filepath_raw = str(mask_path)
    mask_img.file_format = "PNG"
    saved_colors = []
    for mat in combined.data.materials:
        nt = mat.node_tree
        bsdf = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
        saved_colors.append((mat, tuple(bsdf.inputs["Base Color"].default_value)))
        for l in list(bsdf.inputs["Base Color"].links):
            nt.links.remove(l)
        is_tunic = (mat.name == "Tunika_Spielerfarbe")
        bsdf.inputs["Base Color"].default_value = (1, 1, 1, 1) if is_tunic else (0, 0, 0, 1)
        nt.nodes.active.image = mask_img
    bpy.ops.object.bake(type="DIFFUSE")
    mask_img.save()

    for (mat, col_val), (nt, node), (bsdf, em_val) in zip(saved_colors, temp_nodes, saved_emissions):
        bsdf.inputs["Base Color"].default_value = col_val
        if "Emission Strength" in bsdf.inputs:
            bsdf.inputs["Emission Strength"].default_value = em_val
        nt.nodes.remove(node)

    for mkey in ("face", "shield_face"):
        mat = mats[mkey]
        nt = mat.node_tree
        bsdf = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
        tex = next((n for n in nt.nodes if n.type == "TEX_IMAGE"), None)
        if tex is not None:
            nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
            if "Emission Color" in bsdf.inputs and bsdf.inputs["Emission Strength"].default_value > 0:
                nt.links.new(tex.outputs["Color"], bsdf.inputs["Emission Color"])

    baked_mat = make_pbr_mat("Legionaer_Baked", (1, 1, 1), metallic=0.22, roughness=0.52, image_path=albedo_path)
    combined.data.materials.clear()
    combined.data.materials.append(baked_mat)
    for uv in list(combined.data.uv_layers):
        if uv.name != "BakeUV":
            combined.data.uv_layers.remove(uv)

    for tr in arm_obj.animation_data.nla_tracks:
        tr.mute = False
    arm_obj.animation_data.action = None

    bpy.ops.object.select_all(action="DESELECT")
    arm_obj.select_set(True)
    combined.select_set(True)
    bpy.context.view_layer.objects.active = arm_obj
    glb_path = OUT_DIR / "Legionaer_Rig.glb"
    bpy.ops.export_scene.gltf(
        filepath=str(glb_path),
        export_format="GLB",
        use_selection=True,
        export_animations=True,
        export_nla_strips=True,
        export_materials="EXPORT",
    )

    bpy.data.objects.remove(combined, do_unlink=True)
    albedo_img.pack()
    mask_img.pack()
    for tr in arm_obj.animation_data.nla_tracks:
        tr.mute = True
    return albedo_path, mask_path, glb_path


# ---------------------------------------------------------------------------
# Lighting: High-Contrast 1999 Iron Phong Sheen + Diffuse-Only Camera Fill
# ---------------------------------------------------------------------------
def setup_studio(col):
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.device = "CPU"
    scene.cycles.samples = 40
    scene.cycles.use_denoising = True
    scene.view_settings.view_transform = "Standard"
    scene.view_settings.look = "None"

    world = bpy.data.worlds.new("Studio")
    scene.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes["Background"]
    # Deep cool dark-slate environment gives metallic iron authentic dark 1999 charcoal-blue shadows!
    bg.inputs["Color"].default_value = (0.045, 0.062, 0.095, 1.0)
    bg.inputs["Strength"].default_value = 0.32

    # 1) Primary 1999 Key Sun: produces ONE broad, crisp ice-white specular sweep on helmet, breastplate & Gladius!
    ld_key = bpy.data.lights.new("Key_Sun", "SUN")
    ld_key.energy = 8.8
    ld_key.color = (0.97, 0.98, 1.00)
    ld_key.angle = math.radians(18.0)
    key_sun = bpy.data.objects.new("Key_Sun", ld_key)
    col.objects.link(key_sun)

    # 2) Diffuse-ONLY Camera Fill (visible_glossy=False -> ZERO extra dots on metal, keeps face & skin warm & readable!)
    ld_fill = bpy.data.lights.new("Fill_Diffuse", "SUN")
    ld_fill.energy = 1.75
    ld_fill.color = (1.00, 0.95, 0.88)
    ld_fill.angle = math.radians(40.0)
    fill_sun = bpy.data.objects.new("Fill_Diffuse", ld_fill)
    fill_sun.visible_glossy = False
    col.objects.link(fill_sun)

    cam_d = bpy.data.cameras.new("StudioCam")
    cam = bpy.data.objects.new("StudioCam", cam_d)
    col.objects.link(cam)
    scene.camera = cam
    return cam, key_sun, fill_sun


def aim_camera_and_light(cam, key_sun, fill_sun, eye, target, light_yaw_offset_deg=-34.0, light_elev_deg=50.0):
    cam.location = Vector(eye)
    direction = Vector(target) - Vector(eye)
    cam.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()

    to_cam = Vector(eye) - Vector(target)
    cam_yaw = math.atan2(to_cam.x, -to_cam.y)
    l_yaw = cam_yaw + math.radians(light_yaw_offset_deg)
    l_el = math.radians(light_elev_deg)
    l_dir = Vector((math.sin(l_yaw) * math.cos(l_el),
                    -math.cos(l_yaw) * math.cos(l_el),
                    math.sin(l_el)))
    key_sun.rotation_euler = (-l_dir).to_track_quat("-Z", "Y").to_euler()

    # Soft diffuse-only fill gently aligned with camera view so skin/shield never crush to black
    f_dir = to_cam.normalized()
    fill_sun.rotation_euler = (-f_dir).to_track_quat("-Z", "Y").to_euler()


def render_verifications(cam, key_sun, fill_sun, arm_obj, actions):
    scene = bpy.context.scene
    target = Vector((0.0, -0.05, 0.86))

    # --- A. High-Res 3D Turntable (4 angles) ---
    scene.render.film_transparent = False
    scene.render.resolution_x = 480
    scene.render.resolution_y = 540
    scene.cycles.samples = 40
    scene.cycles.use_denoising = True
    cam.data.type = "PERSP"
    cam.data.lens = 62
    arm_obj.animation_data.action = actions["Idle"]
    scene.frame_set(1)

    for i, yaw_deg in enumerate([42, -88, -140, 82]):
        y = math.radians(yaw_deg)
        eye = target + Vector((math.sin(y) * 3.05, -math.cos(y) * 3.05, 0.92))
        aim_camera_and_light(cam, key_sun, fill_sun, eye, target)
        scene.render.filepath = str(OUT_DIR / f"_turn_{i}.png")
        bpy.ops.render.render(write_still=True)

    # --- B. Animation Pose Strip ---
    scene.render.resolution_x = 360
    scene.render.resolution_y = 420
    scene.cycles.samples = 28
    aim_camera_and_light(cam, key_sun, fill_sun, target + Vector((1.90, -2.45, 0.90)), target)
    poses = [("Idle", 1), ("Walk", 1), ("Walk", 7), ("Walk", 13), ("Attack", 8), ("Attack", 14)]
    for i, (act_name, fr) in enumerate(poses):
        arm_obj.animation_data.action = actions[act_name]
        scene.frame_set(fr)
        scene.render.filepath = str(OUT_DIR / f"_anim_{i}.png")
        bpy.ops.render.render(write_still=True)

    # --- C. 6 Calibrated Settlers III Game-Resolution Sprites ---
    arm_obj.animation_data.action = actions["Idle"]
    scene.frame_set(1)
    scene.render.film_transparent = True
    scene.render.resolution_x = 48
    scene.render.resolution_y = 48
    scene.cycles.samples = 24
    scene.cycles.use_denoising = False
    scene.render.filter_size = 0.01
    cam.data.type = "ORTHO"
    cam.data.ortho_scale = 48.0 * 0.04205

    dirs = [
        ("south_west",  Vector(( 0.519, -0.541, 0.662)),  14.0),
        ("west",        Vector(( 0.750,  0.012, 0.662)), -25.0),
        ("north_west",  Vector(( 0.526,  0.534, 0.662)), -34.0),
        ("north_east",  Vector((-0.528,  0.532, 0.662)), -34.0),
        ("east",        Vector((-0.750, -0.005, 0.662)), -34.0),
        ("south_east",  Vector((-0.533, -0.527, 0.662)), -30.0),
    ]
    sp_center = Vector((0.0, -0.06, 0.85))
    for dname, l_vec, l_off in dirs:
        v = l_vec.normalized()
        aim_camera_and_light(cam, key_sun, fill_sun, sp_center + v * 8.0, sp_center,
                             light_yaw_offset_deg=l_off, light_elev_deg=52.0)
        scene.render.filepath = str(OUT_DIR / f"sprite_{dname}.png")
        bpy.ops.render.render(write_still=True)

    # Restore clean studio view for opening Legionaer_Rig.blend interactively
    scene.render.film_transparent = False
    scene.render.resolution_x = 800
    scene.render.resolution_y = 800
    scene.render.filter_size = 1.5
    cam.data.type = "PERSP"
    cam.data.lens = 62
    aim_camera_and_light(cam, key_sun, fill_sun, target + Vector((1.95, -2.35, 0.92)), target)
    arm_obj.animation_data.action = actions["Idle"]
    scene.frame_set(1)


def main():
    clear_scene()
    model_col = ensure_collection("01 • Legionär L1")
    rig_col = ensure_collection("02 • Armatur")
    studio_col = ensure_collection("03 • Studio")

    mats = create_materials()
    objs = build_geometry(model_col, mats)
    arm_obj = build_armature(rig_col, objs)
    actions = build_animations(arm_obj)
    cam, key_sun, fill_sun = setup_studio(studio_col)

    total_verts = sum(len(o.data.vertices) for o in objs.values())
    total_polys = sum(len(o.data.polygons) for o in objs.values())
    print(f"Built clean Low-Poly Legionär: {len(objs)} parts, {total_verts} verts, {total_polys} polys")

    albedo, mask, glb = bake_textures_and_export_glb(arm_obj, objs, mats)
    print(f"Baked albedo={albedo.name}, mask={mask.name}, exported={glb.name}")

    render_verifications(cam, key_sun, fill_sun, arm_obj, actions)

    blend_path = OUT_DIR / "Legionaer_Rig.blend"
    bpy.ops.wm.save_as_mainfile(filepath=str(blend_path), compress=True)
    print(f"Saved {blend_path}")


if __name__ == "__main__":
    main()
