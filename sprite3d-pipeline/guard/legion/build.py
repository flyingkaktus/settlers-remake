"""Blender 5.1. Build the editable mesh, six packed UV projections and cameras."""
import bpy as b, json, math
from pathlib import Path
import numpy as np
from mathutils import Matrix,Vector
base=Path(__file__).resolve().parent
b.ops.wm.read_factory_settings(use_empty=True)
b.context.preferences.filepaths.save_version=0
s=b.context.scene
s.render.engine='CYCLES'
s.cycles.samples=1
s.cycles.use_denoising=False
s.cycles.max_bounces=1
s.cycles.transparent_max_bounces=64
s.render.film_transparent=True
s.render.resolution_percentage=100
s.render.resolution_x=s.render.resolution_y=48
s.render.filter_size=.01
s.cycles.pixel_filter_type='GAUSSIAN'
s.view_settings.view_transform='Standard'
s.view_settings.look='None'
s.render.dither_intensity=0
s.render.image_settings.file_format='PNG'
s.render.image_settings.color_mode='RGBA'
data=json.loads((base/'model.json').read_text())
views,offsets=np.array(data['views']),np.array(data['offsets'])
dirs=data['directions']
cams=[]
images=[]
def collection(name):
    c=b.data.collections.new(name)
    s.collection.children.link(c)
    return c
parts=collection('01 • Legionär')
rig=collection('02 • Projektionen')
def obj(n,d,c):
    o=b.data.objects.new(n,d)
    c.objects.link(o)
    return o
def camera(n,X,Y,L,point,scale):
    cam=obj(n,b.data.cameras.new(n),rig)
    cam.data.type='ORTHO'
    cam.data.ortho_scale=scale
    cam.matrix_world=Matrix([X,-Y,L]).transposed().to_4x4()
    cam.location=Vector(point)+Vector(L)*85
    cam.data.clip_end=250
    return cam
# Center the cropped frames on whole pixels of a common transparent canvas.
for i,((x,y),off,d) in enumerate(zip(views,offsets,dirs)):
    im=b.data.images.load(str(next((base/'refs').glob('*_l1_'+d+'.png'))))
    im.pack()
    images.append(im)
    L=np.cross(y,x)
    shift=24-(48-np.array(im.size))//2-off
    cam=camera('Sprite '+d,x,y,L,x*shift[0]+y*shift[1],48)
    cams.append(cam)
    marker=s.timeline_markers.new(d,frame=i+1)
    marker.camera=cam
s.frame_start=1
s.frame_end=6
mat=b.data.materials.new('Pixel • 6 UV-Ansichten')
mat.use_nodes=True
tree=mat.node_tree
tree.nodes.clear()
def node(kind,x,y,*args):
    n=tree.nodes.new('ShaderNode'+kind)
    n.location=(x,y)
    for k,arg in enumerate(args):
        if arg is None:continue
        if isinstance(arg,b.types.NodeSocket):tree.links.new(arg,n.inputs[k])
        else:n.inputs[k].default_value=arg
    return n
def calc(op,x,y,a,b):
    n=node('Math',x,y,a,b)
    n.operation=op
    return n.outputs[0]
geo=node('NewGeometry',-1800,300)
inc=node('VectorTransform',-1570,300,geo.outputs['Incoming'])
inc.vector_type='VECTOR'
inc.convert_from='WORLD'
inc.convert_to='OBJECT'
best=rgb=alpha=None
for i,((x,y),im,d) in enumerate(zip(views,images,dirs)):
    h=1600-i*640
    uv=node('UVMap',-1250,h)
    uv.uv_map=d
    tex=node('TexImage',-1050,h,uv.outputs[0])
    tex.image=im
    tex.interpolation='Closest'
    tex.extension='CLIP'
    dot=node('VectorMath',-1000,h-350,inc.outputs[0],np.cross(y,x))
    dot.operation='DOT_PRODUCT'
    val=dot.outputs['Value']
    if i==0:
        best,rgb,alpha=val,tex.outputs[0],tex.outputs[1]
    else:
        replace=calc('GREATER_THAN',-660,h,val,best)
        best=calc('MAXIMUM',-650,h-200,val,best)
        rgb=node('MixRGB',-360,h,replace,rgb,tex.outputs[0]).outputs[0]
        alpha=node('MixRGB',-120,h,replace,alpha,tex.outputs[1]).outputs[0]
col=node('MixRGB',360,40,alpha,node('ObjectInfo',120,0).outputs['Color'],rgb).outputs[0]
em=node('Emission',610,60,col)
node('OutputMaterial',1130,190,em.outputs[0])
parent=obj('Legionär L1',None,parts)
parent.empty_display_size=2
palette=[(85,101,118),(197,123,62),(42,49,102),(59,64,126),(123,146,166),(159,96,60),(92,49,26),(159,96,60),(92,49,26)]
for (name,vs,fs),color in zip(data['meshes'],palette):
    mesh=b.data.meshes.new(name)
    mesh.from_pydata(vs,[],fs)
    mesh.update()
    o=obj(name,mesh,parts)
    o.parent=parent
    o.color=tuple((v/255.)**2.2 for v in color)+(1,)
    mesh.materials.append(mat)
    vi=np.array(fs).ravel()
    for M,off,im,d in zip(views,offsets,images,dirs):
        uv=mesh.uv_layers.new(name=d)
        coords=(np.asarray(vs)@M.T+off)/np.array(im.size)
        coords[:,1]=1-coords[:,1]
        uv.data.foreach_set('uv',coords[vi].astype('f').ravel())
    mesh.polygons.foreach_set('use_smooth',np.ones(len(fs),dtype=bool))
for ar in b.context.screen.areas:
    if ar.type=='VIEW_3D':
        v=ar.spaces.active
        v.overlay.show_overlays=False
        v.shading.color_type='OBJECT'
        v.shading.show_cavity=True
        v.shading.cavity_type='BOTH'
        v.region_3d.view_distance=57
        v.region_3d.view_location=(0,0,-13)
        v.region_3d.view_rotation=cams[0].rotation_euler.to_quaternion()
        v.region_3d.view_perspective='ORTHO'
s.camera=cams[0]
s.frame_set(1)
s.render.filepath='//frames/'
b.ops.wm.save_as_mainfile(filepath=str(base/'Legionaer.blend'),compress=True)
