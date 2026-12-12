#!/usr/bin/env python3
"""ReEzSynth (EbSynth) test: content=orig loop 8xNN, styles=banana keyframes at idx 0,1,3."""
import os, sys
import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(ROOT, '..', '..', '..', '..'))
sys.path.insert(0, os.path.join(ROOT, 'tools', 'ReEzSynth'))
SRC_O = os.path.join(REPO, 'sprite3d-pipeline/output/roman/sprites_figures_nomat')
SRC_B = os.path.join(REPO, 'sprite3d-pipeline/output/roman/graphics-upscaled')
BASE = os.path.join(ROOT, 'reez')
CONTENT = os.path.join(BASE, 'content')
STYLES = os.path.join(BASE, 'styles')
S = 8
NAMES = {'still': 'roman_figure_farmer_south_east', 'walk0': 'roman_figure_farmer_south_east_walk0', 'walk1': 'roman_figure_farmer_south_east_walk1'}


def alpha_bbox(im):
    a = np.asarray(im.split()[3])
    ys, xs = np.where(a > 8)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


origs = {t: Image.open(os.path.join(SRC_O, n + '.png')).convert('RGBA') for t, n in NAMES.items()}
bananas = {t: Image.open(os.path.join(SRC_B, n + '.png')).convert('RGBA') for t, n in NAMES.items()}
W = max(i.width for i in origs.values()); H = max(i.height for i in origs.values())

def canvases(tag):
    o = origs[tag]; bb = alpha_bbox(o)
    ox = (W - (bb[2] - bb[0])) // 2 - bb[0]; oy = (H - (bb[3] - bb[1])) - bb[1]
    oc = Image.new('RGBA', (W, H), (0, 0, 0, 0)); oc.paste(o, (ox, oy), o)
    bw, bh = (bb[2] - bb[0]) * S, (bb[3] - bb[1]) * S
    bk = bananas[tag].resize((bw, bh), Image.LANCZOS)
    kc = Image.new('RGBA', (W * S, H * S), (0, 0, 0, 0))
    kc.paste(bk, ((ox + bb[0]) * S, (oy + bb[1]) * S), bk)
    return oc, kc

os.makedirs(CONTENT, exist_ok=True); os.makedirs(STYLES, exist_ok=True)
seq = ['still', 'walk0', 'still', 'walk1'] * 3
can = {t: canvases(t) for t in NAMES}
for i, t in enumerate(seq):
    oc, _ = can[t]
    white = Image.new('RGB', (W, H), (255, 255, 255)); white.paste(oc, mask=oc.split()[3])
    white.resize((W * S, H * S), Image.NEAREST).save(os.path.join(CONTENT, f'frame{i:04d}.png'))
style_paths = []
for t in ['still', 'walk0', 'walk1']:
    _, kc = can[t]
    white = Image.new('RGB', kc.size, (255, 255, 255)); white.paste(kc, mask=kc.split()[3])
    p = os.path.join(STYLES, f'style_{t}.png'); white.save(p); style_paths.append(p)
print('prepared', len(seq), 'content frames, styles', style_paths, flush=True)

from ezsynth.api import Ezsynth, RunConfig
cfg = RunConfig(backend='wgpu', poisson_solver='lsqr', pyramid_levels=5)
ez = Ezsynth(content_dir=CONTENT, style_paths=style_paths, style_indices=[0, 1, 3],
             output_dir=os.path.join(BASE, 'out'), cache_dir=os.path.join(BASE, 'cache'),
             config=cfg, edge_method='Classic', flow_engine='OpenCV')
frames = ez.run()
print('REEZ_DONE frames', len(frames), frames[0].shape if frames else None, flush=True)

# extract keyframe outputs + restore alpha from orig canvases
DST = os.path.join(ROOT, 'reezsynth'); os.makedirs(DST, exist_ok=True)
src_idx = {'still': 0, 'walk0': 1, 'walk1': 3}
for tag, idx in src_idx.items():
    rgb = np.asarray(frames[idx]).astype(np.float32)
    oc, _ = can[tag]
    a = np.asarray(oc.split()[3].resize((rgb.shape[1], rgb.shape[0]), Image.LANCZOS)).astype(np.float32) / 255.0
    out = np.clip((rgb - (1 - a[..., None]) * 255.0) / np.maximum(a[..., None], 1e-3), 0, 255)
    rgba = np.dstack([out, a * 255]).astype(np.uint8)
    im = Image.fromarray(rgba, 'RGBA')
    im.crop(alpha_bbox(im)).save(os.path.join(DST, tag + '.png'))
    print('saved', tag, flush=True)
print('REEZ_SAVED')
