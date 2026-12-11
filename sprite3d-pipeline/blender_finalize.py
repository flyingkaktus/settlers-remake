#!/usr/bin/env python3
"""Finalize a processed GLB: replace the Base-Color texture with a (resized)
single image, linear interpolation, drop metallic/roughness texture links
(fixed Metallic=0/Roughness=0.9), export GLB. Keeps game loading simple/third
texture slot unused like the old texswap finals, but without pixelation.

Run: blender -b --factory-startup -noaudio --python blender_finalize.py -- <in.glb> <texture.png> <out.glb>
"""
import bpy, os, sys
argv = sys.argv[sys.argv.index("--") + 1:]
inp, tex_png, out = argv[0], argv[1], argv[2]

bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=inp)
meshes = [o for o in bpy.context.scene.objects if o.type == 'MESH']
bpy.ops.object.select_all(action='DESELECT')
for o in meshes: o.select_set(True)
bpy.context.view_layer.objects.active = meshes[0]
bpy.ops.object.join()
obj = bpy.context.view_layer.objects.active

img = bpy.data.images.load(tex_png)
img.colorspace_settings.name = 'sRGB'
img.pack()  # embed so export keeps it even if filepath handling differs
for mat in obj.data.materials:
    if not mat or not mat.use_nodes: continue
    nt = mat.node_tree
    for n in list(nt.nodes):
        if n.type == 'BSDF_PRINCIPLED':
            bc = n.inputs.get("Base Color")
            base_img_node = bc.links[0].from_node if bc and bc.links else None
            for sock_name, val in (("Metallic", 0.0), ("Roughness", 0.9)):
                s = n.inputs.get(sock_name)
                if s:
                    for l in list(s.links): nt.links.remove(l)
                    s.default_value = val
            if base_img_node is not None:
                base_img_node.image = img
                base_img_node.interpolation = 'Linear'
        elif n.type == 'TEX_IMAGE' and n.image is not img:
            # MR/ORM image nodes: disconnect by removing node (Principled defaults set above)
            nt.nodes.remove(n)
bpy.ops.object.select_all(action='DESELECT'); obj.select_set(True)
bpy.context.view_layer.objects.active = obj
os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
bpy.ops.export_scene.gltf(filepath=out, export_format='GLB', export_apply=True, export_yup=True)
print("FINALIZE_DONE", out, os.path.getsize(out))
