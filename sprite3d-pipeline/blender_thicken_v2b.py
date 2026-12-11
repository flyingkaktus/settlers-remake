#!/usr/bin/env python3
"""Thicken a flat relief mesh along its depth axis (V2b experiment).

TRELLIS.2 turns frontal sprites (figures/trees) into paper-thin reliefs
(depth/height ~0.004). Scaling the depth axis (Blender Y) up to a target
depth/height ratio turns the relief into a closed solid with the same front
silhouette/texture; only the thin side walls stretch. Optionally also
recenter depth on the footprint center (default: keep front plane anchored
by scaling, then recenter Y extent to origin like blender_process). 

Usage: blender -b --factory-startup -noaudio --python blender_thicken_v2b.py --
       <processed_notexswap.glb> <out.glb> <target_depth_over_height>
Then run blender_finalize.py on the output with the baked texture as usual.
"""
import bpy, sys
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:]
inp, outp, ratio = argv[0], argv[1], float(argv[2])

bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=inp)
meshes = [o for o in bpy.context.scene.objects if o.type == 'MESH']
bpy.ops.object.select_all(action='DESELECT')
for o in meshes:
    o.select_set(True)
bpy.context.view_layer.objects.active = meshes[0]
bpy.ops.object.join()
obj = bpy.context.view_layer.objects.active
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)

bpy.context.view_layer.update()
corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
mins = Vector((min(c.x for c in corners), min(c.y for c in corners), min(c.z for c in corners)))
maxs = Vector((max(c.x for c in corners), max(c.y for c in corners), max(c.z for c in corners)))
dim = maxs - mins
target_depth = ratio * dim.z
factor = target_depth / max(dim.y, 1e-9)
print("THICKEN dim_xyz=", tuple(round(v, 4) for v in dim), "factor_y=", round(factor, 2),
      "target_depth=", round(target_depth, 4))
obj.scale.y = factor
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
# recenter Y on origin (footprint centered like blender_process), keep z ground
bpy.context.view_layer.update()
corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
mins = Vector((min(c.x for c in corners), min(c.y for c in corners), min(c.z for c in corners)))
maxs = Vector((max(c.x for c in corners), max(c.y for c in corners), max(c.z for c in corners)))
obj.location.y -= (mins.y + maxs.y) / 2
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
bpy.ops.object.select_all(action='DESELECT')
obj.select_set(True)
bpy.context.view_layer.objects.active = obj
bpy.ops.export_scene.gltf(filepath=outp, export_format='GLB', export_apply=True, export_yup=True)
print("THICKEN_DONE", outp)
