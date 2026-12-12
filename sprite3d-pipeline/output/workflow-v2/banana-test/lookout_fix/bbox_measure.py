import bpy, sys
from mathutils import Vector
for path in sys.argv[sys.argv.index('--') + 1:]:
    bpy.ops.object.select_all(action='SELECT')
    bpy.ops.object.delete()
    bpy.ops.import_scene.gltf(filepath=path)
    mins = [1e9] * 3; maxs = [-1e9] * 3
    for o in bpy.context.scene.objects:
        if o.type == 'MESH':
            for v in o.bound_box:
                w = o.matrix_world @ Vector(v)
                for i in range(3):
                    mins[i] = min(mins[i], w[i]); maxs[i] = max(maxs[i], w[i])
    sx, sy, sz = maxs[0] - mins[0], maxs[1] - mins[1], maxs[2] - mins[2]
    print(f"BBOX {path.split('/')[-1]} size=({sx:.2f},{sy:.2f},{sz:.2f}) height/footprint={sz / max(sx, sy):.2f}")
