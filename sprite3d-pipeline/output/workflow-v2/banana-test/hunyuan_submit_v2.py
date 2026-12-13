#!/usr/bin/env python3
"""Hunyuan3D v2: geometry + Delight input + paint + Vertice/CV2 inpaint stages."""
import json, sys, time, urllib.request, glob, os, shutil

BASE = 'http://127.0.0.1:8191'
name = sys.argv[1]
wf = {
    "1": {"class_type": "LoadImage", "inputs": {"image": f"hunyuan_{name}.png"}},
    "2": {"class_type": "Hy3DModelLoader", "inputs": {"model": "hy3dgen/hunyuan3d-dit-v2-0-fp16.safetensors", "attention_mode": "sdpa", "cublas_ops": False}},
    "3": {"class_type": "Hy3DGenerateMesh", "inputs": {"pipeline": ["2", 0], "image": ["1", 0], "guidance_scale": 5.5, "steps": 50, "seed": 123}},
    "4": {"class_type": "Hy3DVAEDecode", "inputs": {"vae": ["2", 1], "latents": ["3", 0], "box_v": 1.01, "octree_resolution": 384, "num_chunks": 32000, "mc_level": 0, "mc_algo": "mc", "enable_flash_vdm": True, "force_offload": True}},
    "5": {"class_type": "Hy3DPostprocessMesh", "inputs": {"trimesh": ["4", 0], "remove_floaters": True, "remove_degenerate_faces": True, "reduce_faces": True, "max_facenum": 50000, "smooth_normals": False}},
    "6": {"class_type": "Hy3DMeshUVWrap", "inputs": {"trimesh": ["5", 0]}},
    "7": {"class_type": "Hy3DCameraConfig", "inputs": {"camera_azimuths": "0, 90, 180, 270, 0, 180", "camera_elevations": "0, 0, 0, 0, 90, -90", "view_weights": "1, 0.1, 0.5, 0.1, 0.05, 0.05", "camera_distance": 1.45, "ortho_scale": 1.2}},
    "8": {"class_type": "Hy3DRenderMultiView", "inputs": {"trimesh": ["6", 0], "render_size": 1024, "texture_size": 2048, "camera_config": ["7", 0], "normal_space": "world"}},
    "9": {"class_type": "DownloadAndLoadHy3DPaintModel", "inputs": {"model": "hunyuan3d-paint-v2-0"}},
    "20": {"class_type": "DownloadAndLoadHy3DDelightModel", "inputs": {"model": "hunyuan3d-delight-v2-0"}},
    "21": {"class_type": "Hy3DDiffusersSchedulerConfig", "inputs": {"pipeline": ["20", 0], "scheduler": "Euler A", "sigmas": "default"}},
    "22": {"class_type": "Hy3DDelightImage", "inputs": {"delight_pipe": ["20", 0], "image": ["1", 0], "scheduler": ["21", 0], "steps": 50, "width": 512, "height": 512, "cfg_image": 1.0, "seed": 0}},
    "10": {"class_type": "Hy3DSampleMultiView", "inputs": {"pipeline": ["9", 0], "ref_image": ["22", 0], "normal_maps": ["8", 0], "position_maps": ["8", 1], "view_size": 512, "steps": 25, "seed": 1, "camera_config": ["7", 0]}},
    "11": {"class_type": "Hy3DBakeFromMultiview", "inputs": {"images": ["10", 0], "renderer": ["8", 2], "camera_config": ["7", 0]}},
    "23": {"class_type": "Hy3DMeshVerticeInpaintTexture", "inputs": {"texture": ["11", 0], "mask": ["11", 1], "renderer": ["11", 2]}},
    "24": {"class_type": "CV2InpaintTexture", "inputs": {"texture": ["23", 0], "mask": ["23", 1], "inpaint_radius": 3, "inpaint_method": "telea"}},
    "12": {"class_type": "Hy3DApplyTexture", "inputs": {"texture": ["24", 0], "renderer": ["23", 2]}},
    "13": {"class_type": "Hy3DExportMesh", "inputs": {"trimesh": ["12", 0], "filename_prefix": f"3D/hunyuan_{name}", "file_format": "glb", "save_file": True}},
}
def post(p, d):
    req = urllib.request.Request(BASE + p, data=json.dumps(d).encode(), headers={'Content-Type': 'application/json'})
    return json.load(urllib.request.urlopen(req, timeout=60))
def get(p): return json.load(urllib.request.urlopen(BASE + p, timeout=60))

try: post('/free', {"unload_models": True, "free_memory": True})
except Exception: pass
time.sleep(2)
before = set(glob.glob('/home/pluto/Applications/ComfyUI/output/**/*.glb', recursive=True))
r = post('/prompt', {"prompt": wf, "client_id": "hunyuan-v2"})
pid = r['prompt_id']
print('queued', pid, 'node_errors:', r.get('node_errors'), flush=True)
for i in range(720):
    time.sleep(5)
    h = get(f'/history/{pid}')
    if pid in h:
        st = h[pid]['status']
        print('DONE', st['status_str'], flush=True)
        if st['status_str'] != 'success':
            for m in st.get('messages', []):
                if m[0] == 'execution_error':
                    print('ERR node', m[1].get('node_id'), m[1].get('node_type'), str(m[1].get('exception_message'))[:300], flush=True)
        break
    if i % 12 == 11: print('waiting', (i + 1) * 5, 's', flush=True)
else:
    print('TIMEOUT', flush=True); sys.exit(1)
after = set(glob.glob('/home/pluto/Applications/ComfyUI/output/**/*.glb', recursive=True))
new = sorted(after - before, key=os.path.getmtime)
dst = os.path.join(os.path.dirname(os.path.abspath(__file__)), f'hunyuan_{name}.glb')
if new:
    shutil.copy(new[-1], dst)
    print('COPIED', new[-1], '->', dst, os.path.getsize(dst), flush=True)
else:
    print('NO NEW GLB', flush=True); sys.exit(2)
