#!/usr/bin/env python3
"""Measure baseline GLB bounding boxes (accessor min/max, Y-up) for all models
in output/roman/models/*.glb -> output/workflow-v2b/baseline_dims.json.
Used by batch_convert_v2b.py for per-asset height/longest normalization targets
(preserves each asset's in-game size while fixing the old width normalization).
Usage: python3 gen_baseline_dims.py"""
import glob, json, os, struct

PIPE = os.path.dirname(os.path.abspath(__file__))


def dims(path):
    d = open(path, "rb").read()
    ln = struct.unpack("<I", d[12:16])[0]
    js = json.loads(d[20:20 + ln])
    mins = [1e18] * 3; maxs = [-1e18] * 3; tris = 0
    for mesh in js.get("meshes", []):
        for p in mesh["primitives"]:
            acc = js["accessors"][p["attributes"]["POSITION"]]
            for i in range(3):
                mins[i] = min(mins[i], acc["min"][i]); maxs[i] = max(maxs[i], acc["max"][i])
            tris += js["accessors"][p["indices"]]["count"] // 3
    return {"dims_xyz": [round(maxs[i] - mins[i], 4) for i in range(3)], "tris": tris}


def main():
    out = {}
    for f in sorted(glob.glob(os.path.join(PIPE, "output", "roman", "models", "*.glb"))):
        out[os.path.basename(f)] = dims(f)
    dst = os.path.join(PIPE, "output", "workflow-v2b", "baseline_dims.json")
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    json.dump(out, open(dst, "w"), indent=1)
    print("WROTE", dst, len(out), "models")


if __name__ == "__main__":
    main()
