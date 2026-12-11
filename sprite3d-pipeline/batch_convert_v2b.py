#!/usr/bin/env python3
"""Workflow-V2b batch converter for figures / items / nature (trees).

Winner pipeline (see WORKFLOW_V2_FIGURES_ITEMS_TREES.md):
  input prep (NN upscale >=512px longest edge, or Lanczos with --prep lanczos)
  -> TRELLIS.2 cleanup512 with HD overrides (Remesh solid/256 unchanged unless
     overridden, Comfy Decimate 150000, Unwrap 2048, BakeTexture 2048, seed 43)
  -> Blender process (blender_process_v2b.py): island cleanup, decimate to
     category faces, normalize on category axis (figures/trees: height,
     items: longest dimension) instead of legacy footprint width
  -> baked texture (2048) Lanczos-downscaled to category tex size (no pixelation)
  -> blender_finalize.py (single base-color texture) -> qa_check.py.

Category defaults (override per run with --faces/--tex/--norm-mode/--norm-value):
  figures: faces 12000, tex 512, norm height, target = baseline GLB height
    (tex 512 post-only-tested equivalent to the 1024 runs at render scale,
     montage_tex512.png; halves figure GLB size)
  items:   faces  8000, tex  512, norm longest, target = baseline GLB longest dim
  nature:  faces 20000, tex 1024, norm height, target = baseline GLB height
With --norm-from-baseline (default on) the per-asset target is read from
output/workflow-v2b/baseline_dims.json (generated from output/roman/models/*.glb
accessor min/max; GLB is Y-up so height = dims[1]); this preserves each asset's
in-game size exactly while removing the width/pose dependence of the old
footprint normalization. Fallbacks: figures 0.4, items 0.5, nature 0.9.

Inputs: default sprite = output/roman/sprites_<category>/<name>.png.
--input-map <json>: {"<asset_name>": "<png path>", ...} overrides individual
inputs (e.g. alternative idle-direction frames / extracted GUI icons).
--input-dir DIR: alternative sprite folder (same filenames).

Usage:
  python3 batch_convert_v2b.py --category figures --label F_same swordsman_l1
  python3 batch_convert_v2b.py --category items --label S_same --outdir output/workflow-v2b/final sword
  python3 batch_convert_v2b.py --category nature --label T_same tree_0
Resumable: existing final GLBs in outdir are skipped. Requires ComfyUI on :8190
and Blender. Never writes to output/roman/models unless --outdir points there.
"""
import argparse, glob, json, os, shutil, subprocess, sys, time
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PIPE = os.path.join(ROOT, "sprite3d-pipeline")
BASE_DIMS = os.path.join(PIPE, "output", "workflow-v2b", "baseline_dims.json")
BLENDER = shutil.which("blender") or "/home/pluto/.local/bin/blender"

CAT = {
    "figures": {"faces": 12000, "tex": 512, "norm_mode": "height", "norm_fallback": 0.4},
    "items":   {"faces": 8000,  "tex": 512,  "norm_mode": "longest", "norm_fallback": 0.5},
    "nature":  {"faces": 20000, "tex": 1024, "norm_mode": "height", "norm_fallback": 0.9},
}


def run(cmd, timeout=1800):
    print(">", " ".join(cmd[:8]), "...", flush=True)
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    if r.returncode != 0:
        raise RuntimeError(f"cmd failed: {(r.stdout + r.stderr)[-1500:]}")
    return r.stdout


def baseline_norm_target(name, category, norm_mode):
    """Per-asset normalization target from the baseline GLB dims (Y-up: height=dims[1])."""
    try:
        dims = json.load(open(BASE_DIMS))[f"{name}.glb"]["dims_xyz"]
    except Exception:
        return CAT[category]["norm_fallback"]
    if norm_mode == "height":
        return dims[1]
    if norm_mode == "longest":
        return max(dims)
    return max(dims[0], dims[2])  # width (footprint)


def prep_input(sprite, prep_path, prep):
    im = Image.open(sprite).convert("RGBA")
    if prep == "lanczos":
        s = 512 / max(im.size)
        out = im.resize((max(1, round(im.width * s)), max(1, round(im.height * s))), Image.LANCZOS)
    else:  # nn: integer upscale so longest edge >= 512 (legacy prep)
        factor = max(1, -(-512 // max(im.size)))
        out = im.resize((im.width * factor, im.height * factor), Image.NEAREST)
    out.save(prep_path)
    return out.size


def convert(name, sprite, args, norm_value):
    cfg = CAT[args.category]
    faces, tex = args.faces or cfg["faces"], args.tex or cfg["tex"]
    final = os.path.join(args.outdir, f"{args.label}_{name}.glb") if args.prefix_final else os.path.join(args.outdir, f"{name}.glb")
    if os.path.exists(final):
        return {"name": name, "status": "skipped-existing", "final": final}
    work = os.path.join(PIPE, "output", "workflow-v2b", "work", args.label, name)
    os.makedirs(work, exist_ok=True)
    prep = os.path.join(work, "input_big.png")
    prep_size = prep_input(sprite, prep, args.prep)
    t0 = time.time()
    prefix = f"wv2b_{args.label}_{name}"
    run(["python3", os.path.join(PIPE, "run_trellis_v2.py"), "--workflow", "cleanup512",
         "--input", prep, "--outdir", work, "--prefix", prefix, "--seed", str(args.seed),
         "--remesh-res", str(args.remesh_res), "--sign-mode", args.sign_mode, "--qef", str(args.qef),
         "--decimate", "150000", "--bake-size", "2048", "--unwrap-size", "2048"])
    pdir = os.path.join(work, "processed")
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
         os.path.join(PIPE, "blender_process_v2b.py"), "--", "process",
         os.path.join(work, prefix + ".glb"), pdir, str(faces), str(norm_value), args.norm_mode])
    tex_path = os.path.join(pdir, f"texture_final{tex}.png")
    Image.open(os.path.join(pdir, "texture_orig.png")).convert("RGB").resize(
        (tex, tex), Image.LANCZOS).save(tex_path)
    os.makedirs(args.outdir, exist_ok=True)
    proc_glb = os.path.join(pdir, "processed_notexswap.glb")
    if args.thicken_ratio:
        # flat TRELLIS reliefs (depth/height ~0.004) -> closed solid, same front texture
        thick = os.path.join(pdir, "thick_notexswap.glb")
        run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
             os.path.join(PIPE, "blender_thicken_v2b.py"), "--",
             proc_glb, thick, str(args.thicken_ratio)])
        proc_glb = thick
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
         os.path.join(PIPE, "blender_finalize.py"), "--",
         proc_glb, tex_path, final])
    qa_out = os.path.join(work, "qa.json")
    run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
         os.path.join(PIPE, "qa_check.py"), "--", final, qa_out])
    qa = json.load(open(qa_out))
    meta = json.load(open(os.path.join(work, "trellis_meta.json")))
    rec = {"name": name, "label": args.label, "status": "ok", "sprite": os.path.abspath(sprite),
           "prep": args.prep, "prep_size": list(prep_size),
           "faces_target": faces, "tex": tex, "norm_mode": args.norm_mode, "norm_value": norm_value,
           "thicken_ratio": args.thicken_ratio,
           "remesh_res": args.remesh_res, "sign_mode": args.sign_mode, "qef": args.qef, "seed": args.seed,
           "prompt_id": meta.get("prompt_id"), "trellis_duration_s": meta.get("duration_s"),
           "vram_peak_used_bytes": meta.get("vram_peak_used_bytes"),
           "total_s": round(time.time() - t0, 1),
           "faces": qa["faces"], "boundary_edges": qa["boundary_edges"],
           "nonmanifold_edges": qa["nonmanifold_edges"], "island_count": qa["island_count"],
           "bytes": qa["bytes"], "textures": qa["textures"], "final": final}
    if args.render:
        rdir = os.path.join(args.outdir, "renders")
        run([BLENDER, "-b", "--factory-startup", "-noaudio", "--python",
             os.path.join(PIPE, "blender_process.py"), "--", "render",
             final, rdir, f"{args.label}_{name}"])
        rec["render_prefix"] = f"{args.label}_{name}"
    return rec


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("substr", nargs="?", default="")
    ap.add_argument("--category", required=True, choices=sorted(CAT))
    ap.add_argument("--label", required=True, help="variant label, used in work dir / final prefix")
    ap.add_argument("--outdir", default=os.path.join(PIPE, "output", "workflow-v2b", "final"))
    ap.add_argument("--prefix-final", action="store_true", help="name finals <label>_<name>.glb")
    ap.add_argument("--input-dir", help="alternative sprite folder (same filenames)")
    ap.add_argument("--input-map", help="JSON {asset_name: png_path} input overrides")
    ap.add_argument("--faces", type=int)
    ap.add_argument("--tex", type=int)
    ap.add_argument("--seed", type=int, default=43)
    ap.add_argument("--prep", choices=["nn", "lanczos"], default="nn")
    ap.add_argument("--remesh-res", type=int, default=256)
    ap.add_argument("--sign-mode", default="solid")
    ap.add_argument("--qef", type=int, default=0)
    ap.add_argument("--norm-mode", choices=["width", "height", "longest"])
    ap.add_argument("--norm-value", type=float, help="explicit normalization target (overrides baseline)")
    ap.add_argument("--no-baseline-norm", action="store_true", help="use category fallback target")
    ap.add_argument("--render", action="store_true", help="render 5 views per final model")
    ap.add_argument("--thicken-ratio", type=float, help="if set (e.g. 0.35 figures, 0.5 trees): "
                    "thicken flat relief along depth to this depth/height ratio (blender_thicken_v2b.py)")
    args = ap.parse_args()
    args.norm_mode = args.norm_mode or CAT[args.category]["norm_mode"]
    input_map = json.load(open(args.input_map)) if args.input_map else {}
    sdir = args.input_dir or os.path.join(PIPE, "output", "roman", f"sprites_{args.category}")
    names = sorted({os.path.splitext(os.path.basename(p))[0] for p in glob.glob(os.path.join(sdir, "*.png"))}
                   | set(input_map))
    if args.substr:
        names = [n for n in names if args.substr in n]
    if not names:
        sys.exit(f"no assets matching {args.substr!r} in {sdir}")
    os.makedirs(args.outdir, exist_ok=True)
    status_path = os.path.join(args.outdir, f"_status_{args.label}_{args.category}.json")
    status = json.load(open(status_path)) if os.path.exists(status_path) else {}
    for name in names:
        sprite = input_map.get(name, os.path.join(sdir, name + ".png"))
        if not os.path.exists(sprite):
            status[name] = {"name": name, "status": f"FAILED: no sprite {sprite}"}
            json.dump(status, open(status_path, "w"), indent=1)
            continue
        norm_value = args.norm_value or (CAT[args.category]["norm_fallback"] if args.no_baseline_norm
                                         else baseline_norm_target(name, args.category, args.norm_mode))
        try:
            r = convert(name, sprite, args, norm_value)
        except Exception as e:
            r = {"name": name, "status": f"FAILED: {str(e)[:400]}"}
        status[name] = r
        json.dump(status, open(status_path, "w"), indent=1)
        print("RESULT_V2B", args.label, name, r["status"], flush=True)
    print(f"BATCH_V2B_DONE label={args.label} outdir={args.outdir} status={status_path}")


if __name__ == "__main__":
    main()
