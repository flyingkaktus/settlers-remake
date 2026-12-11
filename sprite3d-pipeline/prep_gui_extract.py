#!/usr/bin/env python3
"""Extract the subject from an opaque GUI icon (framed picture, no alpha).

GUI icons from linkmap.txt / EMaterialType guiFile+guiBase are fully opaque
rectangles: black border + mottled blue-grey stone background + subject.
This script region-grows the background from the image border (a neighbour
pixel joins the background if its colour is within --tol of the pixel it is
reached from) and makes it transparent. Used to test GUI icons as TRELLIS
input (see WORKFLOW_V2_FIGURES_ITEMS_TREES.md). Subject = pixels NOT reached.

Usage: python3 prep_gui_extract.py <in.png> <out.png> [--tol 28]
"""
import argparse
from collections import deque
from PIL import Image


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("inp"); ap.add_argument("out")
    ap.add_argument("--tol", type=int, default=28)
    a = ap.parse_args()
    im = Image.open(a.inp).convert("RGB")
    w, h = im.size
    px = im.load()
    bg = [[False] * w for _ in range(h)]
    q = deque()
    for x in range(w):
        q.append((x, 0)); q.append((x, h - 1))
    for y in range(h):
        q.append((0, y)); q.append((w - 1, y))
    while q:
        x, y = q.popleft()
        if bg[y][x]:
            continue
        bg[y][x] = True
        r0, g0, b0 = px[x, y]
        for nx, ny in ((x+1, y), (x-1, y), (x, y+1), (x, y-1)):
            if 0 <= nx < w and 0 <= ny < h and not bg[ny][nx]:
                r1, g1, b1 = px[nx, ny]
                if abs(r1 - r0) + abs(g1 - g0) + abs(b1 - b0) <= a.tol * 3 // 2:
                    q.append((nx, ny))
    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    op = out.load()
    n_subj = 0
    for y in range(h):
        for x in range(w):
            if not bg[y][x]:
                op[x, y] = px[x, y] + (255,)
                n_subj += 1
    out.save(a.out)
    bb = out.getchannel("A").getbbox()
    print(f"GUI_EXTRACT in={a.inp} subject_px={n_subj}/{w*h} bbox={bb} out={a.out}")


if __name__ == "__main__":
    main()
