#!/usr/bin/env python3
"""Input prep v2 for TRELLIS: tight alpha crop + square canvas + color dilation
(no black halo on transparent pixels) + smooth upscale to a square target.

Usage: python3 prep_input_v2.py <sprite.png> <out.png> [size=1024] [method=lanczos|bicubic|nearest] [pad_frac=0.06]
The workflow's own BiRefNet RemoveBackground + ImageCropToMask still run afterwards;
with a clean tightly-cropped square RGBA input they have little left to get wrong.
"""
import sys
from collections import deque
from PIL import Image

inp, out = sys.argv[1], sys.argv[2]
size = int(sys.argv[3]) if len(sys.argv) > 3 else 1024
method = sys.argv[4] if len(sys.argv) > 4 else "lanczos"
pad_frac = float(sys.argv[5]) if len(sys.argv) > 5 else 0.06

im = Image.open(inp).convert("RGBA")
alpha = im.getchannel("A")
bbox = alpha.getbbox()  # any alpha>0
if bbox is None:
    sys.exit("sprite has no opaque pixels")
x0, y0, x1, y1 = bbox
bw, bh = x1 - x0, y1 - y0
pad = int(round(max(bw, bh) * pad_frac))
x0 = max(0, x0 - pad); y0 = max(0, y0 - pad); x1 = min(im.width, x1 + pad); y1 = min(im.height, y1 + pad)
crop = im.crop((x0, y0, x1, y1))

# color dilation: fill RGB of transparent pixels by nearest opaque neighbor (BFS)
w, h = crop.size
px = crop.load()
filled = bytearray(w * h)  # visited
q = deque()
for y in range(h):
    for x in range(w):
        if px[x, y][3] > 10:
            filled[y * w + x] = 1
            q.append((x, y))
out_px = [px[x, y] for y in range(h) for x in range(w)]
while q:
    x, y = q.popleft()
    r, g, b, a = out_px[y * w + x]
    for nx, ny in ((x+1, y), (x-1, y), (x, y+1), (x, y-1)):
        if 0 <= nx < w and 0 <= ny < h and not filled[ny * w + nx]:
            filled[ny * w + nx] = 1
            out_px[ny * w + nx] = (r, g, b, 0)  # color kept, alpha stays 0
            q.append((nx, ny))
crop.putdata(out_px)

side = max(crop.size)
canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
canvas.paste(crop, ((side - crop.width) // 2, (side - crop.height) // 2))
filt = {"lanczos": Image.LANCZOS, "bicubic": Image.BICUBIC, "nearest": Image.NEAREST}[method]
canvas = canvas.resize((size, size), filt)
canvas.save(out)
print(f"prep_v2 {inp} bbox={bbox} crop={crop.size} -> {out} {canvas.size} method={method} pad={pad_frac}")
