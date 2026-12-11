#!/usr/bin/env python3
"""Builds the Roman asset inventory + exporter manifests from game data.

Sources:
- buildings: jsettlers.common buildings/roman/*.xml  (<image for="FINAL"> first entry; alternates recorded)
- figures:   EMovableType values that are Roman-relevant (workers of Roman buildings
             + general types), sprite = first SETTLER_MATERIAL/SETTLER_ACTION_SEQ entry
             for that type in movables-ROMAN.txt (frame 0)
- items:     EMaterialType stack sprites (OBJECTS_FILE=1, sequence=stackIndex, image 0)

Outputs output/roman/inventory.json and per-category TSV manifests for SpriteExporter.
"""
import json, os, re, sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "sprite3d-pipeline", "output", "roman")
os.makedirs(OUT, exist_ok=True)

inv = {"buildings": [], "figures": [], "items": []}

# --- buildings ---
bdir = os.path.join(ROOT, "jsettlers.common/src/main/resources/jsettlers/common/buildings/roman")
for fn in sorted(os.listdir(bdir)):
    if not fn.endswith(".xml"): continue
    tree = ET.parse(os.path.join(bdir, fn))
    finals = []
    worker = None
    for img in tree.getroot().iter("image"):
        if img.get("for") == "FINAL":
            finals.append({"file": int(img.get("file")), "image": int(img.get("image")),
                           "sequence": int(img.get("sequence") or 0), "type": img.get("type") or "SETTLER"})
    for b in tree.getroot().iter("building"):
        worker = b.get("worker")
    if not finals: continue
    f0 = finals[0]
    inv["buildings"].append({
        "name": f"roman_building_{fn[:-4]}", "xml": fn, "worker": worker,
        "kind": "settler" if f0["type"] == "SETTLER" else "gui",
        "file": f0["file"], "sequence": f0["sequence"], "image": f0["image"],
        "alternates": finals[1:]})

# --- figures ---
mtxt = open(os.path.join(ROOT, "jsettlers.graphics/src/main/resources/jsettlers/graphics/map/draw/settlerimages/movables-ROMAN.txt")).read()
# type -> list of (file, seq) from SETTLER_MATERIAL / SETTLER_ACTION_SEQ / SETTLER_ACTION / SETTLER_BEND first entries
fig_src = {}
for m in re.finditer(r'SETTLER_(?:MATERIAL|ACTION_SEQ|ACTION|BEND)\(\s*([A-Z_0-9]+)\s*,[^)]*?,\s*(\d+)\s*,\s*(\d+)', mtxt):
    name, file_, seq = m.group(1), int(m.group(2)), int(m.group(3))
    fig_src.setdefault(name, {"file": file_, "sequence": seq})
# also direct assignment lines: TYPE, ACTION, MAT, DIR = file, seq, start, dur
for m in re.finditer(r'^([A-Z_0-9]+)\s*,\s*[A-Z_0-9\*]+\s*,\s*[^=\n]+=\s*(\d+)\s*,\s*(\d+)', mtxt, re.M):
    name = m.group(1)
    if name not in fig_src:
        fig_src[name] = {"file": int(m.group(2)), "sequence": int(m.group(3))}

# fallback: generic movables.txt with civilisation placeholder c<n> -> ROMAN file 10+n
gtxt = open(os.path.join(ROOT, "jsettlers.graphics/src/main/resources/jsettlers/graphics/map/draw/settlerimages/movables.txt")).read()
for m in re.finditer(r'SETTLER_(?:MATERIAL|ACTION_SEQ|ACTION|BEND)\(\s*([A-Z_0-9]+)\s*,[^)]*?,\s*c(\d+)\s*,\s*(\d+)', gtxt):
    name = m.group(1)
    if name not in fig_src:
        fig_src[name] = {"file": 10 + int(m.group(2)), "sequence": int(m.group(3))}
for m in re.finditer(r'^([A-Z_0-9]+)\s*,\s*[A-Z_0-9\*]+\s*,\s*[^=\n]+=\s*c(\d+)\s*,\s*(\d+)', gtxt, re.M):
    if m.group(1) not in fig_src:
        fig_src[m.group(1)] = {"file": 10 + int(m.group(2)), "sequence": int(m.group(3))}
# literal-file entries in generic file (roman-specific types + animals)
for m in re.finditer(r'SETTLER_(?:MATERIAL|ACTION_SEQ|ACTION|BEND)\(\s*([A-Z_0-9]+)\s*,[^)]*?,\s*(\d+)\s*,\s*(\d+)', gtxt):
    if m.group(1) not in fig_src:
        fig_src[m.group(1)] = {"file": int(m.group(2)), "sequence": int(m.group(3))}

workers = sorted({b["worker"] for b in inv["buildings"] if b["worker"]})
general = ["BEARER", "DIGGER", "PIONEER", "GEOLOGIST", "THIEF", "MAGE",
           "SWORDSMAN_L1", "SWORDSMAN_L2", "SWORDSMAN_L3",
           "PIKEMAN_L1", "PIKEMAN_L2", "PIKEMAN_L3",
           "BOWMAN_L1", "BOWMAN_L2", "BOWMAN_L3",
           "DONKEY", "FERRY", "CARGO_SHIP"]
figure_types = []
for t in workers + general:
    if t not in figure_types: figure_types.append(t)
for t in figure_types:
    src = fig_src.get(t)
    inv["figures"].append({"name": f"roman_figure_{t.lower()}", "movableType": t,
                           "kind": "settler", "file": src["file"] if src else None,
                           "sequence": src["sequence"] if src else None, "image": 0,
                           "source_resolved": src is not None})

# --- items (material stacks) ---
emat = open(os.path.join(ROOT, "jsettlers.common/src/main/java/jsettlers/common/material/EMaterialType.java")).read()
for m in re.finditer(r'^\s*([A-Z_]+)\(\(short\)\s*(\d+),\s*(\d+),\s*(\d+),\s*(true|false),', emat, re.M):
    name, stack, gui_file, gui_base, droppable = m.group(1), int(m.group(2)), int(m.group(3)), int(m.group(4)), m.group(5) == "true"
    if stack > 0:
        inv["items"].append({"name": f"roman_item_{name.lower()}", "material": name,
                             "kind": "settler", "file": 1, "sequence": stack, "image": 0,
                             "gui_icon": {"file": gui_file, "sequence": gui_base}})

json.dump(inv, open(os.path.join(OUT, "inventory.json"), "w"), indent=1)
for cat in ("buildings", "figures", "items"):
    rows = [e for e in inv[cat] if e.get("file") is not None]
    with open(os.path.join(OUT, f"manifest_{cat}.tsv"), "w") as f:
        for e in rows:
            f.write(f'{e["name"]}\t{e["kind"]}\t{e["file"]}\t{e["sequence"]}\t{e["image"]}\n')
    print(cat, "total", len(inv[cat]), "exportable", len(rows))
print("figures unresolved:", [e["name"] for e in inv["figures"] if not e["source_resolved"]])
