import bpy, sys
from mathutils import Vector
argv = sys.argv[sys.argv.index('--') + 1:]
INP, SPRITE, OUT = argv[0], argv[1], argv[2]

bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=INP)
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)

# bbox + normalize: footprint max dim = 2, ground z=0, centered XZ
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

# recompute bbox after normalize (for box projection)
mins = Vector((1e9, 1e9, 1e9)); maxs = Vector((-1e9, -1e9, -1e9))
for o in bpy.context.scene.objects:
    if o.type == 'MESH':
        for v in o.bound_box:
            w = o.matrix_world @ Vector(v)
            mins = Vector((min(mins.x, w.x), min(mins.y, w.y), min(mins.z, w.z)))
            maxs = Vector((max(maxs.x, w.x), max(maxs.y, w.y), max(maxs.z, w.z)))
size = maxs - mins

img = bpy.data.images.load(SPRITE)
img.pack()
mat = bpy.data.materials.new('sprite_tex')
mat.use_nodes = True
bsdf = mat.node_tree.nodes['Principled BSDF']
bsdf.inputs['Roughness'].default_value = 0.9
bsdf.inputs['Metallic'].default_value = 0.0
tex = mat.node_tree.nodes.new('ShaderNodeTexImage')
tex.image = img
mat.node_tree.links.new(tex.outputs['Color'], bsdf.inputs['Base Color'])

for o in bpy.context.scene.objects:
    if o.type != 'MESH':
        continue
    o.data.materials.clear()
    o.data.materials.append(mat)
    if not o.data.uv_layers:
        o.data.uv_layers.new(name='UVMap')
    uv = o.data.uv_layers.active
    for poly in o.data.polygons:
        n = poly.normal
        ax = max(range(3), key=lambda i: abs(n[i]))
        others = [i for i in range(3) if i != ax]
        for li in poly.loop_indices:
            v = o.data.vertices[o.data.loops[li].vertex_index].co
            u = (v[others[0]] - mins[others[0]]) / size[others[0]] if size[others[0]] > 0 else 0
            vv = (v[others[1]] - mins[others[1]]) / size[others[1]] if size[others[1]] > 0 else 0
            uv.data[li].uv = (u, vv)

import os as _os
if _os.path.exists(OUT): _os.remove(OUT)
bpy.ops.object.select_all(action='SELECT')
bpy.ops.export_scene.gltf(filepath=OUT, export_format='GLB', export_apply=True, export_yup=True)
print('TEXTURED', OUT, 'scale', s)
