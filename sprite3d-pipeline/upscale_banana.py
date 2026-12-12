#!/usr/bin/env python3
"""Upscale retro pixel-art sprites via Replicate google/nano-banana-3.

Model: 1K resolution, native transparent background, minimal retouch prompt.
Token: env REPLICATE_API_TOKEN or ~/.config/settlers-remake/replicate_token.

Usage:
  upscale_banana.py <input_png>... --outdir DIR [--prompt TEXT] [--force]
Skips outputs that already exist (unless --force).
"""
import argparse, base64, json, os, sys, time
import requests

MODEL = "google/nano-banana-3"
DEFAULT_PROMPT = (
    "Scale up this retro pixel art sprite minimally. Keep the exact same "
    "retro pixel art style, colors, pose and composition - just higher "
    "resolution with clean, sharp pixels. Add only a little bit more "
    "detail: slightly clearer facial features, clothing folds and material "
    "texture, subtle and restrained. Do not add or remove anything."
)


def get_token():
    tok = os.environ.get("REPLICATE_API_TOKEN", "").strip()
    if not tok:
        p = os.path.expanduser("~/.config/settlers-remake/replicate_token")
        if os.path.exists(p):
            tok = open(p).read().strip()
    if not tok:
        sys.exit("REPLICATE_API_TOKEN fehlt (env oder ~/.config/settlers-remake/replicate_token)")
    return tok


def prep_image(path, scale):
    """Nearest-neighbour enlarge + transparent padding so the model can read tiny sprites."""
    import io
    from PIL import Image
    im = Image.open(path).convert("RGBA")
    if scale > 1:
        im = im.resize((im.width * scale, im.height * scale), Image.NEAREST)
    pad = max(im.width, im.height) // 8
    canvas = Image.new("RGBA", (im.width + 2 * pad, im.height + 2 * pad), (0, 0, 0, 0))
    canvas.paste(im, (pad, pad))
    buf = io.BytesIO()
    canvas.save(buf, "PNG")
    return buf.getvalue()


DIRS_LF = ["south_west", "north_west", "north_east", "south_east", "west", "east"]

VIEW_DESCRIPTIONS = {
    "south_west": "front three-quarter view, character facing toward the viewer and slightly to the left (south-west)",
    "west": "side view from the left, character facing left (west)",
    "north_west": "back three-quarter view, character facing away from the viewer to the left (north-west)",
    "north_east": "back three-quarter view, character facing away from the viewer to the right (north-east)",
    "east": "side view from the right, character facing right (east)",
    "south_east": "front three-quarter view, character facing toward the viewer and slightly to the right (south-east)",
}


def figure_type_of(path):
    n = os.path.basename(path)[:-4]
    for d in DIRS_LF:
        if n.endswith("_" + d):
            return n[: -(len(d) + 1)]
    return n


def upscale(path, out_path, prompt, token, prep_scale=1, thinking="high", ref_paths=()):
    images = []
    for rp in ref_paths:
        images.append("data:image/png;base64," + base64.b64encode(open(rp, "rb").read()).decode())
    images.append("data:image/png;base64," + base64.b64encode(prep_image(path, prep_scale)).decode())
    data_uri = images[0]
    if ref_paths:
        prompt = prompt + (
            " The first image is the master reference for this exact "
            "character/object: keep face, hairstyle, outfit, colors, "
            "equipment and proportions identical to it. The last image is "
            "only a rough pose/view guide. Output a single sprite."
        )
    payload = {
        "input": {
            "prompt": prompt,
            "image_input": images,
            "resolution": "1K",
            "aspect_ratio": "match_input_image",
            "transparent_background": True,
            "thinking_level": thinking,
            "output_format": "png",
        }
    }
    for attempt in range(10):
        r = requests.post(
            f"https://api.replicate.com/v1/models/{MODEL}/predictions",
            headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json", "Prefer": "wait"},
            json=payload, timeout=300,
        )
        if r.status_code == 429:
            wait = 30 * (attempt + 1)
            print(f"429 rate limited, warte {wait}s ...", flush=True)
            time.sleep(wait)
            continue
        break
    r.raise_for_status()
    pred = r.json()
    while pred.get("status") not in ("succeeded", "failed", "canceled"):
        time.sleep(3)
        r = requests.get(f"https://api.replicate.com/v1/predictions/{pred['id']}",
                         headers={"Authorization": f"Bearer {token}"}, timeout=60)
        r.raise_for_status()
        pred = r.json()
    if pred.get("status") != "succeeded":
        raise RuntimeError(f"Prediction {pred.get('status')}: {pred.get('error')}")
    out = pred.get("output")
    url = out[0] if isinstance(out, list) else out
    img = requests.get(url, timeout=300)
    img.raise_for_status()
    with open(out_path, "wb") as f:
        f.write(img.content)
    return pred.get("id")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("inputs", nargs="+")
    ap.add_argument("--outdir", required=True)
    ap.add_argument("--prompt", default=DEFAULT_PROMPT)
    ap.add_argument("--force", action="store_true")
    ap.add_argument("--prep-scale", type=int, default=1)
    ap.add_argument("--thinking", default="high")
    ap.add_argument("--jobs", type=int, default=1)
    ap.add_argument("--anchor-dir", help="approved Banana anchor per figure (<type>_south_west.png), strongest reference")
    ap.add_argument("--sheet-dir", help="per-figure 6-view reference sheets (<type>_sheet.png)")
    ap.add_argument("--ref-dir", help="same-basename reference PNGs (e.g. GUI icons for items)")
    ap.add_argument("--item-anchor-dir", help="count-1 banana item sprites as master reference for pile images (<item>_c<N>.png)")
    args = ap.parse_args()
    os.makedirs(args.outdir, exist_ok=True)
    token = get_token()
    from concurrent.futures import ThreadPoolExecutor, as_completed

    def job(src):
        out = os.path.join(args.outdir, os.path.basename(src))
        if os.path.exists(out) and not args.force:
            return ("SKIP", src, out, "")
        refs = []
        prompt = args.prompt
        if args.anchor_dir:
            ap = os.path.join(args.anchor_dir, figure_type_of(src) + "_south_west.png")
            if not os.path.exists(ap):
                ap = os.path.join(args.anchor_dir, figure_type_of(src) + "_south_east.png")
            if os.path.exists(ap):
                refs.append(ap)
            desc = None
            for _d in DIRS_LF:
                if src.endswith("_" + _d + ".png"):
                    desc = VIEW_DESCRIPTIONS.get(_d)
                    break
            if desc:
                prompt += f" Desired view: {desc}."
        if args.sheet_dir:
            sh = os.path.join(args.sheet_dir, figure_type_of(src) + "_sheet.png")
            if os.path.exists(sh):
                refs.append(sh)
        if args.ref_dir:
            rp = os.path.join(args.ref_dir, os.path.basename(src))
            if os.path.exists(rp):
                refs.append(rp)
        if args.item_anchor_dir:
            base_name = os.path.basename(src)
            stem = base_name.rsplit("_c", 1)[0] + ".png" if "_c" in base_name else base_name
            rp = os.path.join(args.item_anchor_dir, stem)
            if os.path.exists(rp):
                refs.append(rp)
        try:
            pid = upscale(src, out, prompt, token, args.prep_scale, args.thinking, refs)
            return ("OK", src, out, pid or "")
        except Exception as e:
            return ("FAIL", src, out, str(e))

    ok = skip = fail = 0
    with ThreadPoolExecutor(max_workers=max(1, args.jobs)) as ex:
        for fut in as_completed([ex.submit(job, s) for s in args.inputs]):
            status, src, out, info = fut.result()
            print(f"{status} {src} -> {out} {info}", flush=True)
            ok += status == "OK"; skip += status == "SKIP"; fail += status == "FAIL"
    print(f"BANANA_DONE ok={ok} skip={skip} fail={fail}")


if __name__ == "__main__":
    main()
