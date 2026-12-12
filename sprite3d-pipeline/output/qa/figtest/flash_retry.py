#!/usr/bin/env python3
"""FlashVSR retry: padded inputs NN-upscaled 4x (76x144), Balanced preset, scale 2."""
import json, time, urllib.request, os
from PIL import Image
BASE = 'http://127.0.0.1:8191'
CIN = '/home/pluto/Applications/ComfyUI/input'
for t, n in [('still', 'roman_figure_farmer_south_east'), ('walk0', 'roman_figure_farmer_south_east_walk0'), ('walk1', 'roman_figure_farmer_south_east_walk1')]:
    im = Image.open(os.path.join(CIN, f'figtestP_{n}.png')).convert('RGB')
    im.resize((im.width * 4, im.height * 4), Image.NEAREST).save(os.path.join(CIN, f'figtestPB_{n}.png'))
print('prepared PB inputs', flush=True)
def post(p, d):
    req = urllib.request.Request(BASE + p, data=json.dumps(d).encode(), headers={'Content-Type': 'application/json'})
    return json.load(urllib.request.urlopen(req, timeout=60))
def get(p): return json.load(urllib.request.urlopen(BASE + p, timeout=60))
wf = {
    "1": {"class_type": "LoadImage", "inputs": {"image": "figtestPB_roman_figure_farmer_south_east.png"}},
    "2": {"class_type": "LoadImage", "inputs": {"image": "figtestPB_roman_figure_farmer_south_east_walk0.png"}},
    "3": {"class_type": "LoadImage", "inputs": {"image": "figtestPB_roman_figure_farmer_south_east_walk1.png"}},
}
cur = None; nid = 10
for src in [1, 2, 1, 3] * 6:
    if cur is None:
        cur = [str(src), 0]; continue
    wf[str(nid)] = {"class_type": "ImageBatch", "inputs": {"image1": cur, "image2": [str(src), 0]}}
    cur = [str(nid), 0]; nid += 1
wf[str(nid)] = {"class_type": "AILab_FlashVSR", "inputs": {"frames": cur, "preset": "Balanced (2x Quality)", "scale": 2, "unload_model": False, "seed": 42}}
wf[str(nid + 1)] = {"class_type": "SaveImage", "inputs": {"images": [str(nid), 0], "filename_prefix": "figtest_flashB24"}}
r = post('/prompt', {"prompt": wf, "client_id": "figtest-flash-retry"})
pid = r['prompt_id']; print('queued', pid, r.get('node_errors'), flush=True)
for i in range(1200):
    time.sleep(3)
    h = get(f'/history/{pid}')
    if pid in h:
        outs = h[pid]['outputs'].get(str(nid + 1), {}).get('images', [])
        print('DONE', h[pid]['status']['status_str'], len(outs), flush=True)
        break
    if i % 20 == 19: print('waiting', i * 3, 's', flush=True)
else:
    print('TIMEOUT', flush=True)
