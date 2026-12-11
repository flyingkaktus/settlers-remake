#!/usr/bin/env python3
"""Quantitative comparison baseline (old roman model) vs workflow-v2 final.

Per building (castle/lumberjack/small_livinghouse):
- sprite opaque-pixel mean color
- overview-render foreground mean color (bg = corner color, center crop,
  ground-plane green excluded heuristically) -> RGB distance to sprite mean
- texture sharpness: mean abs horizontal gradient on a native-res center crop
  (v2: texture_orig.png 2048 baked; baseline: texture_pixel.png from old workdir)
- faces / GLB bytes (baseline status json vs v2 final_qa.json)

Pure PIL (no numpy needed). Prints a table and writes compare_metrics.json.
"""
import json, math, os
from PIL import Image

PIPE = os.path.dirname(os.path.abspath(__file__))
BUILDINGS = {
    "roman_building_castle": ("castle", "castle_Coldinput"),
    "roman_building_lumberjack": ("lumberjack", "lumberjack_Coldinput"),
    "roman_building_small_livinghouse": ("smallhouse", "smallhouse_Coldinput"),
}


def mean_color_opaque(path):
    im = Image.open(path).convert("RGBA")
    px = [p for p in im.getdata() if p[3] > 10]
    n = len(px)
    return tuple(sum(p[i] for p in px) / n for i in range(3))


def render_fg_mean(path):
    im = Image.open(path).convert("RGB")
    w, h = im.size
    bg = im.getpixel((2, 2))  # corner = world background
    crop = im.crop((w // 4, h // 4, 3 * w // 4, 3 * h // 4))
    sel = []
    for r, g, b in crop.getdata():
        if abs(r - bg[0]) + abs(g - bg[1]) + abs(b - bg[2]) < 24:  # background
            continue
        if g > r + 12 and g > b + 12:  # green ground plane
            continue
        sel.append((r, g, b))
    if not sel: return None, 0
    n = len(sel)
    return tuple(sum(p[i] for p in sel) / n for i in range(3)), n


def sharpness(path, crop=512):
    im = Image.open(path).convert("L")
    w, h = im.size
    x0, y0 = (w - crop) // 2, (h - crop) // 2
    im = im.crop((x0, y0, x0 + crop, y0 + crop))
    px = im.load()
    tot, cnt = 0, 0
    for y in range(crop):
        prev = px[0, y]
        for x in range(1, crop):
            v = px[x, y]
            tot += abs(v - prev); cnt += 1; prev = v
    return tot / cnt


def dist(a, b):
    return math.sqrt(sum((a[i] - b[i]) ** 2 for i in range(3)))


rows = []
for name, (short, wdir) in BUILDINGS.items():
    spr = mean_color_opaque(os.path.join(PIPE, "output/roman/sprites_buildings", name + ".png"))
    row = {"building": name, "sprite_mean_rgb": [round(x, 1) for x in spr]}
    for label, prefix in (("base", "base_"), ("v2", "F_")):
        m, n = render_fg_mean(os.path.join(PIPE, "output/workflow-v2/renders", f"{prefix}{short}_overview_iso.png"))
        row[f"{label}_fg_mean_rgb"] = [round(x, 1) for x in m] if m else None
        row[f"{label}_fg_pixels"] = n
        row[f"{label}_color_dist_to_sprite"] = round(dist(spr, m), 1) if m else None
    row["v2_texture_sharpness_2048crop"] = round(sharpness(os.path.join(
        PIPE, "output/workflow-v2/work", wdir, "processed40k/texture_orig.png")), 2)
    base_tex = os.path.join(PIPE, "output/roman/work/buildings", name, "processed/texture_pixel.png")
    row["base_texture_sharpness_pixelcrop"] = round(sharpness(base_tex), 2) if os.path.exists(base_tex) else None
    qa = json.load(open(os.path.join(PIPE, "output/workflow-v2/work", wdir, "final_qa.json")))
    row["v2_faces"], row["v2_bytes"] = qa["faces"], qa["bytes"]
    st = json.load(open(os.path.join(PIPE, "output/roman/status_buildings.json")))[name]
    if "faces" in st:
        row["base_faces"], row["base_bytes"] = st["faces"], st["bytes"]
    else:  # skipped-existing entries lack stats: read old processed stats + file size
        ps = json.load(open(os.path.join(PIPE, "output/roman/work/buildings", name, "processed/processed_stats.json")))
        row["base_faces"] = ps["polygons"]
        row["base_bytes"] = os.path.getsize(os.path.join(PIPE, "output/roman/models", name + ".glb"))
    meta = json.load(open(os.path.join(PIPE, "output/workflow-v2/work", wdir, "trellis_meta.json")))
    row["v2_trellis_duration_s"] = meta.get("duration_s")
    row["v2_vram_peak_used_gb"] = round(meta["vram_peak_used_bytes"] / 1e9, 2) if meta.get("vram_peak_used_bytes") else None
    rows.append(row)
    print(json.dumps(row, indent=1))

out = os.path.join(PIPE, "output/workflow-v2/compare_metrics.json")
json.dump(rows, open(out, "w"), indent=1)
print("WROTE", out)
