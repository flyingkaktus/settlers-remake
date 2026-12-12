#!/usr/bin/env python3
"""Build GIF loops + contact sheets for the figtest variants."""
import os
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(ROOT, '..', '..', '..', '..'))
SRC_O = os.path.join(REPO, 'sprite3d-pipeline/output/roman/sprites_figures_nomat')
SRC_B = os.path.join(REPO, 'sprite3d-pipeline/output/roman/graphics-upscaled')
COUT = '/home/pluto/Applications/ComfyUI/output'
NAMES = {'still': 'roman_figure_farmer_south_east',
         'walk0': 'roman_figure_farmer_south_east_walk0',
         'walk1': 'roman_figure_farmer_south_east_walk1'}
CELL = 320
FH = 262

def load(variant, tag):
    if variant == 'orig':
        return Image.open(os.path.join(SRC_O, NAMES[tag] + '.png')).convert('RGBA')
    if variant == 'banana':
        return Image.open(os.path.join(SRC_B, NAMES[tag] + '.png')).convert('RGBA')
    return Image.open(os.path.join(ROOT, variant, tag + '.png')).convert('RGBA')

def rife_mid(prefix, a_tag, b_tag):
    obs = Image.open(os.path.join(COUT, prefix)).convert('RGB')
    def alpha(t):
        o = Image.open(os.path.join(SRC_O, NAMES[t] + '.png')).convert('RGBA')
        return o.split()[3].resize(obs.size, Image.LANCZOS)
    a = np.maximum(np.asarray(alpha(a_tag)).astype(np.float32), np.asarray(alpha(b_tag)).astype(np.float32)) / 255.0
    o = np.asarray(obs).astype(np.float32)
    rgb = np.clip((o - (1 - a[..., None]) * 255.0) / np.maximum(a[..., None], 1e-3), 0, 255)
    return Image.fromarray(np.dstack([rgb, a * 255]).astype(np.uint8), 'RGBA')

def cell(im, mode='lanczos'):
    a = np.asarray(im.split()[3])
    ys, xs = np.where(a > 8)
    crop = im.crop((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1))
    w, h = crop.size
    nw = max(1, round(w * FH / h))
    crop = crop.resize((nw, FH), Image.NEAREST if mode == 'nearest' else Image.LANCZOS)
    c = Image.new('RGBA', (CELL, CELL), (255, 255, 255, 255))
    c.paste(crop, ((CELL - nw) // 2, CELL - FH - 14), crop)
    return c.convert('RGB')

def font(sz):
    for p in ['/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf']:
        if os.path.exists(p):
            return ImageFont.truetype(p, sz)
    return ImageFont.load_default()

variants = [('orig', 'nearest'), ('lanczos', 'lanczos'), ('esrgan', 'lanczos'), ('esrgan_general', 'lanczos'),
            ('flashvsr', 'lanczos'), ('seedvr2', 'lanczos'),
            ('banana', 'lanczos'), ('banana_locked', 'lanczos'),
            ('propagated', 'lanczos'), ('propagated2', 'lanczos'), ('propagated3', 'lanczos'), ('reezsynth', 'lanczos')]
frames = {}
for v, mode in variants:
    frames[v] = {t: load(v, t) for t in ['still', 'walk0', 'walk1']}
    cells = [cell(frames[v][t], mode) for t in ['still', 'walk0', 'still', 'walk1']]
    cells[0].save(os.path.join(ROOT, f'{v}_loop_first.png'))
    cells[0].save(os.path.join(ROOT, f'{v}_loop.gif'), save_all=True,
                  append_images=cells[1:], duration=170, loop=0, disposal=2)

# consistency metric: torso-region mean color std across 3 frames (lower=steadier)
print('TORSO COLOR STD across still/walk0/walk1 (lower = more consistent):')
for v, mode in variants:
    means = []
    for t in ['still', 'walk0', 'walk1']:
        im = frames[v][t]
        a = np.asarray(im.split()[3])
        ys, xs = np.where(a > 8)
        x0, x1 = xs.min(), xs.max() + 1
        y0, y1 = ys.min(), ys.max() + 1
        tw, th = x1 - x0, y1 - y0
        crop = np.asarray(im.crop((x0 + int(tw * .35), y0 + int(th * .18), x0 + int(tw * .65), y0 + int(th * .45)))).astype(np.float32)
        m = crop[..., 3] > 128
        means.append(crop[..., :3][m].mean(axis=0) if m.any() else np.zeros(3))
    means = np.array(means)
    print(f'  {v:12s} std={means.std(axis=0).mean():6.2f}  means={np.round(means,1).tolist()}')

# main sheet 4 rows x 3 cols
label_h = 30
sheet = Image.new('RGB', (3 * CELL + 185, len(variants) * CELL + len(variants) * label_h), (245, 245, 245))
d = ImageDraw.Draw(sheet)
for r, (v, mode) in enumerate(variants):
    y = r * (CELL + label_h)
    d.text((8, y + 6), v, fill=(20, 20, 20), font=font(19))
    for c, t in enumerate(['still', 'walk0', 'walk1']):
        sheet.paste(cell(frames[v][t], mode), (185 + c * CELL, y + label_h))
    for c, t in enumerate(['still', 'walk0', 'walk1']):
        d.text((185 + c * CELL + 8, y + 6), t, fill=(90, 90, 90), font=font(16))
sheet.save(os.path.join(ROOT, 'compare.png'))
print('sheet saved')

# rife loop sheet: esrgan walk0 -> mid01 -> walk1 -> mid10
mid01 = rife_mid('figtest_rife_01_00002_.png', 'walk0', 'walk1')
mid10 = rife_mid('figtest_rife_10_00002_.png', 'walk1', 'walk0')
rife_frames = [frames['esrgan']['walk0'], mid01, frames['esrgan']['walk1'], mid10]
cells = [cell(f) for f in rife_frames]
cells[0].save(os.path.join(ROOT, 'rife_loop.gif'), save_all=True, append_images=cells[1:], duration=150, loop=0, disposal=2)
rsheet = Image.new('RGB', (4 * CELL, CELL + label_h), (245, 245, 245))
d = ImageDraw.Draw(rsheet)
for c, (f, lab) in enumerate(zip(rife_frames, ['walk0', 'mid 0->1', 'walk1', 'mid 1->0'])):
    rsheet.paste(cell(f), (c * CELL, label_h))
    d.text((c * CELL + 8, 6), lab, fill=(90, 90, 90), font=font(16))
rsheet.save(os.path.join(ROOT, 'rife_sheet.png'))
print('rife sheet saved')


# rifeP loop sheet: propagated2 walk0 -> mid01 -> walk1 -> mid10
def load_mid(tag):
    return Image.open(os.path.join(ROOT, 'rifeP_mids', tag + '.png')).convert('RGBA')
rp_frames = [load_mid('walk0'), load_mid('mid01'), load_mid('walk1'), load_mid('mid10')]
rp_cells = [cell(f) for f in rp_frames]
rp_cells[0].save(os.path.join(ROOT, 'rifeP_loop.gif'), save_all=True, append_images=rp_cells[1:], duration=150, loop=0, disposal=2)
rpsheet = Image.new('RGB', (4 * CELL, CELL + label_h), (245, 245, 245))
d = ImageDraw.Draw(rpsheet)
for c, lab in enumerate(['walk0', 'mid 0->1', 'walk1', 'mid 1->0']):
    rpsheet.paste(rp_cells[c], (c * CELL, label_h))
    d.text((c * CELL + 8, 6), lab, fill=(90, 90, 90), font=font(16))
rpsheet.save(os.path.join(ROOT, 'rifeP_sheet.png'))
print('rifeP sheet saved')
