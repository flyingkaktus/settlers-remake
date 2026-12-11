#!/usr/bin/env python3
"""Packs exported landscape base images into the FP terrain atlas
(output/roman/models/landscape_atlas.png + atlas_index.tsv imageNumber->cell)."""
import os
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "sprite3d-pipeline/output/roman/sprites_landscapes")
DST = os.path.join(ROOT, "sprite3d-pipeline/output/roman/models")
os.makedirs(DST, exist_ok=True)
nums = sorted({int(f[5:-4]) for f in os.listdir(SRC) if f.endswith(".png")})
cols, cell = 8, 128
rows = (len(nums) + cols - 1) // cols
atlas = Image.new("RGBA", (cols * cell, rows * cell), (0, 0, 0, 255))
index = {}
for i, n in enumerate(nums):
    im = Image.open(os.path.join(SRC, f"land_{n}.png")).convert("RGBA").resize((cell, cell))
    atlas.paste(im, ((i % cols) * cell, (i // cols) * cell))
    index[n] = i
atlas.save(os.path.join(DST, "landscape_atlas.png"))
with open(os.path.join(DST, "atlas_index.tsv"), "w") as f:
    f.write(f"# cols={cols} cell={cell} rows={rows}\n")
    for n, i in index.items():
        f.write(f"{n}\t{i}\n")
print("atlas", atlas.size, "cells", len(nums))
