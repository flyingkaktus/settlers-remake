#!/usr/bin/env python3
"""Workflow-v2 batch converter (winner of the WORKFLOW_V2 experiment).

Per building: old NN-upscale input (>=512px longest edge, as batch_convert.py)
-> TRELLIS.2 cleanup512 workflow with HD overrides (Remesh solid/256 unchanged,
Comfy Decimate 150000, Unwrap 2048, BakeTexture 2048, seed 43)
-> Blender process 40000 faces / 2 tiles (blender_process.py)
-> texture_orig (2048 baked) Lanczos-downscaled to 1024 (no pixelation)
-> blender_finalize.py (single base-color texture, linear, no MR map)
-> topology QA (qa_check.py).

Usage: python3 batch_convert_v2.py [name-substring] [--outdir DIR] [--faces 40000] [--tex 1024] [--seed 43]
Default outdir: output/workflow-v2/final-batch (never overwrites output/roman/models).
Resumable: existing final GLBs in outdir are skipped. Requires ComfyUI on :8190 + blender.
"""
import argparse, glob, json, os, shutil, subprocess, sys, time
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PIPE = os.path.join(ROOT, "sprite3d-pipeline")
sys.path.insert(0, PIPE)
BLENDER = shutil.which("blender") or "/home/pluto/.local/bin/blender"


def run(cmd, timeout=1200):
    print(">", " ".join(cmd[:8]), "...", flush=True)
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    if r.returncode != 0:
        raise RuntimeError(f"cmd failed: {(r.stdout + r.stderr)[-1500:]}")
    return r.stdout


def convert(name, sprite, outdir, faces, tex, seed):
    final = os.path.join(outdir, f"{name}.glb")
    if os.path.exists(final):
        return {"name": name, "status": "skipped-existing"}
    work = os.path.join(PIPE, "output", "workflow-v2", "work-batch", name)
    os.makedirs(work, exist_ok=True)
    im = Image.open(sprite).convert("RGBA")
    factor = max(1, -(-512 // max(im.size)))  # same NN prep as batch_convert.py
    prep = os.path.join(work, "input_big.png")
    im.resize((im.width * factor, im.height * factor), Image.NEAREST).save(prep)
    t0 = time.time()
    run(["python3", os.path.join(PIPE, "run_trellis_v2.py"), "--workflow", "cleanup512",
         "--input", prep, "--outdir", work, "--prefix", f"wv2batch_{name}", "--seed", str(seed),
         "--remesh-res", "256", "--sign-mode", "solid", "--qef", "0",
         "--decimate", "150000", "--bake-size", "2048", "--unwrap-size", "2048"])
    pdir = os.path.join(work, "processed")
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
         os.path.join(PIPE, "blender_process.py"), "--", "process",
         os.path.join(work, f"wv2batch_{name}.glb"), pdir, str(faces), "2.0"])
    tex1024 = os.path.join(pdir, "texture_final1024.png")
    Image.open(os.path.join(pdir, "texture_orig.png")).convert("RGB").resize(
        (tex, tex), Image.LANCZOS).save(tex1024)
    os.makedirs(outdir, exist_ok=True)
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
         os.path.join(PIPE, "blender_finalize.py"), "--",
         os.path.join(pdir, "processed_notexswap.glb"), tex1024, final])
    qa_out = os.path.join(work, "qa.json")
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
         os.path.join(PIPE, "qa_check.py"), "--", final, qa_out])
    qa = json.load(open(qa_out))
    meta = json.load(open(os.path.join(work, "trellis_meta.json")))
    return {"name": name, "status": "ok", "prompt_id": meta.get("prompt_id"),
            "trellis_duration_s": meta.get("duration_s"), "total_s": round(time.time() - t0, 1),
            "faces": qa["faces"], "boundary_edges": qa["boundary_edges"],
            "nonmanifold_edges": qa["nonmanifold_edges"], "island_count": qa["island_count"],
            "bytes": qa["bytes"], "textures": qa["textures"]}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("substr", nargs="?", default="")
    ap.add_argument("--outdir", default=os.path.join(PIPE, "output", "workflow-v2", "final-batch"))
    ap.add_argument("--faces", type=int, default=40000)
    ap.add_argument("--tex", type=int, default=1024)
    ap.add_argument("--seed", type=int, default=43)
    ap.add_argument("--category", default="buildings", help="sprites_<category> folder")
    args = ap.parse_args()
    sdir = os.path.join(PIPE, "output", "roman", f"sprites_{args.category}")
    sprites = sorted(glob.glob(os.path.join(sdir, "*.png")))
    if args.substr: sprites = [s for s in sprites if args.substr in s]
    if not sprites: sys.exit(f"no sprites matching {args.substr!r} in {sdir}")
    status_path = os.path.join(args.outdir, "_status.json")
    os.makedirs(args.outdir, exist_ok=True)
    status = json.load(open(status_path)) if os.path.exists(status_path) else {}
    for s in sprites:
        name = os.path.splitext(os.path.basename(s))[0]
        try:
            r = convert(name, s, args.outdir, args.faces, args.tex, args.seed)
        except Exception as e:
            r = {"name": name, "status": f"FAILED: {str(e)[:400]}"}
        status[name] = r
        json.dump(status, open(status_path, "w"), indent=1)
        print("RESULT_V2", name, r["status"], flush=True)
    ok = sum(1 for v in status.values() if v["status"] in ("ok", "skipped-existing"))
    print(f"BATCH_V2_DONE ok={ok}/{len(sprites)} outdir={args.outdir}")


if __name__ == "__main__":
    main()
