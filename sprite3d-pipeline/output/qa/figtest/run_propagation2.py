#!/usr/bin/env python3
"""Propagation v2: 8x canvas, eroded validity, despeckle, own-frame hole fill with feathered seam."""
import os
import numpy as np
import cv2
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(ROOT, '..', '..', '..', '..'))
SRC_O = os.path.join(REPO, 'sprite3d-pipeline/output/roman/sprites_figures_nomat')
SRC_B = os.path.join(REPO, 'sprite3d-pipeline/output/roman/graphics-upscaled')
DST = os.path.join(ROOT, 'propagated2')
S = 8
FRAMES = {'still': 'roman_figure_farmer_south_east',
          'walk0': 'roman_figure_farmer_south_east_walk0',
          'walk1': 'roman_figure_farmer_south_east_walk1'}


def alpha_bbox(im):
    a = np.asarray(im.split()[3])
    ys, xs = np.where(a > 8)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


origs, bananas, sizes = {}, {}, []
for tag, name in FRAMES.items():
    origs[tag] = Image.open(os.path.join(SRC_O, name + '.png')).convert('RGBA')
    bananas[tag] = Image.open(os.path.join(SRC_B, name + '.png')).convert('RGBA')
    sizes.append(origs[tag].size)
W = max(s[0] for s in sizes); H = max(s[1] for s in sizes)

O_can, K_can, grays = {}, {}, {}
for tag in FRAMES:
    o = origs[tag]; bb = alpha_bbox(o)
    ox = (W - (bb[2] - bb[0])) // 2 - bb[0]; oy = (H - (bb[3] - bb[1])) - bb[1]
    oc = Image.new('RGBA', (W, H), (0, 0, 0, 0)); oc.paste(o, (ox, oy), o)
    O_can[tag] = oc
    bw, bh = (bb[2] - bb[0]) * S, (bb[3] - bb[1]) * S
    bk = bananas[tag].resize((bw, bh), Image.LANCZOS)
    kc = Image.new('RGBA', (W * S, H * S), (0, 0, 0, 0))
    kc.paste(bk, ((ox + bb[0]) * S, (oy + bb[1]) * S), bk)
    K_can[tag] = kc
    white = Image.new('RGB', (W, H), (255, 255, 255)); white.paste(oc, mask=oc.split()[3])
    g = cv2.resize(np.asarray(white), (W * S, H * S), interpolation=cv2.INTER_NEAREST)
    grays[tag] = cv2.cvtColor(g, cv2.COLOR_RGB2GRAY)

dis = cv2.DISOpticalFlow_create(cv2.DISOpticalFlow_PRESET_MEDIUM)
tags = list(FRAMES)
flows = {(a, b): dis.calc(grays[a], grays[b], None) for a in tags for b in tags if a != b}
Hc, Wc = grays['still'].shape
xx, yy = np.meshgrid(np.arange(Wc, dtype=np.float32), np.arange(Hc, dtype=np.float32))

def warp_premul(img_rgba, ftk):
    mapx = xx + ftk[..., 0]; mapy = yy + ftk[..., 1]
    arr = np.asarray(img_rgba).astype(np.float32)
    a = arr[..., 3:4] / 255.0
    prem = np.concatenate([arr[..., :3] * a, arr[..., 3:4]], axis=2)
    return cv2.remap(prem, mapx, mapy, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT, borderValue=0)

def premul(img_rgba):
    arr = np.asarray(img_rgba).astype(np.float32)
    a = arr[..., 3:4] / 255.0
    return np.concatenate([arr[..., :3] * a, arr[..., 3:4]], axis=2)

erode_k = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))
os.makedirs(DST, exist_ok=True)
for t in tags:
    cands, valids = [], []
    for k in tags:
        if k == t:
            cands.append(premul(K_can[t])); valids.append(np.asarray(K_can[t].split()[3]) > 10); continue
        ftk = flows[(t, k)]
        w = warp_premul(K_can[k], ftk)
        mapx = xx + ftk[..., 0]; mapy = yy + ftk[..., 1]
        back = cv2.remap(flows[(k, t)], mapx, mapy, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT)
        err = np.linalg.norm(back + ftk, axis=2)
        va = cv2.erode((w[..., 3] > 10).astype(np.uint8), erode_k) > 0
        valids.append((err < 1.2) & va)
        cands.append(w)
    cand = np.stack(cands); val = np.stack(valids)
    self_idx = tags.index(t)
    nvalid = val.sum(axis=0)
    # median over valid (vectorized via sort with nan for invalid)
    cand_m = np.where(val[..., None], cand, np.nan)
    med = np.nanmedian(cand_m, axis=0)  # H,W,4 premul
    own = cand[self_idx]
    holes = (nvalid == 0) & (own[..., 3] > 10)
    # fill holes from own frame, feather seam by blurred hole mask
    hm = cv2.GaussianBlur(holes.astype(np.float32), (0, 0), 1.2)[..., None]
    med = med * (1 - hm) + own * hm
    med = np.where(np.isnan(med), own, med)
    a = med[..., 3:4] / 255.0
    rgb = np.where(a > 0.02, med[..., :3] / np.maximum(a, 1e-3), 0)
    rgba = np.dstack([np.clip(rgb, 0, 255), med[..., 3]]).astype(np.uint8)
    # despeckle: keep largest alpha component + big neighbours
    mask = (rgba[..., 3] > 8).astype(np.uint8)
    n, lab, stats, _ = cv2.connectedComponentsWithStats(mask, 8)
    if n > 2:
        largest = 1 + int(np.argmax(stats[1:, cv2.CC_STAT_AREA]))
        keep = np.zeros(n, bool); keep[largest] = True
        for i in range(1, n):
            if stats[i, cv2.CC_STAT_AREA] >= 0.01 * stats[largest, cv2.CC_STAT_AREA]:
                keep[i] = True
        rgba[~keep[lab]] = 0
    im = Image.fromarray(rgba, 'RGBA')
    im.crop(alpha_bbox(im)).save(os.path.join(DST, t + '.png'))
    tmask = val[self_idx]
    print(f"{t}: holes filled {holes.mean():.2%} | >=2 valid {float((nvalid[tmask] >= 2).mean()):.2%}")
print('PROPAGATION2_DONE')
