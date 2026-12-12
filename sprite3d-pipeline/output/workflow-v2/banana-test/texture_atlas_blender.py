import bpy, sys, os
from mathutils import Vector
argv = sys.argv[sys.argv.index('--') + 1:]
INP, ATLAS, OUT = argv[0], argv[1], argv[2]
DESTRETCH = float(argv[3]) if len(argv) > 3 else 1.0
# atlas layout (v coords, 0=bottom of image): base 0-0.08, wall 0.10-0.54, roof 0.56-1.0
WALL_V0, WALL_V1 = 0.10, 0.54
ROOF_V0, ROOF_V1 = 0.56, 1.0

bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=INP)
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)

def world_bbox():
    mins = Vector((1e9, 1e9, 1e9)); maxs = Vector((-1e9, -1e9, -1e9))
    for o in bpy.context.scene.objects:
        if o.type == 'MESH':
            for v in o.bound_box:
                w = o.matrix_world @ Vector(v)
                mins = Vector((min(mins.x, w.x), min(mins.y, w.y), min(mins.z, w.z)))
                maxs = Vector((max(maxs.x, w.x), max(maxs.y, w.y), max(maxs.z, w.z)))
    return mins, maxs

mins, maxs = world_bbox()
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

if DESTRETCH != 1.0:
    for o in bpy.context.scene.objects:
        if o.type == 'MESH':
            for v in o.data.vertices:
                v.co.z *= DESTRETCH
            o.data.update()

mins, maxs = world_bbox()
size = maxs - mins

img = bpy.data.images.load(ATLAS)
img.pack()
mat = bpy.data.materials.new('atlas_tex')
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
    if not o.data.uv_layers.get('atlasUV'):
        o.data.uv_layers.new(name='atlasUV')
    o.data.uv_layers.active = o.data.uv_layers['atlasUV']
    uv = o.data.uv_layers['atlasUV']
    for poly in o.data.polygons:
        n = poly.normal
        for li in poly.loop_indices:
            v = o.data.vertices[o.data.loops[li].vertex_index].co
            if n.z > 0.35:  # top-facing: roof region, planar XZ
                u = (v.x - mins.x) / size.x if size.x > 0 else 0
                vv = ROOF_V0 + ((v.y - mins.y) / size.y if size.y > 0 else 0) * (ROOF_V1 - ROOF_V0)
            elif n.z < -0.5:  # bottom: base strip
                u = (v.x - mins.x) / size.x if size.x > 0 else 0
                vv = (v.y - mins.y) / size.y * 0.08 if size.y > 0 else 0
            else:  # sides: wall region, u along face horizontal, v by height
                if abs(n.y) > abs(n.x):
                    u = (v.x - mins.x) / size.x if size.x > 0 else 0
                else:
                    u = (v.y - mins.y) / size.y if size.y > 0 else 0
                vv = WALL_V0 + ((v.z - mins.z) / size.z if size.z > 0 else 0) * (WALL_V1 - WALL_V0)
            uv.data[li].uv = (u, vv)

bpy.ops.object.select_all(action='SELECT')
if os.path.exists(OUT):
    os.remove(OUT)
bpy.ops.export_scene.gltf(filepath=OUT, export_format='GLB', export_apply=True, export_yup=True)
print('ATLAS_TEX', OUT, 'destretch', DESTRETCH)
