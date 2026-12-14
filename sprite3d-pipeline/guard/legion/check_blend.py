import bpy as b
from pathlib import Path
root=Path(__file__).resolve().parent
s=b.context.scene
def render(kind):
    for frame in range(1,7):
        s.frame_set(frame)
        s.render.filepath=str(root/kind/(s.camera.name.split()[-1]+'.png'))
        b.ops.render.render(write_still=True)
render('cycles')
white=b.data.materials.new('Silhouette')
white.use_nodes=True
n=white.node_tree.nodes
white.node_tree.links.new(n.new('ShaderNodeEmission').outputs[0],n.get('Material Output').inputs[0])
for o in s.objects:
    if o.type=='MESH':o.data.materials[0]=white
render('mask')
assert sum(1 for im in b.data.images if im.packed_file)==6
assert sum(1 for ob in s.objects if ob.type=='MESH')==9
