#!/usr/bin/env python3
"""Hunyuan3D geometry-only via wrapper (no multiview paint/rasterizer needed)."""
import json, sys, time, urllib.request, glob, os, shutil

BASE = 'http://127.0.0.1:8191'
name = sys.argv[1]
wf = {
    "1": {"class_type": "LoadImage", "inputs": {"image": f"hunyuan_{name}.png"}},
    "2": {"class_type": "Hy3DModelLoader", "inputs": {"model": "hy3dgen/hunyuan3d-dit-v2-0-fp16.safetensors", "attention_mode": "sdpa", "cublas_ops": False}},
    "3": {"class_type": "Hy3DGenerateMesh", "inputs": {"pipeline": ["2", 0], "image": ["1", 0], "guidance_scale": 5.5, "steps": 50, "seed": 123}},
    "4": {"class_type": "Hy3DVAEDecode", "inputs": {"vae": ["2", 1], "latents": ["3", 0], "box_v": 1.01, "octree_resolution": 384, "num_chunks": 32000, "mc_level": 0, "mc_algo": "mc", "enable_flash_vdm": True, "force_offload": True}},
    "5": {"class_type": "Hy3DPostprocessMesh", "inputs": {"trimesh": ["4", 0], "remove_floaters": True, "remove_degenerate_faces": True, "reduce_faces": True, "max_facenum": 50000, "smooth_normals": False}},
    "6": {"class_type": "Hy3DExportMesh", "inputs": {"trimesh": ["5", 0], "filename_prefix": f"3D/hunygeo_{name}", "file_format": "glb", "save_file": True}},
}
def post(p, d):
    req = urllib.request.Request(BASE + p, data=json.dumps(d).encode(), headers={'Content-Type': 'application/json'})
    return json.load(urllib.request.urlopen(req, timeout=60))
def get(p): return json.load(urllib.request.urlopen(BASE + p, timeout=60))

try: post('/free', {"unload_models": True, "free_memory": True})
except Exception: pass
time.sleep(2)
before = set(glob.glob('/home/pluto/Applications/ComfyUI/output/**/*.glb', recursive=True))
r = post('/prompt', {"prompt": wf, "client_id": "hunyuan-geo"})
pid = r['prompt_id']
print('queued', pid, 'node_errors:', r.get('node_errors'), flush=True)
for i in range(480):
    time.sleep(5)
    h = get(f'/history/{pid}')
    if pid in h:
        st = h[pid]['status']
        print('DONE', st['status_str'], flush=True)
        if st['status_str'] != 'success':
            for m in st.get('messages', []):
                if m[0] == 'execution_error':
                    print('ERR node', m[1].get('node_id'), str(m[1].get('exception_message'))[:250], flush=True)
        break
    if i % 12 == 11: print('waiting', (i + 1) * 5, 's', flush=True)
else:
    print('TIMEOUT', flush=True); sys.exit(1)
after = set(glob.glob('/home/pluto/Applications/ComfyUI/output/**/*.glb', recursive=True))
new = sorted(after - before, key=os.path.getmtime)
dst = os.path.join(os.path.dirname(os.path.abspath(__file__)), f'hunyuan_geo_{name}.glb')
if new:
    shutil.copy(new[-1], dst)
    print('COPIED', new[-1], '->', dst, os.path.getsize(dst), flush=True)
else:
    print('NO NEW GLB', flush=True); sys.exit(2)
