#!/usr/bin/env python3
"""Downscale a generated texture to tex_size (BOX), then snap every pixel to
the nearest color of a palette derived from the source sprite (median-cut
over opaque sprite pixels, max_colors). Nearest-neighbor final resize keeps
hard pixels. Usage: pixelate_texture.py <in.png> <sprite.png> <out.png> <tex_size> <max_colors>"""
import sys
from PIL import Image

inp, sprite_path, out, tex_size, max_colors = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), int(sys.argv[5])

# palette from OPAQUE sprite pixels only (no white background color in palette)
spr = Image.open(sprite_path).convert('RGBA')
px = [p[:3] for p in spr.getdata() if p[3] > 10]
side = max(2, int(len(px) ** 0.5) + 1)
opaque = Image.new('RGB', (side, side))
opaque.putdata((px * (side * side // max(1, len(px)) + 1))[:side * side])
pal_img = opaque.quantize(colors=max_colors, method=Image.MEDIANCUT)
palette = pal_img.getpalette()[:max_colors * 3]

tex = Image.open(inp).convert('RGB')
small_box = tex.resize((tex_size, tex_size), Image.BOX)
# snap to sprite palette
idx = small_box.quantize(colors=max_colors, palette=pal_img, dither=Image.NONE)
snapped = idx.convert('RGB')
# upscale back x4 with NEAREST for crisp texels in file (GLB filter=NEAREST set in Blender node / loader)
final = snapped.resize((tex_size * 4, tex_size * 4), Image.NEAREST)
final.save(out)
print(f"pixelated {inp} -> {out} base={tex_size}x{tex_size} palette={max_colors} final={final.size}")
