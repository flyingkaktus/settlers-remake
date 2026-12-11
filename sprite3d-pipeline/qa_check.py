#!/usr/bin/env python3
"""Topology QA for a GLB (run with blender -b --python qa_check.py -- <glb> <out.json>).
Welds duplicate seam vertices (by position, 1e-4) in a COPY, then counts boundary
edges, non-manifold edges (verts used by >2 faces per edge), and islands."""
import bpy, bmesh, collections, json, os, sys
argv = sys.argv[sys.argv.index("--") + 1:]
path, out = argv[0], argv[1]
bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete()
bpy.ops.import_scene.gltf(filepath=path)
meshes = [o for o in bpy.context.scene.objects if o.type == 'MESH']
bpy.ops.object.select_all(action='DESELECT')
for o in meshes: o.select_set(True)
bpy.context.view_layer.objects.active = meshes[0]
bpy.ops.object.join()
obj = bpy.context.view_layer.objects.active
me = obj.data
bm = bmesh.new(); bm.from_mesh(me)
# weld copy-for-measurement: merge verts closer than 1e-4 (GLB UV seams/duplicate splits)
bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
bm.faces.ensure_lookup_table(); bm.edges.ensure_lookup_table()
edge_faces = collections.Counter()
for f in bm.faces:
    vs = [v.index for v in f.verts]
    for i in range(len(vs)):
        e = tuple(sorted((vs[i], vs[(i + 1) % len(vs)])))
        edge_faces[e] += 1
boundary = sum(1 for c in edge_faces.values() if c == 1)
nonmanifold = sum(1 for c in edge_faces.values() if c > 2)
# islands on welded topology
seen = set(); islands = []
for v in bm.verts:
    if v.index in seen: continue
    stack = [v]; seen.add(v.index); isl = []
    while stack:
        cur = stack.pop(); isl.append(cur)
        for e in cur.link_edges:
            o = e.other_vert(cur)
            if o.index not in seen: seen.add(o.index); stack.append(o)
    faces = sum(len(x.link_faces) for x in isl) // 2
    cen = [sum(x.co[i] for x in isl) / len(isl) for i in range(3)]
    islands.append({"verts": len(isl), "faces Approx": faces, "centroid": [round(c, 3) for c in cen]})
islands.sort(key=lambda d: -d["verts"])
imgs = []
for m in me.materials:
    if m and m.use_nodes:
        for n in m.node_tree.nodes:
            if n.type == 'TEX_IMAGE' and n.image:
                imgs.append({"name": n.image.name, "size": list(n.image.size)})
res = {"file": path, "bytes": os.path.getsize(path), "verts_welded": len(bm.verts),
       "faces": len(bm.faces), "edges": len(edge_faces), "boundary_edges": boundary,
       "nonmanifold_edges": nonmanifold, "islands": islands[:8],
       "island_count": len(islands), "textures": imgs}
json.dump(res, open(out, "w"), indent=1)
print("QA_DONE", json.dumps(res)[:600])
