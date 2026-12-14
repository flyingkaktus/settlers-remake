"""Run with blender -b --factory-startup -P guard.py"""
import bpy as b, math
from math import sin,cos,pi
from mathutils import Vector
from pathlib import Path
out=Path(__file__).resolve().parent
b.ops.wm.read_factory_settings(use_empty=True)
s=b.context.scene
def mat(name,h,m=0,r=.48):
 a=b.data.materials.new(name); a.use_nodes=True
 c=tuple((v/255)**2.2 for v in bytes.fromhex(h))+(1,)
 a.diffuse_color=c
 p=a.node_tree.nodes.get('Principled BSDF').inputs
 p['Base Color'].default_value=c;p['Metallic'].default_value=m;p['Roughness'].default_value=r
 return a
gold=mat('Messing','edac50',.68,.32); dark=mat('Eisen','293542',.58);steel=mat('Stahl','8ca6b5',.7,.32)
red=mat('Spielerfarbe','bf272e');wine=mat('Karmin','791928');cream=mat('Leinen','ffe2a1')
skin=mat('Haut','e79a60');nose=mat('Wangen','db7748');hair=mat('Bart','48231c')
belt=mat('Leder','623223');boot=mat('Stiefel','382127');eye=mat('Augen','190f15')
def group(n,loc,parent=None):
 o=b.data.objects.new(n,None);s.collection.objects.link(o);o.parent=parent;o.location=loc;o.empty_display_size=.07;return o
root=group('Aurelius',(0,0,0));g=root
def finish(n,p,a,bev=0,smooth=False):
 o=b.context.object;o.name=n;o.data.materials.append(a);o.parent=g;o.location=p
 if smooth:
  for f in o.data.polygons:f.use_smooth=True
 if bev:
  mod=o.modifiers.new('Kanten','BEVEL');mod.width=bev;mod.segments=3
  o.modifiers.new('Normalen','WEIGHTED_NORMAL')
 return o
def ball(n,p,d,a):
 b.ops.mesh.primitive_uv_sphere_add(segments=32,ring_count=20);o=finish(n,p,a,smooth=True);o.scale=d;return o
def box(n,p,d,a,r=.015):
 b.ops.mesh.primitive_cube_add(size=1);o=b.context.object;o.dimensions=d;b.ops.object.transform_apply(location=False,rotation=False,scale=True);return finish(n,p,a,r)
def tube(n,p,q,r,a,t=None,bev=.008):
 v=Vector(q)-Vector(p);b.ops.mesh.primitive_cone_add(vertices=40,radius1=r,radius2=t if t!=None else r,depth=v.length)
 o=finish(n,(Vector(p)+Vector(q))/2,a,bev);o.rotation_euler=v.to_track_quat('Z','Y').to_euler();return o
def band(n,z,h,r,t,a,depth=.76):
 o=tube(n,(0,0,z),(0,0,z+h),r,a,t);o.scale.y=depth;return o
for i in [-1,1]:
 g=group('Bein '+str(i),(i*.143,-i*.075,0),root)
 ball('Knie',(0,0,.365),(.105,.11,.21),skin)
 box('Schuh',(0,-.045,.098),(.223,.345,.175),belt,.07)
 box('Sohle',(0,-.045,.035),(.23,.35,.068),boot,.03)
 band('Schaft',.115,.18,.098,.116,belt,1)
 band('Umschlag',.247,.05,.121,.121,boot,1)
 band('Riemen',.18,.03,.111,.113,gold,1)
g=root
band('Tunika',.43,.34,.337,.233,red)
band('Saum',.45,.033,.338,.328,cream)
ball('Brust',(0,0,.928),(.298,.219,.355),dark)
for j in range(3):band('Panzer',.758+j*.087,.083,.30+j*.016,.312+j*.016,steel)
band('Gürtel',.663,.103,.293,.29,belt)
box('Schnalle',(0,-.227,.719),(.155,.04,.109),gold)
box('Einlage',(0,-.25,.719),(.088,.02,.055),dark)
for i in range(-2,3):
 a=i*.32;box('Schurz',(.31*sin(a),-.244*cos(a),.582),(.081,.033,.218),belt).rotation_euler.z=a
 ball('Niete',(.33*sin(a),-.264*cos(a),.508),(.016,)*3,gold)
ball('Kragen',(0,0,1.158),(.34,.26,.103),wine)
for i in [-1,1]:
 g=group('Arm '+str(i),(i*.32,0,1.052),root)
 e=(i*.123,-.065,-.24);h=(i*.16,-.317,-.176)
 tube('Ärmel',(0,0,0),e,.126,red,.105)
 ball('Schulter',(0,0,.004),(.164,.184,.128),steel)
 tube('Borte',(0,0,-.047),(0,0,-.013),.163,gold).scale.y=1.1
 tube('Unterarm',e,h,.092,skin,.076)
 tube('Manschette',(i*.14,-.16,-.215),(i*.155,-.265,-.19),.105,belt,.092)
 ball('Faust',h,(.107,.11,.107),skin)
g=group('Kopf',(0,-.028,1.46),root)
ball('Haar',(0,.038,-.012),(.356,.328,.333),hair)
ball('Gesicht',(0,-.066,0),(.337,.304,.339),skin)
ball('Kinnbart',(0,-.125,-.171),(.293,.255,.18),hair)
for i in [-1,1]:
 ball('Ohr',(i*.325,-.053,-.036),(.067,.07,.092),nose)
 ball('Auge',(i*.121,-.35,.007),(.029,.023,.047),eye)
 ball('Lichtpunkt',(i*.121-.006,-.371,.023),(.008,)*3,cream)
 ball('Braue',(i*.132,-.347,.064),(.084,.023,.023),hair).rotation_euler.y=-i*.18
 ball('Schnurrbart',(i*.086,-.365,-.142),(.119,.048,.052),hair).rotation_euler.y=i*.26
 box('Wangenschutz',(i*.302,-.208,-.041),(.079,.126,.305),steel,.035).rotation_euler.z=i*.48
 ball('Beschlag',(i*.33,-.253,-.107),(.027,)*3,gold)
ball('Nase',(0,-.373,-.062),(.082,.083,.083),nose)
ball('Helm',(0,0,.144),(.407,.418,.319),dark)
for vert in b.context.object.data.vertices: vert.co.z=max(-.145,vert.co.z)
band('Helmrand',.092,.062,.422,.41,gold,1.03)
band('Schirm',.151,.029,.438,.429,steel,1.04)
ball('Stirnmedaillon',(0,-.405,.218),(.07,.024,.075),gold)
for j in range(-6,8):
 a=j*.136
 for r,t,w,c in [(.305,.362,.084,gold),(.354,.502,.069,cream if j in [-3,-2] else red)]:
  def pos(k):return (0,1.26*k*sin(a),.144+k*cos(a))
  tube('Helmbusch',pos(r),pos(t),w*.82,c,w)
g=group('Sonnenschild',(.48,-.45,.88),root);g.rotation_euler.z=.36
def disk(n,y,r,h,a):tube(n,(0,y,0),(0,y-h,0),r,a)
disk('Rand',0,.402,.067,gold);disk('Schildfläche',-.06,.367,.023,wine);disk('Lack',-.08,.325,.013,red)
for j in range(12):
 a=j*pi/6
 ball('Niet',(.345*sin(a),-.087,.345*cos(a)),(.016,)*3,gold)
 box('Strahl',(.191*sin(a),-.097,.191*cos(a)),(.045,.017,.155 if j%2==0 else .094),cream,.008).rotation_euler.y=a
disk('Fassung',-.094,.132,.029,dark);ball('Buckel',(0,-.115,0),(.111,.077,.111),gold)
g=group('Kurzschwert',(-.48,-.317,.876),root);g.rotation_euler=(.39,-.35,-.2)
band('Griff',-.17,.35,.042,.042,boot,1);ball('Knauf',(0,0,-.175),(.062,)*3,gold)
box('Parierstange',(0,0,.157),(.281,.098,.065),gold,.029)
box('Klinge',(0,0,.429),(.126,.047,.5),steel,.02)
tube('Spitze',(0,0,.67),(0,0,.806),.063,steel,0,.002).scale.y=.38
box('Grat',(0,-.023,.425),(.015,.009,.465),cream,.004)
s.world=b.data.worlds.new('Studio');s.world.color=(.24,.29,.37)
def aim(o):o.rotation_euler=(Vector((0,0,.96))-o.location).to_track_quat('-Z','Y').to_euler()
for p,power,size in [((-3,-4,5),430,3),((3,-3,3),180,4),((1,2,4),550,2)]:
 b.ops.object.light_add(type='AREA',location=p);o=b.context.object;o.data.energy=power;o.data.shape='DISK';o.data.size=size;aim(o)
b.ops.object.camera_add(location=(3,-6,3));s.camera=cam=b.context.object;aim(cam);cam.data.type='ORTHO';cam.data.ortho_scale=2.57
s.render.engine='CYCLES';s.cycles.samples=12;s.cycles.use_denoising=True
s.render.resolution_x=s.render.resolution_y=480;s.render.resolution_percentage=100
s.view_settings.view_transform='AgX';s.view_settings.look='AgX - Medium High Contrast'
b.ops.object.select_all(action='DESELECT');b.context.view_layer.objects.active=root
for ar in b.context.screen.areas:
 if ar.type=='VIEW_3D':
  v=ar.spaces.active;v.overlay.show_overlays=False;v.region_3d.view_perspective='CAMERA';v.shading.color_type='MATERIAL'
b.context.preferences.filepaths.save_version=0
b.ops.wm.save_as_mainfile(filepath=str(out/'Aurelius.blend'))
for j in range(6):
 root.rotation_euler.z=j*pi/3;s.render.filepath=str(out/f'view{j}.png');b.ops.render.render(write_still=True)
