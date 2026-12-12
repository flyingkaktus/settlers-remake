import bpy, sys
from mathutils import Vector
argv = sys.argv[sys.argv.index('--') + 1:]
INP, FACTOR, OUT = argv[0], float(argv[1]), argv[2]

bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=INP)
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
for o in bpy.context.scene.objects:
    if o.type == 'MESH':
        for v in o.data.vertices:
            v.co.z *= FACTOR
        o.data.update()
bpy.ops.object.select_all(action='SELECT')
bpy.ops.export_scene.gltf(filepath=OUT, export_format='GLB', export_apply=True, export_yup=True)
print('DESTRETCHED', OUT, 'factor', FACTOR)
