import bpy, sys, os
argv = sys.argv[sys.argv.index('--') + 1:]
INP, PNG, OUT = argv[0], argv[1], argv[2]

bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=INP)

new_img = bpy.data.images.load(PNG)
new_px = list(new_img.pixels)

targets = []
for mat in bpy.data.materials:
    if not mat.use_nodes:
        continue
    for node in mat.node_tree.nodes:
        if node.type == 'TEX_IMAGE' and node.image is not None:
            targets.append(node.image)
            node.image = new_img
if not targets:
    raise RuntimeError('no texture image found in GLB')
new_img.pack()

bpy.ops.object.select_all(action='SELECT')
if os.path.exists(OUT):
    os.remove(OUT)
bpy.ops.export_scene.gltf(filepath=OUT, export_format='GLB', export_apply=True, export_yup=True)
print('REEMBEDDED', OUT)
