#!/usr/bin/env python3
"""SeedVR2 test: 24-frame loop [still,w0,still,w1]x6, padded to common canvas, 4x via resolution."""
import json, time, urllib.request, os
from PIL import Image

BASE = 'http://127.0.0.1:8191'
SRC = '/home/pluto/Dokumente/repos/settlers-remake/sprite3d-pipeline/output/roman/sprites_figures_nomat'
CIN = '/home/pluto/Applications/ComfyUI/input'
names = {'still': 'roman_figure_farmer_south_east', 'walk0': 'roman_figure_farmer_south_east_walk0', 'walk1': 'roman_figure_farmer_south_east_walk1'}
ims = {t: Image.open(os.path.join(SRC, n + '.png')).convert('RGBA') for t, n in names.items()}
W = max(i.width for i in ims.values()); H = max(i.height for i in ims.values())
for t, im in ims.items():
    c = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    c.paste(im, ((W - im.width) // 2, H - im.height), im)
    bg = Image.new('RGB', (W, H), (255, 255, 255)); bg.paste(c, mask=c.split()[3])
    bg.save(os.path.join(CIN, f'figtestP_{names[t]}.png'))
print('padded inputs', W, H, flush=True)

def post(p, d):
    req = urllib.request.Request(BASE + p, data=json.dumps(d).encode(), headers={'Content-Type': 'application/json'})
    return json.load(urllib.request.urlopen(req, timeout=60))
def get(p): return json.load(urllib.request.urlopen(BASE + p, timeout=60))

wf = {
    "1": {"class_type": "LoadImage", "inputs": {"image": f"figtestP_{names['still']}.png"}},
    "2": {"class_type": "LoadImage", "inputs": {"image": f"figtestP_{names['walk0']}.png"}},
    "3": {"class_type": "LoadImage", "inputs": {"image": f"figtestP_{names['walk1']}.png"}},
}
cur = None; nid = 10
for src in [1, 2, 1, 3] * 6:
    if cur is None:
        cur = [str(src), 0]; continue
    wf[str(nid)] = {"class_type": "ImageBatch", "inputs": {"image1": cur, "image2": [str(src), 0]}}
    cur = [str(nid), 0]; nid += 1
MODEL = 'seedvr2_ema_3b_fp8_e4m3fn.safetensors'
wf[str(nid)] = {"class_type": "SeedVR2LoadDiTModel", "inputs": {"model": MODEL, "device": "cuda:0"}}
wf[str(nid + 1)] = {"class_type": "SeedVR2LoadVAEModel", "inputs": {"model": "ema_vae_fp16.safetensors", "device": "cuda:0"}}
wf[str(nid + 2)] = {"class_type": "SeedVR2VideoUpscaler", "inputs": {
    "image": cur, "dit": [str(nid), 0], "vae": [str(nid + 1), 0], "seed": 42,
    "resolution": 144, "max_resolution": 0, "batch_size": 5, "uniform_batch_size": True,
    "color_correction": "lab", "model": MODEL, "device": "cuda:0"}}
wf[str(nid + 3)] = {"class_type": "SaveImage", "inputs": {"images": [str(nid + 2), 0], "filename_prefix": "figtest_seedvr24"}}
r = post('/prompt', {"prompt": wf, "client_id": "figtest-seedvr2"})
pid = r['prompt_id']
print('queued', pid, r.get('node_errors'), flush=True)
for i in range(1400):
    time.sleep(3)
    h = get(f'/history/{pid}')
    if pid in h:
        outs = h[pid]['outputs'].get(str(nid + 3), {}).get('images', [])
        print('DONE', h[pid]['status']['status_str'], [o['filename'] for o in outs], flush=True)
        break
    if i % 20 == 19: print('waiting', i * 3, 's', flush=True)
else:
    print('TIMEOUT', flush=True)
