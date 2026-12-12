#!/usr/bin/env python3
"""EbSynth-style propagation test: warp banana keyframes (still/walk0/walk1)
onto each other via DIS optical flow computed from the ORIGINAL frames,
combine by per-pixel median voting, fallback to own banana frame."""
import os
import numpy as np
import cv2
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(ROOT, '..', '..', '..', '..'))
SRC_O = os.path.join(REPO, 'sprite3d-pipeline/output/roman/sprites_figures_nomat')
SRC_B = os.path.join(REPO, 'sprite3d-pipeline/output/roman/graphics-upscaled')
DST = os.path.join(ROOT, 'propagated')
S = 4
FRAMES = {
    'still': 'roman_figure_farmer_south_east',
    'walk0': 'roman_figure_farmer_south_east_walk0',
    'walk1': 'roman_figure_farmer_south_east_walk1',
}


def alpha_bbox(im_rgba):
    a = np.asarray(im_rgba.split()[3])
    ys, xs = np.where(a > 8)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


origs, bananas = {}, {}
sizes = []
for tag, name in FRAMES.items():
    o = Image.open(os.path.join(SRC_O, name + '.png')).convert('RGBA')
    b = Image.open(os.path.join(SRC_B, name + '.png')).convert('RGBA')
    origs[tag], bananas[tag] = o, b
    sizes.append(o.size)
W = max(s[0] for s in sizes)
H = max(s[1] for s in sizes)
print('common small canvas', W, H)

def place_on_canvas(img, bbox, target_w, target_h):
    """Place img so its content bbox bottom-center aligns to target bottom-center."""
    x0, y0, x1, y1 = bbox
    bw, bh = x1 - x0, y1 - y0
    if img is not None and img.size != (bw, bh):
        img = img.resize((bw, bh), Image.LANCZOS)
    canvas = Image.new('RGBA', (target_w, target_h), (0, 0, 0, 0))
    ox = (target_w - bw) // 2 - x0
    oy = (target_h - bh) - y0
    canvas.paste(img, (ox, oy), img if img.mode == 'RGBA' else None)
    return canvas, (ox, oy)

# Build per-frame canvases (orig small, banana big) with bottom-center alignment
O_can, K_can, grays = {}, {}, {}
for tag in FRAMES:
    o = origs[tag]
    bb = alpha_bbox(o)
    oc, off = place_on_canvas(o.crop(bb), (0, 0, bb[2] - bb[0], bb[3] - bb[1]), W, H)
    # easier: paste full orig shifted so bbox bottom-center matches
    oc = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    ox = (W - (bb[2] - bb[0])) // 2 - bb[0]
    oy = (H - (bb[3] - bb[1])) - bb[1]
    oc.paste(o, (ox, oy), o)
    O_can[tag] = oc
    # banana: resize whole trimmed image to bbox*S, paste at bbox rect *S + offset*S
    bw, bh = (bb[2] - bb[0]) * S, (bb[3] - bb[1]) * S
    bk = bananas[tag].resize((bw, bh), Image.LANCZOS)
    kc = Image.new('RGBA', (W * S, H * S), (0, 0, 0, 0))
    kc.paste(bk, ((ox + bb[0]) * S, (oy + bb[1]) * S), bk)
    K_can[tag] = kc
    # gray for flow: orig canvas composited on white, upscaled S
    white = Image.new('RGB', (W, H), (255, 255, 255))
    white.paste(oc, mask=oc.split()[3])
    g = cv2.resize(np.asarray(white), (W * S, H * S), interpolation=cv2.INTER_LINEAR)
    grays[tag] = cv2.cvtColor(g, cv2.COLOR_RGB2GRAY)

dis = cv2.DISOpticalFlow_create(cv2.DISOpticalFlow_PRESET_MEDIUM)
flows = {}
tags = list(FRAMES)
for a in tags:
    for b in tags:
        if a == b:
            continue
        f = dis.calc(grays[a], grays[b], None)
        flows[(a, b)] = f

Hc, Wc = grays['still'].shape
xx, yy = np.meshgrid(np.arange(Wc, dtype=np.float32), np.arange(Hc, dtype=np.float32))

def warp(img_rgba, flow_t_to_k):
    mapx = xx + flow_t_to_k[..., 0]
    mapy = yy + flow_t_to_k[..., 1]
    arr = np.asarray(img_rgba).astype(np.float32)
    a = arr[..., 3:4] / 255.0
    prem = np.concatenate([arr[..., :3] * a, arr[..., 3:4]], axis=2)
    warped = cv2.remap(prem, mapx, mapy, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT, borderValue=0)
    return warped  # premultiplied RGB + alpha(0..255)

os.makedirs(DST, exist_ok=True)
for t in tags:
    candidates, valids = [], []
    for k in tags:
        if k == t:
            arr = np.asarray(K_can[t]).astype(np.float32)
            a = arr[..., 3:4] / 255.0
            prem = np.concatenate([arr[..., :3] * a, arr[..., 3:4]], axis=2)
            candidates.append(prem)
            valids.append(arr[..., 3] > 10)
            continue
        ftk = flows[(t, k)]
        warped = warp(K_can[k], ftk)
        # forward-backward consistency: sample F[k->t] at warped positions
        mapx = xx + ftk[..., 0]
        mapy = yy + ftk[..., 1]
        fkt = flows[(k, t)]
        back = cv2.remap(fkt, mapx, mapy, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT)
        err = np.linalg.norm(back + ftk, axis=2)
        valid = (err < 1.5) & (warped[..., 3] > 10)
        candidates.append(warped)
        valids.append(valid)
    cand = np.stack(candidates)          # 3,H,W,4 premultiplied
    val = np.stack(valids)               # 3,H,W
    # per-pixel median over valid candidates (fallback: own frame index 0-self)
    out = np.zeros_like(cand[tags.index(t)])
    pix = val.reshape(3, -1)
    flat = cand.reshape(3, -1, 4)
    res = np.zeros((flat.shape[1], 4), np.float32)
    self_idx = tags.index(t)
    for px in range(flat.shape[1]):
        v = pix[:, px]
        if v.any():
            res[px] = np.median(flat[v, px], axis=0)
        else:
            res[px] = flat[self_idx, px]
    out = res.reshape(Hc, Wc, 4)
    a = out[..., 3:4] / 255.0
    rgb = np.where(a > 0.02, out[..., :3] / np.maximum(a, 1e-3), 0)
    rgba = np.dstack([np.clip(rgb, 0, 255), out[..., 3]]).astype(np.uint8)
    im = Image.fromarray(rgba, 'RGBA')
    bb = alpha_bbox(im)
    im.crop(bb).save(os.path.join(DST, t + '.png'))
    nvalid = val.sum(axis=0)
    tmask = val[self_idx]
    cov1 = float((nvalid[tmask] >= 2).mean()) if tmask.any() else 0
    cov2 = float((nvalid[tmask] >= 3).mean()) if tmask.any() else 0
    print(f"{t}: pixels with >=2 valid sources {cov1:.2%} | all 3 {cov2:.2%}")
print('PROPAGATION_DONE')
