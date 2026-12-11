#!/usr/bin/env python3
"""Batch-renders overview_iso + front_eye (256px) for GLB models for the review UI.
Usage: blender -b --factory-startup -noaudio --python render_overview.py -- <outdir> <glb1> [glb2 ...]
Each output: <outdir>/<modelbase>_overview.png and <outdir>/<modelbase>_front.png
Skips models whose outputs already exist.
"""
import bpy, os, sys
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:]
OUTDIR = argv[0]
FILES = argv[1:]
os.makedirs(OUTDIR, exist_ok=True)

def clear_scene():
    bpy.ops.object.select_all(action='SELECT')
    bpy.ops.object.delete()

def bbox(obj):
    bpy.context.view_layer.update()
    corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
    mins = Vector((min(c.x for c in corners), min(c.y for c in corners), min(c.z for c in corners)))
    maxs = Vector((max(c.x for c in corners), max(c.y for c in corners), max(c.z for c in corners)))
    return mins, maxs

def look_at(cam, target):
    d = Vector(target) - cam.location
    cam.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()

def setup_scene():
    scene = bpy.context.scene
    scene.render.engine = 'BLENDER_WORKBENCH'
    scene.display.shading.light = 'STUDIO'
    scene.display.shading.color_type = 'TEXTURE'
    scene.display.shading.show_cavity = True
    scene.render.resolution_x = 256; scene.render.resolution_y = 256
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    world = bpy.data.worlds.new("W") if not scene.world else scene.world
    world.use_nodes = True
    world.node_tree.nodes["Background"].inputs[0].default_value = (0.85, 0.87, 0.9, 1)
    world.node_tree.nodes["Background"].inputs[1].default_value = 1.0
    scene.world = world
    bpy.ops.mesh.primitive_plane_add(size=30, location=(0, 0, 0))
    gnd = bpy.context.view_layer.objects.active
    gm = bpy.data.materials.new("ground"); gm.use_nodes = True
    gm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.35, 0.55, 0.25, 1)
    gnd.data.materials.append(gm)
    cam_data = bpy.data.cameras.new("cam")
    cam = bpy.data.objects.new("cam", cam_data); scene.collection.objects.link(cam)
    scene.camera = cam
    return scene, cam, cam_data

scene, cam, cam_data = setup_scene()

for path in FILES:
    base = os.path.splitext(os.path.basename(path))[0]
    out_over = os.path.join(OUTDIR, base + "_overview.png")
    out_front = os.path.join(OUTDIR, base + "_front.png")
    if os.path.exists(out_over) and os.path.exists(out_front):
        print("SKIP", base); continue
    clear_scene()
    # ground + camera were deleted by clear_scene; re-add ground/camera objects will be recreated below per model
    bpy.ops.import_scene.gltf(filepath=path)
    meshes = [o for o in bpy.context.scene.objects if o.type == 'MESH']
    if not meshes:
        print("NOMESH", base); continue
    bpy.ops.object.select_all(action='DESELECT')
    for o in meshes: o.select_set(True)
    bpy.context.view_layer.objects.active = meshes[0]
    bpy.ops.object.join()
    obj = bpy.context.view_layer.objects.active
    # restore ground + camera if cleared (they are meshes/cameras in scene; clear_scene deleted objects, so recreate ground)
    if not any(o.type == 'CAMERA' for o in scene.objects):
        cam2 = bpy.data.objects.new("cam", cam_data); scene.collection.objects.link(cam2); scene.camera = cam2
        globals()['cam'] = cam2
    if not any(o.name.startswith("Plane") for o in scene.objects):
        bpy.ops.mesh.primitive_plane_add(size=30, location=(0, 0, 0))
        gnd = bpy.context.view_layer.objects.active
        gm = bpy.data.materials.new("ground"); gm.use_nodes = True
        gm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.35, 0.55, 0.25, 1)
        gnd.data.materials.append(gm)
    mins, maxs = bbox(obj); center = (mins + maxs) / 2; h = max(maxs.z - mins.z, 0.05)
    span = max(maxs.x - mins.x, maxs.y - mins.y, h) * 1.35
    fdist = max(2.5, span * 2.2)
    views = [
        ("overview", Vector((center.x + span * 1.6, center.y - span * 1.6, h * 2.2)), 'ORTHO'),
        ("front", Vector((center.x, center.y - fdist, max(h * 0.45, span * 0.35))), 'PERSP'),
    ]
    for name, loc, typ in views:
        cam.location = loc
        cam_data.type = typ
        if typ == 'ORTHO': cam_data.ortho_scale = span * 2
        else: cam_data.lens = 50
        look_at(cam, Vector((center.x, center.y, h * 0.45)))
        scene.render.filepath = out_over if name == "overview" else out_front
        bpy.ops.render.render(write_still=True)
    print("RENDERED", base)
print("ALL_DONE")
