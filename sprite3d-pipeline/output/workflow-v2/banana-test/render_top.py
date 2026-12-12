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
center = (mins + maxs) / 2
size = maxs - mins

scene = bpy.context.scene
scene.render.engine = 'BLENDER_WORKBENCH'
scene.display.shading.light = 'STUDIO'
scene.display.shading.color_type = 'TEXTURE'
scene.render.resolution_x = 512; scene.render.resolution_y = 512
scene.render.resolution_percentage = 100
scene.render.film_transparent = False

cam_data = bpy.data.cameras.new('topcam')
cam_data.type = 'ORTHO'
cam_data.ortho_scale = max(size.x, size.y) * 1.25
cam = bpy.data.objects.new('topcam', cam_data)
bpy.context.collection.objects.link(cam)
cam.location = (center.x, center.y, maxs.z + 5)
cam.rotation_euler = (0, 0, 0)  # camera looks along -Z by default: straight down
scene.camera = cam
scene.render.filepath = OUT
bpy.ops.render.render(write_still=True)
print('TOPRENDERED', OUT)
