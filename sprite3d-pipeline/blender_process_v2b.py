#!/usr/bin/env python3
"""Blender headless post-processing for sprite-to-3D candidates (V2b: normalize-mode param).

V2b change vs blender_process.py: process() takes optional mode argv[5]
(width|height|longest) for the normalization target; default/legacy = width.

Modes:
  process <in.glb> <workdir> <target_faces>
      import, clean loose geometry, decimate, normalize (ground z=0,
      footprint centered at origin, footprint width = 2 tiles),
      export joined mesh GLB (orig texture) + texture png + stats json.
  texswap <in.glb> <pixel_texture.png> <out.glb>
      replace texture image with the pixelated one (Closest interpolation),
      export final GLB.
  render <in.glb> <outdir> <prefix>
      render overview (iso-like) + 4 eye-level views with fixed cameras/light.
Run: blender -b --factory-startup -noaudio --python blender_process.py -- <mode> ...
"""
import bpy, bmesh, json, math, os, sys
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:]
MODE = argv[0]

def clear_scene():
    bpy.ops.object.select_all(action='SELECT')
    bpy.ops.object.delete()
    for coll in (bpy.data.meshes, bpy.data.images, bpy.data.materials, bpy.data.cameras, bpy.data.lights):
        pass

def import_glb(path):
    clear_scene()
    bpy.ops.import_scene.gltf(filepath=path)
    meshes = [o for o in bpy.context.scene.objects if o.type == 'MESH']
    return meshes

def join_meshes(meshes):
    bpy.ops.object.select_all(action='DESELECT')
    for o in meshes: o.select_set(True)
    bpy.context.view_layer.objects.active = meshes[0]
    bpy.ops.object.join()
    return bpy.context.view_layer.objects.active

def bbox(obj):
    bpy.context.view_layer.update()
    corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
    mins = Vector((min(c.x for c in corners), min(c.y for c in corners), min(c.z for c in corners)))
    maxs = Vector((max(c.x for c in corners), max(c.y for c in corners), max(c.z for c in corners)))
    return mins, maxs

def stats(obj, path):
    me = obj.data
    me.calc_loop_triangles()
    imgs = []
    for m in me.materials:
        if not m or not m.use_nodes: continue
        for n in m.node_tree.nodes:
            if n.type == 'TEX_IMAGE' and n.image:
                imgs.append({"name": n.image.name, "size": list(n.image.size), "filepath": n.image.filepath})
    mins, maxs = bbox(obj)
    d = {"polygons": len(me.polygons), "triangles": len(me.loop_triangles),
         "vertices": len(me.vertices), "bbox_min": list(mins), "bbox_max": list(maxs),
         "dimensions": list(maxs - mins), "textures": imgs, "file_size_bytes": os.path.getsize(path) if os.path.exists(path) else None}
    return d

def process(inp, workdir, target_faces, target_width=2.0, norm_mode="width"):
    os.makedirs(workdir, exist_ok=True)
    meshes = import_glb(inp)
    raw_stats = stats(join_meshes(meshes), inp) if meshes else {}
    json.dump(raw_stats, open(os.path.join(workdir, "raw_stats.json"), "w"), indent=1)
    obj = bpy.context.view_layer.objects.active
    # apply transforms
    bpy.ops.object.select_all(action='DESELECT'); obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    # remove detached islands, detected on POSITION-WELDED topology (GLB UV seams split
    # verts, so naive connectivity would shred the mesh). Weld by rounded position,
    # union-find over faces, drop components <4% of largest component's faces.
    me = obj.data
    bm = bmesh.new(); bm.from_mesh(me)
    bm.verts.ensure_lookup_table(); bm.faces.ensure_lookup_table()
    rep = list(range(len(bm.verts)))
    def find(a):
        while rep[a] != a: rep[a] = rep[rep[a]]; a = rep[a]
        return a
    def union(a, b):
        ra, rb = find(a), find(b)
        if ra != rb: rep[rb] = ra
    pos2rep = {}
    for v in bm.verts:
        key = (round(v.co.x / 5e-4), round(v.co.y / 5e-4), round(v.co.z / 5e-4))
        if key in pos2rep: union(v.index, pos2rep[key])
        else: pos2rep[key] = v.index
    for f in bm.faces:
        idx = [v.index for v in f.verts]
        for i in range(1, len(idx)): union(idx[0], idx[i])
    from collections import Counter
    comp_faces = Counter(find(f.verts[0].index) for f in bm.faces)
    keep_root, keep_faces = comp_faces.most_common(1)[0]
    removed = 0
    for v in bm.verts: v.select = False  # bmesh verts default to selected!
    for root, fc in comp_faces.items():
        if root != keep_root and fc < 0.04 * keep_faces:
            for v in bm.verts:
                if find(v.index) == root: v.select = True
            removed += 1
    print("ISLANDS", [(r, c) for r, c in comp_faces.most_common(5)], "removed", removed)
    if removed: bmesh.ops.delete(bm, geom=[g for g in bm.verts if g.select], context='VERTS')
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=0.0001)
    bm.to_mesh(me); bm.free()
    # decimate
    mod = obj.modifiers.new("dec", 'DECIMATE'); mod.ratio = min(1.0, target_faces / max(1, len(me.polygons)))
    bpy.ops.object.modifier_apply(modifier=mod.name)
    # normalize: target_width on chosen axis (width=footprint legacy, height=z, longest=max xyz)
    mins, maxs = bbox(obj); dim = maxs - mins
    if norm_mode == "height":
        ref = dim.z
    elif norm_mode == "longest":
        ref = max(dim.x, dim.y, dim.z)
    else:
        ref = max(dim.x, dim.y)
    scale = target_width / max(ref, 1e-6)
    obj.scale = (scale, scale, scale)
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    mins, maxs = bbox(obj); dim = maxs - mins
    obj.location.x -= (mins.x + maxs.x) / 2; obj.location.y -= (mins.y + maxs.y) / 2; obj.location.z -= mins.z
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    # export texture png
    tex_path = None
    for m in obj.data.materials:
        if not m or not m.use_nodes: continue
        # only the texture feeding Principled Base Color (others are metallic/roughness)
        base_imgs = []
        for n in m.node_tree.nodes:
            if n.type == 'BSDF_PRINCIPLED':
                sock = n.inputs.get("Base Color")
                if sock and sock.links: base_imgs.append(sock.links[0].from_node.image)
        for n in m.node_tree.nodes:
            if n.type == 'TEX_IMAGE' and n.image and (not base_imgs or n.image in base_imgs):
                tex_path = os.path.join(workdir, "texture_orig.png")
                n.image.filepath_raw = tex_path; n.image.file_format = 'PNG'
                try: n.image.save()
                except Exception as ex: print("tex save failed:", ex)
                break
    bpy.ops.object.select_all(action='DESELECT'); obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    out = os.path.join(workdir, "processed_notexswap.glb")
    bpy.ops.export_scene.gltf(filepath=out, export_format='GLB', export_apply=True, export_yup=True)
    st = stats(obj, out); st["norm_mode"] = norm_mode; st["norm_target"] = target_width
    json.dump(st, open(os.path.join(workdir, "processed_stats.json"), "w"), indent=1)
    print("PROCESS_DONE", out, "removed_islands", removed)

def texswap(inp, pixel_png, out):
    meshes = import_glb(inp)
    obj = join_meshes(meshes)
    img = bpy.data.images.load(pixel_png)
    img.colorspace_settings.name = 'sRGB'
    replaced = 0
    for m in (o.data.materials for o in [obj]):
        for mat in m:
            if not mat or not mat.use_nodes: continue
            for n in mat.node_tree.nodes:
                if n.type == 'TEX_IMAGE':
                    n.image = img; replaced += 1
    # closest filtering handled at GLB export via image; set interpolation on node
    for mat in obj.data.materials:
        if mat and mat.use_nodes:
            for n in mat.node_tree.nodes:
                if n.type == 'TEX_IMAGE': n.interpolation = 'Closest'
    print("TEXSWAP replaced", replaced)
    bpy.ops.object.select_all(action='DESELECT'); obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    bpy.ops.export_scene.gltf(filepath=out, export_format='GLB', export_apply=True, export_yup=True)
    print("TEXSWAP_DONE", out)

def look_at(cam, target):
    d = Vector(target) - cam.location
    cam.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()

def render(inp, outdir, prefix):
    os.makedirs(outdir, exist_ok=True)
    meshes = import_glb(inp)
    obj = join_meshes(meshes)
    scene = bpy.context.scene
    scene.render.engine = 'BLENDER_WORKBENCH'
    scene.display.shading.light = 'STUDIO'
    scene.display.shading.color_type = 'TEXTURE'
    scene.display.shading.show_cavity = True
    scene.render.resolution_x = 512; scene.render.resolution_y = 512
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    scene.render.film_transparent = False
    world = bpy.data.worlds.new("W") if not scene.world else scene.world
    world.use_nodes = True
    world.node_tree.nodes["Background"].inputs[0].default_value = (0.85, 0.87, 0.9, 1)
    world.node_tree.nodes["Background"].inputs[1].default_value = 1.0
    scene.world = world
    # ground plane
    bpy.ops.mesh.primitive_plane_add(size=30, location=(0, 0, 0))
    gnd = bpy.context.view_layer.objects.active
    gm = bpy.data.materials.new("ground"); gm.use_nodes = True
    gm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.35, 0.55, 0.25, 1)
    gnd.data.materials.append(gm)
    mins, maxs = bbox(obj); dim = maxs - mins
    center = (mins + maxs) / 2; height = dim.z
    cam_data = bpy.data.cameras.new("cam")
    cam = bpy.data.objects.new("cam", cam_data); scene.collection.objects.link(cam)
    scene.camera = cam
    views = {
        "overview_iso": (Vector((center.x + 6, center.y - 6, height * 2.2)), 'ORTHO', 6.0),
        "front_eye": (Vector((center.x, center.y - 7, 1.7)), 'PERSP', 50),
        "back_eye": (Vector((center.x, center.y + 7, 1.7)), 'PERSP', 50),
        "left_eye": (Vector((center.x - 7, center.y, 1.7)), 'PERSP', 50),
        "right_eye": (Vector((center.x + 7, center.y, 1.7)), 'PERSP', 50),
    }
    for name, (loc, typ, val) in views.items():
        cam.location = loc
        cam_data.type = typ
        if typ == 'ORTHO': cam_data.ortho_scale = val
        else: cam_data.lens = val
        look_at(cam, Vector((center.x, center.y, height * 0.45)))
        scene.render.filepath = os.path.join(outdir, f"{prefix}_{name}.png")
        bpy.ops.render.render(write_still=True)
        print("RENDERED", name)

if MODE == "process": process(argv[1], argv[2], int(argv[3]), float(argv[4]) if len(argv) > 4 else 2.0, argv[5] if len(argv) > 5 else "width")
elif MODE == "texswap": texswap(argv[1], argv[2], argv[3])
elif MODE == "render": render(argv[1], argv[2], argv[3])
else: sys.exit("unknown mode " + MODE)
