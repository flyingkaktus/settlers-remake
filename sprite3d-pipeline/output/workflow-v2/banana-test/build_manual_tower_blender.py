import bpy, sys, os
from mathutils import Vector

argv = sys.argv[sys.argv.index('--') + 1:]
TEXDIR, OUT = argv[0], argv[1]

# clear default scene
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete()

def make_mat(name, tex=None, color=(0.5, 0.5, 0.5, 1.0), emission=None):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    bsdf = m.node_tree.nodes['Principled BSDF']
    bsdf.inputs['Roughness'].default_value = 0.9
    bsdf.inputs['Metallic'].default_value = 0.0
    if tex:
        img = bpy.data.images.load(os.path.join(TEXDIR, tex))
        img.pack()
        t = m.node_tree.nodes.new('ShaderNodeTexImage')
        t.image = img
        m.node_tree.links.new(t.outputs['Color'], bsdf.inputs['Base Color'])
    else:
        bsdf.inputs['Base Color'].default_value = color
    if emission:
        bsdf.inputs['Emission Color'].default_value = (*emission, 1.0)
        bsdf.inputs['Emission Strength'].default_value = 0.6
    return m

MAT = {
    'stone':   make_mat('stone', 'stone.png'),
    'base':    make_mat('base', 'base.png'),
    'cornice': make_mat('cornice', 'cornice.png'),
    'roof':    make_mat('roof', 'roof.png'),
    'door':    make_mat('door', 'door.png'),
    'window':  make_mat('window', color=(0.05, 0.25, 0.2, 1.0), emission=(0.05, 0.3, 0.22)),
}

def frustum(name, z0, z1, wb, wt, mat_key):
    """Square frustum centered at origin: bottom width wb at z0, top width wt at z1."""
    hb, ht = wb / 2, wt / 2
    verts = [(-hb,-hb,z0),(hb,-hb,z0),(hb,hb,z0),(-hb,hb,z0),
             (-ht,-ht,z1),(ht,-ht,z1),(ht,ht,z1),(-ht,ht,z1)]
    faces = [(0,1,2,3),(7,6,5,4),(0,4,5,1),(1,5,6,2),(2,6,7,3),(3,7,4,0)]
    me = bpy.data.meshes.new(name)
    me.from_pydata(verts, [], faces); me.update()
    ob = bpy.data.objects.new(name, me)
    bpy.context.collection.objects.link(ob)
    ob.data.materials.append(MAT[mat_key])
    uv = me.uv_layers.new(name='UVMap')
    for poly in me.polygons:
        n = poly.normal
        for li in poly.loop_indices:
            v = me.vertices[me.loops[li].vertex_index].co
            t = 0.0 if z1 == z0 else (v.z - z0) / (z1 - z0)
            w_at = wb + (wt - wb) * t
            if abs(n.z) > 0.7:
                u, vv = v.x / 2 + 0.5, v.y / 2 + 0.5
            elif abs(n.y) > abs(n.x):
                u, vv = v.x / w_at + 0.5, t
            else:
                u, vv = v.y / w_at + 0.5, t
            uv.data[li].uv = (u, vv)
    return ob

def pyramid(name, z0, z1, w, mat_key):
    h = w / 2
    verts = [(-h,-h,z0),(h,-h,z0),(h,h,z0),(-h,h,z0),(0,0,z1)]
    faces = [(0,1,4),(1,2,4),(2,3,4),(3,0,4)]
    me = bpy.data.meshes.new(name)
    me.from_pydata(verts, [], faces); me.update()
    ob = bpy.data.objects.new(name, me)
    bpy.context.collection.objects.link(ob)
    ob.data.materials.append(MAT[mat_key])
    uv = me.uv_layers.new(name='UVMap')
    # per-face planar: base corners -> (0,0)/(1,0), apex -> (0.5,1)
    face_uvmap = {(0,1,4): [(0,0),(1,0),(0.5,1)], (1,2,4): [(0,0),(1,0),(0.5,1)],
                  (2,3,4): [(0,0),(1,0),(0.5,1)], (3,0,4): [(0,0),(1,0),(0.5,1)]}
    for poly in me.polygons:
        key = tuple(poly.vertices)
        uvs = face_uvmap.get(key, [(0,0),(1,0),(0.5,1)])
        for i, li in enumerate(poly.loop_indices):
            uv.data[li].uv = uvs[i]
    return ob

def plane(name, center, w, h, mat_key, axis='Y'):
    """Vertical plane facing +axis direction. center=(x,y,z) center point."""
    cx, cy, cz = center
    if axis == 'Y':
        verts = [(cx-w/2,cy,cz-h/2),(cx+w/2,cy,cz-h/2),(cx+w/2,cy,cz+h/2),(cx-w/2,cy,cz+h/2)]
    else:
        verts = [(cx,cy-w/2,cz-h/2),(cx,cy+w/2,cz-h/2),(cx,cy+w/2,cz+h/2),(cx,cy-w/2,cz+h/2)]
    me = bpy.data.meshes.new(name)
    me.from_pydata(verts, [], [(0,1,2,3)]); me.update()
    ob = bpy.data.objects.new(name, me)
    bpy.context.collection.objects.link(ob)
    ob.data.materials.append(MAT[mat_key])
    uv = me.uv_layers.new(name='UVMap')
    for i, li in enumerate(me.polygons[0].loop_indices):
        uv.data[li].uv = [(0,0),(1,0),(1,1),(0,1)][i]
    return ob

# --- tower body (footprint 2x2) ---
frustum('base',    0.00, 0.20, 2.00, 1.85, 'base')
frustum('walls',   0.20, 1.30, 1.72, 1.58, 'stone')
frustum('cornice', 1.30, 1.52, 1.95, 1.95, 'cornice')
frustum('parapet', 1.52, 1.78, 1.78, 1.72, 'stone')
pyramid('roof', 1.78, 2.52, 1.98, 'roof')

# finial ball at apex
bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1, radius=0.07, location=(0, 0, 2.56))
fin = bpy.context.active_object; fin.name = 'finial'
fin.data.materials.append(MAT['stone'])

# --- door on +Y face (front), walls front y at door mid-height z~0.62: half-depth lerp(1.72,1.58)/2 ~= 0.83
plane('door', (0.28, 0.845, 0.62), 0.44, 0.80, 'door', axis='Y')
# round-ish window on +Y upper left
plane('window_front', (-0.42, 0.80, 1.05), 0.20, 0.26, 'window', axis='Y')
# slit window on +X face
plane('window_side', (0.80, -0.30, 1.02), 0.18, 0.32, 'window', axis='X')

bpy.ops.object.select_all(action='SELECT')
bpy.ops.export_scene.gltf(filepath=OUT, export_format='GLB', export_apply=True, export_yup=True)
print('EXPORTED', OUT)
