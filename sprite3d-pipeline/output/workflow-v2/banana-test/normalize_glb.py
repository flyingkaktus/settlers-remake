import bpy, sys, os
from mathutils import Vector
argv = sys.argv[sys.argv.index('--') + 1:]
INP, OUT = argv[0], argv[1]

bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=INP)
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)

mins = Vector((1e9, 1e9, 1e9)); maxs = Vector((-1e9, -1e9, -1e9))
for o in bpy.context.scene.objects:
    if o.type == 'MESH':
        for v in o.bound_box:
            w = o.matrix_world @ Vector(v)
            mins = Vector((min(mins.x, w.x), min(mins.y, w.y), min(mins.z, w.z)))
            maxs = Vector((max(maxs.x, w.x), max(maxs.y, w.y), max(maxs.z, w.z)))
size = maxs - mins
s = 2.0 / max(size.x, size.y)
cen = (mins + maxs) / 2
for o in bpy.context.scene.objects:
    if o.type == 'MESH':
        o.scale = (s, s, s)
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.transform_apply(scale=True)
for o in bpy.context.scene.objects:
    if o.type == 'MESH':
        o.location.x += -cen.x * s
        o.location.y += -cen.y * s
        o.location.z += -mins.z * s
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.transform_apply(location=True)
if os.path.exists(OUT):
    os.remove(OUT)
bpy.ops.export_scene.gltf(filepath=OUT, export_format='GLB', export_apply=True, export_yup=True)
print('NORMALIZED', OUT, 'scale', s)
