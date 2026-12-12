#!/usr/bin/env python3
"""Manual extrude build of lookout_tower: footprint prism parts + texture crops
from the DEFAULT sprite (NN 4x). Output: manual_lookout_tower.glb (footprint 2x2, ground z=0)."""
import os, subprocess, sys
import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(ROOT, '..', '..', '..', '..'))
SRC = os.path.join(REPO, 'sprite3d-pipeline/output/roman/sprites_buildings/roman_building_lookout_tower.png')
TEXDIR = os.path.join(ROOT, 'manual_textures')
os.makedirs(TEXDIR, exist_ok=True)

im = Image.open(SRC).convert('RGBA')
big = im.resize((im.width * 4, im.height * 4), Image.NEAREST)
# crops in original sprite coords (x0,y0,x1,y1)
CROPS = {
    'roof':     (15, 9, 63, 43),
    'cornice':  (2, 47, 75, 61),
    'stone':    (4, 60, 40, 110),    # left wall face
    'stone_r':  (44, 58, 74, 108),   # right wall face (behind door mostly)
    'base':     (6, 104, 72, 118),
    'door':     (49, 80, 68, 117),
}
for name, (x0, y0, x1, y1) in CROPS.items():
    c = big.crop((x0 * 4, y0 * 4, x1 * 4, y1 * 4)).convert('RGB')
    c.save(os.path.join(TEXDIR, name + '.png'))
print('crops saved', list(CROPS), flush=True)

BLENDER_SCRIPT = os.path.join(ROOT, 'build_manual_tower_blender.py')
OUT = os.path.join(ROOT, 'manual_roman_building_lookout_tower.glb')
r = subprocess.run(['blender', '-b', '--factory-startup', '-noaudio', '--python', BLENDER_SCRIPT, '--', TEXDIR, OUT],
                   capture_output=True, text=True, timeout=600)
print(r.stdout[-1500:])
if r.returncode != 0:
    print(r.stderr[-1500:]); sys.exit(1)
print('MANUAL_TOWER_DONE', OUT, os.path.getsize(OUT))
