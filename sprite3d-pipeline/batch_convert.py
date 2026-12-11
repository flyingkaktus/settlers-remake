#!/usr/bin/env python3
"""Batch-convert Roman sprites to 3D pixel-art GLBs with the established pipeline:
NN-upscale -> TRELLIS.2 (512, Remesh solid/256) -> Blender clean/decimate/normalize
-> pixel texture (sprite palette) -> texswap -> topology QA.
Usage: python3 batch_convert.py <buildings|figures|items> [name-substring-filter]
Resumable: assets with an existing final GLB are skipped.
"""
import glob, hashlib, json, os, shutil, subprocess, sys, time, urllib.request, uuid
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PIPE = os.path.join(ROOT, "sprite3d-pipeline")
OUT = os.path.join(PIPE, "output", "roman")
sys.path.insert(0, PIPE)
from run_trellis import build_prompt, upload, COMFY  # noqa: E402

BLENDER = shutil.which("blender") or "/home/pluto/.local/bin/blender"
CAT = {
    "buildings": {"faces": 8000, "width": 2.0, "tex": 256, "colors": 32},
    "figures":   {"faces": 3000, "width": 0.4, "tex": 128, "colors": 24},
    "items":     {"faces": 2000, "width": 0.5, "tex": 128, "colors": 24},
    "nature":    {"faces": 3000, "width": 0.9, "tex": 128, "colors": 24},
}

def run(cmd, **kw):
    print(">", " ".join(cmd[:6]), "...", flush=True)
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=1200, **kw)
    if r.returncode != 0:
        raise RuntimeError(f"cmd failed {cmd[0]} {cmd[2] if len(cmd) > 2 else ''}: {r.stdout[-1500:]} {r.stderr[-1500:]}")
    return r.stdout

def trellis(png_path, name, workdir):
    up = upload(png_path)
    prompt = build_prompt(up, 43, save_prefix=f"roman_{name}")
    req = urllib.request.Request(COMFY + "/prompt",
        data=json.dumps({"prompt": prompt, "client_id": uuid.uuid4().hex}).encode(),
        headers={"Content-Type": "application/json"})
    pid = json.load(urllib.request.urlopen(req))["prompt_id"]
    while True:
        time.sleep(8)
        hist = json.load(urllib.request.urlopen(COMFY + f"/history/{pid}"))
        if pid in hist:
            st = hist[pid].get("status", {}).get("status_str")
            if st == "success": break
            if st == "error": raise RuntimeError(f"TRELLIS error for {name}")
    cands = [p for p in glob.glob(os.path.expanduser("~/Applications/ComfyUI/output/3d/TRELLIS2/*.glb"))
             if os.path.basename(p).startswith(f"roman_{name}_")]
    if not cands: raise RuntimeError(f"no GLB output for {name}")
    src = max(cands, key=os.path.getmtime)
    dst = os.path.join(workdir, "raw.glb")
    shutil.copy2(src, dst)
    return dst, pid

def convert(cat, name, sprite):
    cfg = CAT[cat]
    wdir = os.path.join(OUT, "work", cat, name); os.makedirs(wdir, exist_ok=True)
    final = os.path.join(OUT, "models", f"{name}.glb")
    if os.path.exists(final):
        return {"name": name, "status": "skipped-existing"}
    im = Image.open(sprite).convert("RGBA")
    factor = max(1, -(-512 // max(im.size)))  # int upscale so longest edge >=512
    big = im.resize((im.width * factor, im.height * factor), Image.NEAREST)
    prep = os.path.join(wdir, "input_big.png"); big.save(prep)
    raw, pid = trellis(prep, name, wdir)
    pdir = os.path.join(wdir, "processed"); os.makedirs(pdir, exist_ok=True)
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python", os.path.join(PIPE, "blender_process.py"), "--",
         "process", raw, pdir, str(cfg["faces"]), str(cfg["width"])])
    pix = os.path.join(pdir, "texture_pixel.png")
    run(["python3", os.path.join(PIPE, "pixelate_texture.py"), os.path.join(pdir, "texture_orig.png"),
         sprite, pix, str(cfg["tex"]), str(cfg["colors"])])
    os.makedirs(os.path.dirname(final), exist_ok=True)
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python", os.path.join(PIPE, "blender_process.py"), "--",
         "texswap", os.path.join(pdir, "processed_notexswap.glb"), pix, final])
    qa_out = os.path.join(wdir, "qa.json")
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python", os.path.join(PIPE, "qa_check.py"), "--",
         final, qa_out])
    qa = json.load(open(qa_out))
    return {"name": name, "status": "ok", "prompt_id": pid, "upscale": factor,
            "faces": qa["faces"], "boundary_edges": qa["boundary_edges"],
            "nonmanifold_edges": qa["nonmanifold_edges"], "islands": qa["island_count"],
            "bytes": qa["bytes"], "textures": qa["textures"]}

def main():
    cat = sys.argv[1]
    substr = sys.argv[2] if len(sys.argv) > 2 else ""
    sdir = os.path.join(OUT, f"sprites_{cat}")
    sprites = sorted(glob.glob(os.path.join(sdir, "*.png")))
    if substr: sprites = [s for s in sprites if substr in s]
    status_path = os.path.join(OUT, f"status_{cat}.json")
    status = json.load(open(status_path)) if os.path.exists(status_path) else {}
    for s in sprites:
        name = os.path.splitext(os.path.basename(s))[0]
        try:
            r = convert(cat, name, s)
        except Exception as e:
            r = {"name": name, "status": f"FAILED: {str(e)[:400]}"}
        status[name] = r
        json.dump(status, open(status_path, "w"), indent=1)
        print("RESULT", cat, name, r["status"], flush=True)
    ok = sum(1 for v in status.values() if v["status"] in ("ok", "skipped-existing"))
    print(f"BATCH_DONE {cat} ok={ok}/{len(status)}")

if __name__ == "__main__":
    main()
