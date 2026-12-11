#!/usr/bin/env python3
"""Compare baseline GLBs vs workflow-v2b variants: dims/flatness, faces, size,
texture sharpness (mean |horizontal gradient| at common 512px), timing/VRAM
from runner status files. Writes output/workflow-v2b/compare_metrics.json.
Usage: python3 compare_metrics_v2b.py"""
import glob, io, json, os, struct
from PIL import Image

PIPE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(PIPE, "output", "workflow-v2b")


def glb_info(path):
    d = open(path, "rb").read()
    ln = struct.unpack("<I", d[12:16])[0]
    js = json.loads(d[20:20 + ln])
    off = 20 + ln
    bin_chunk = b""
    if off + 8 <= len(d):
        blen = struct.unpack("<I", d[off:off + 4])[0]
        bin_chunk = d[off + 8:off + 8 + blen]
    mins = [1e18] * 3; maxs = [-1e18] * 3; tris = 0
    for mesh in js.get("meshes", []):
        for p in mesh["primitives"]:
            acc = js["accessors"][p["attributes"]["POSITION"]]
            for i in range(3):
                mins[i] = min(mins[i], acc["min"][i]); maxs[i] = max(maxs[i], acc["max"][i])
            tris += js["accessors"][p["indices"]]["count"] // 3
    dims = [round(maxs[i] - mins[i], 4) for i in range(3)]  # GLB Y-up: [x, height, depth]
    tex = None
    for img in js.get("images", []):
        bv = js["bufferViews"][img["bufferView"]]
        raw = bin_chunk[bv.get("byteOffset", 0):bv.get("byteOffset", 0) + bv["byteLength"]]
        try:
            im = Image.open(io.BytesIO(raw)).convert("L")
            im512 = im.resize((512, 512))
            px = list(im512.getdata())
            grad = sum(abs(px[y * 512 + x + 1] - px[y * 512 + x]) for y in range(512) for x in range(511)) / (512 * 511)
            tex = {"size": list(Image.open(io.BytesIO(raw)).size), "sharpness512": round(grad, 3)}
        except Exception as e:
            tex = {"error": str(e)}
        break
    return {"dims_xyz_glb": dims, "height": dims[1], "depth_over_height": round(dims[2] / dims[1], 4) if dims[1] else None,
            "tris": tris, "bytes": len(d), "texture": tex}


def main():
    result = {}
    labels = ["F_same", "F_prof", "B_same", "B_nm", "L_same", "D_same", "D_prof",
              "I_same", "S_gui", "T_same"]
    finals = {}
    for f in glob.glob(os.path.join(OUT, "final", "*.glb")):
        finals[os.path.basename(f)[:-4]] = glb_info(f)
    for p in glob.glob(os.path.join(OUT, "final", "_status_*.json")):
        for name, rec in json.load(open(p)).items():
            lab = rec.get("label")
            key = f"{lab}_{name}"
            if key in finals:
                finals[key].update({"trellis_s": rec.get("trellis_duration_s"),
                                    "total_s": rec.get("total_s"),
                                    "vram_peak_GB": round(rec["vram_peak_used_bytes"] / 1e9, 2) if rec.get("vram_peak_used_bytes") else None,
                                    "sprite": rec.get("sprite"), "prep_size": rec.get("prep_size")})
    subjects = ["roman_figure_swordsman_l1", "roman_figure_bearer", "roman_figure_lumberjack",
                "roman_figure_donkey", "roman_item_sword", "roman_item_plank", "roman_item_bow",
                "nature_tree_0", "nature_tree_5"]
    for s in subjects:
        result[s] = {"baseline": glb_info(os.path.join(PIPE, "output", "roman", "models", s + ".glb"))}
        for key, info in sorted(finals.items()):
            if key.endswith(s):
                result[s][key[:-len(s) - 1] if key.startswith(("F_", "B_", "D_", "L_", "I_", "S_", "T_")) else key] = info
                result[s][key] = info
    json.dump(result, open(os.path.join(OUT, "compare_metrics.json"), "w"), indent=1)
    for s, variants in result.items():
        print("==", s)
        for k, v in variants.items():
            if k.startswith("roman_") or "_" not in k:
                continue
            print(f"  {k:12s} tris={v['tris']:6d} MB={v['bytes']/1e6:.2f} dims={v['dims_xyz_glb']} "
                  f"depth/h={v['depth_over_height']} tex={v.get('texture')} trellis={v.get('trellis_s')}s vram={v.get('vram_peak_GB')}GB")
    print("WROTE", os.path.join(OUT, "compare_metrics.json"))


if __name__ == "__main__":
    main()
