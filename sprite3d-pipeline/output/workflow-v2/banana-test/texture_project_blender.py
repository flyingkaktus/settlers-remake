import bpy, sys, os
from mathutils import Vector
argv = sys.argv[sys.argv.index('--') + 1:]
INP, TEX, OUT = argv[0], argv[1], argv[2]
DESTRETCH = float(argv[3]) if len(argv) > 3 else 1.0
SCALE_X = float(argv[4]) if len(argv) > 4 else 1.0
SCALE_Y = float(argv[5]) if len(argv) > 5 else 1.0
OFF_X = float(argv[6]) if len(argv) > 6 else 0.0
OFF_Y = float(argv[7]) if len(argv) > 7 else 0.0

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
center = (mins + maxs) / 2

# projector empty: -Z toward -d (camera direction d from origin, iso 45deg/26.57deg)
d = Vector((0.63245, 0.63245, 0.44721)).normalized()   # origin -> camera
view = -d
right = view.cross(Vector((0, 0, 1))).normalized()      # screen right
up = d.cross(right).normalized()                        # screen up
from mathutils import Matrix
mat3 = Matrix((right, up, d)).transposed()              # columns = local axes
empty = bpy.data.objects.new('projcam', None)
bpy.context.collection.objects.link(empty)
empty.location = center + right * OFF_X + up * OFF_Y
empty.rotation_mode = 'QUATERNION'
empty.rotation_quaternion = mat3.to_quaternion()

img = bpy.data.images.load(TEX)
img.pack()

mat = bpy.data.materials.new('sprite_proj')
mat.use_nodes = True
bsdf = mat.node_tree.nodes['Principled BSDF']
bsdf.inputs['Roughness'].default_value = 0.9
bsdf.inputs['Metallic'].default_value = 0.0
texnode = mat.node_tree.nodes.new('ShaderNodeTexImage')
texnode.image = img
mat.node_tree.links.new(texnode.outputs['Color'], bsdf.inputs['Base Color'])

for o in list(bpy.context.scene.objects):
    if o.type != 'MESH':
        continue
    if not o.data.uv_layers.get('projUV'):
        o.data.uv_layers.new(name='projUV')
    o.data.uv_layers.active = o.data.uv_layers['projUV']
    mod = o.modifiers.new('uvproj', 'UV_PROJECT')
    mod.uv_layer = 'projUV'
    mod.scale_x = SCALE_X
    mod.scale_y = SCALE_Y
    # projectors API (Blender 4.x/5.x)
    try:
        pr = mod.projectors.new()
    except Exception:
        try:
            pr = mod.projectors.add()
        except Exception:
            pr = mod.projectors[0] if len(mod.projectors) else None
    if pr is None:
        raise RuntimeError('no projector available')
    pr.object = empty
    o.data.materials.clear()
    o.data.materials.append(mat)
    bpy.context.view_layer.objects.active = o
    bpy.ops.object.modifier_apply(modifier=mod.name)

bpy.ops.object.select_all(action='SELECT')
if os.path.exists(OUT):
    os.remove(OUT)
bpy.ops.export_scene.gltf(filepath=OUT, export_format='GLB', export_apply=True, export_yup=True)
print('PROJECTED', OUT, 'destretch', DESTRETCH, 'scale', SCALE_X, SCALE_Y, 'off', OFF_X, OFF_Y)
