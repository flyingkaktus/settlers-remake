#!/usr/bin/env python3
"""Trim Banana-upscaled sprites and normalize size for in-game use.

For every PNG in sprites_banana_all: crop to the alpha bbox, resize so the
longest side is 512px (Lanczos), write to output/roman/models/sprites/.
"""
import glob, os, sys
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
    ROOT, "sprite3d-pipeline/output/roman/sprites_banana_anchor_all")
DST = os.path.join(ROOT, "sprite3d-pipeline/output/roman/graphics-upscaled")
MAXSIDE = 512


def main():
    os.makedirs(DST, exist_ok=True)
    ok = bad = 0
    for p in sorted(glob.glob(os.path.join(SRC, "*.png"))):
        im = Image.open(p).convert("RGBA")
        alpha = im.getchannel("A").point(lambda v: 255 if v > 8 else 0)
        bbox = alpha.getbbox()
        if not bbox:
            print("EMPTY", p, flush=True); bad += 1; continue
        im = im.crop(bbox)
        scale = MAXSIDE / max(im.size)
        if scale != 1.0:
            im = im.resize((max(1, round(im.width * scale)), max(1, round(im.height * scale))), Image.LANCZOS)
        im.save(os.path.join(DST, os.path.basename(p)))
        ok += 1
    print(f"PREP_DONE ok={ok} bad={bad} dst={DST}")


if __name__ == "__main__":
    main()
