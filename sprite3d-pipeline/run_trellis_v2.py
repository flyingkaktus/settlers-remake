#!/usr/bin/env python3
"""TRELLIS.2 image->3D via ComfyUI API, parametrizable (Workflow-v2 experiment).

Generalizes run_trellis.py: choice of saved workflow, node overrides applied by
class_type (RemeshMesh resolution/sign_mode/qef, DecimateMesh target,
UnwrapMesh resolution, BakeTextureFromVoxel texture_size, ImageCropToMask size).
Writes meta json (all effective parameters), timing and VRAM samples.

Usage:
  python3 run_trellis_v2.py --workflow geo1024|cleanup512|local --input in.png \
      --outdir dir --prefix my_glb_prefix [--seed 43] \
      [--remesh-res 384 --sign-mode sdf --qef 1 --smooth-iters 1 --project-back 0.3] \
      [--decimate 150000] [--bake-size 2048] [--unwrap-size 2048] [--crop-size 512]
Env: COMFY_URL (default http://127.0.0.1:8190)
"""
import argparse, hashlib, json, os, shutil, sys, time, urllib.request, uuid

COMFY = os.environ.get("COMFY_URL", "http://127.0.0.1:8190")
WF_DIR = "/home/pluto/Applications/ComfyUI/user/default/workflows"
WORKFLOWS = {
    "cleanup512": os.path.join(WF_DIR, "TRELLIS.2 - Mesh bereinigen.json"),
    "geo1024": os.path.join(WF_DIR, "TRELLIS.2 - Geometrie 1024.json"),
    "local": os.path.join(WF_DIR, "TRELLIS.2 - Lokales 3D.json"),
}
GLB_ROOT = "/home/pluto/Applications/ComfyUI/output/3d/TRELLIS2"


def build_prompt(workflow_path, image_name, seed, save_prefix):
    """Same conversion UI-workflow -> API-prompt as run_trellis.py, parameterized."""
    wf = json.load(open(workflow_path))
    links = {l[0]: l for l in wf["links"]}
    obj = json.load(urllib.request.urlopen(COMFY + "/object_info"))
    prompt = {}
    for n in wf["nodes"]:
        nid, typ, wv = str(n["id"]), n["type"], list(n.get("widgets_values") or [])
        inputs = {}
        schema_in = obj[typ]["input"]
        linked = {}
        for inp in n.get("inputs", []):
            if inp.get("link") is not None:
                l = links[inp["link"]]
                linked[inp["name"]] = [str(l[1]), l[2]]
        wi = 0
        if typ == "KSampler" and len(wv) > 1 and wv[1] in ("fixed", "randomize", "increment", "decrement"):
            wv = [wv[0]] + wv[2:]
        def next_widget(wv=wv):
            nonlocal wi
            v = wv[wi] if wi < len(wv) else None
            wi += 1
            return v
        for group in ("required", "optional"):
            for name, spec in schema_in.get(group, {}).items():
                if name in linked:
                    inputs[name] = linked[name]
                    continue
                t = spec[0]
                if isinstance(t, list):
                    inputs[name] = next_widget()
                elif t in ("INT", "FLOAT", "BOOLEAN", "STRING", "COLOR", "COMBO", "LOAD_3D"):
                    inputs[name] = next_widget()
                elif t == "COMFY_DYNAMICCOMBO_V3":
                    key = next_widget()
                    inputs[name] = key
                    for opt in spec[1].get("options", []):
                        if isinstance(opt, dict) and opt.get("key") == key:
                            for sub in opt.get("inputs", {}).get("required", {}):
                                inputs[f"{name}.{sub}"] = next_widget()
        if typ == "LoadImage":
            inputs["image"] = image_name
        if typ == "KSampler":
            inputs["seed"] = seed
        if typ == "Save3DAdvanced":
            inputs["filename_prefix"] = "3d/TRELLIS2/" + save_prefix
            inputs["viewport_state"] = ""
        prompt[nid] = {"class_type": typ, "inputs": inputs}
    return prompt


def apply_overrides(prompt, args):
    """Set node inputs by class_type; returns human-readable list of changes."""
    changes = []

    def set_in(node, key, val, why):
        old = node["inputs"].get(key)
        if old != val:
            changes.append(f"{node['class_type']}.{key}: {old!r} -> {val!r} ({why})")
            node["inputs"][key] = val

    for nid, node in prompt.items():
        ct = node["class_type"]
        if ct == "RemeshMesh":
            if args.remesh_res: set_in(node, "resolution", args.remesh_res, "cli")
            if args.sign_mode:
                set_in(node, "sign_mode", args.sign_mode, "cli")
                # drop sub-inputs of other modes, add this mode's sub-inputs
                for k in list(node["inputs"]):
                    if k.startswith("sign_mode."):
                        del node["inputs"][k]
                        changes.append(f"RemeshMesh.{k} removed (mode switch)")
                if args.sign_mode == "sdf":
                    node["inputs"]["sign_mode.qef"] = bool(args.qef)
                    node["inputs"]["sign_mode.manifold"] = False
                elif args.sign_mode == "solid":
                    node["inputs"]["sign_mode.fill"] = 20.0
                    node["inputs"]["sign_mode.qef"] = bool(args.qef)
                elif args.sign_mode == "udf":
                    node["inputs"]["sign_mode.qef"] = bool(args.qef)
                    node["inputs"]["sign_mode.drop_inverted_components"] = False
                    node["inputs"]["sign_mode.drop_enclosed_components"] = False
                changes.append(f"RemeshMesh sign_mode={args.sign_mode} qef={bool(args.qef)}")
            if args.smooth_iters is not None: set_in(node, "smooth_iters", args.smooth_iters, "cli")
            if args.project_back is not None: set_in(node, "project_back", args.project_back, "cli")
        elif ct == "DecimateMesh" and args.decimate:
            set_in(node, "target_face_count", args.decimate, "cli")
        elif ct == "UnwrapMesh" and args.unwrap_size:
            set_in(node, "resolution", args.unwrap_size, "cli")
        elif ct == "BakeTextureFromVoxel" and args.bake_size:
            set_in(node, "texture_size", args.bake_size, "cli")
        elif ct == "ImageCropToMask" and args.crop_size:
            set_in(node, "width", args.crop_size, "cli"); set_in(node, "height", args.crop_size, "cli")
        elif ct == "Trellis2UpsampleStage" and args.upsample_res:
            set_in(node, "target_resolution", args.upsample_res, "cli")
    return changes


def upload(path):
    boundary = "----fp" + uuid.uuid4().hex
    data = open(path, "rb").read()
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"image\"; filename=\"{os.path.basename(path)}\"\r\n"
            f"Content-Type: image/png\r\n\r\n").encode() + data + f"\r\n--{boundary}--\r\n".encode()
    req = urllib.request.Request(COMFY + "/upload/image", data=body,
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
    return json.load(urllib.request.urlopen(req))["name"]


def vram_sample():
    try:
        d = json.load(urllib.request.urlopen(COMFY + "/system_stats"))
        dev = d["devices"][0]
        return {"vram_total": dev["vram_total"], "vram_free": dev["vram_free"],
                "torch_vram": dev.get("torch_vram_total")}
    except Exception as e:
        return {"error": str(e)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--workflow", choices=WORKFLOWS, required=True)
    ap.add_argument("--input", required=True)
    ap.add_argument("--outdir", required=True)
    ap.add_argument("--prefix", required=True, help="unique GLB filename prefix (no spaces)")
    ap.add_argument("--seed", type=int, default=43)
    ap.add_argument("--remesh-res", type=int)
    ap.add_argument("--sign-mode", choices=["solid", "sdf", "udf"])
    ap.add_argument("--qef", type=int, default=0)
    ap.add_argument("--smooth-iters", type=int)
    ap.add_argument("--project-back", type=float)
    ap.add_argument("--decimate", type=int)
    ap.add_argument("--bake-size", type=int)
    ap.add_argument("--unwrap-size", type=int)
    ap.add_argument("--crop-size", type=int)
    ap.add_argument("--upsample-res", type=int)
    args = ap.parse_args()

    os.makedirs(args.outdir, exist_ok=True)
    name = upload(args.input)
    prompt = build_prompt(WORKFLOWS[args.workflow], name, args.seed, args.prefix)
    changes = apply_overrides(prompt, args)
    meta = {"comfy_url": COMFY, "workflow_key": args.workflow, "workflow": WORKFLOWS[args.workflow],
            "seed": args.seed, "input_image_uploaded": name, "input_path": os.path.abspath(args.input),
            "input_sha256": hashlib.sha256(open(args.input, "rb").read()).hexdigest(),
            "overrides": changes, "args": vars(args),
            "vram_before": vram_sample(), "started_unix": time.time()}
    # effective interesting node inputs (post-override snapshot)
    meta["effective"] = {nid: {k: v for k, v in n["inputs"].items() if not isinstance(v, list)}
                         for nid, n in prompt.items()
                         if n["class_type"] in ("RemeshMesh", "DecimateMesh", "UnwrapMesh",
                                                  "BakeTextureFromVoxel", "ImageCropToMask",
                                                  "Trellis2UpsampleStage", "EmptyTrellis2LatentStructure")}
    json.dump(meta, open(os.path.join(args.outdir, "trellis_meta.json"), "w"), indent=1)
    json.dump(prompt, open(os.path.join(args.outdir, "trellis_api_prompt.json"), "w"), indent=1)
    req = urllib.request.Request(COMFY + "/prompt",
        data=json.dumps({"prompt": prompt, "client_id": uuid.uuid4().hex}).encode(),
        headers={"Content-Type": "application/json"})
    pid = json.load(urllib.request.urlopen(req))["prompt_id"]
    print("queued", pid, "overrides:", changes, flush=True)
    meta["prompt_id"] = pid
    json.dump(meta, open(os.path.join(args.outdir, "trellis_meta.json"), "w"), indent=1)
    t0 = time.time()
    peak_free = meta["vram_before"].get("vram_free", 10**18)
    while True:
        time.sleep(5)
        v = vram_sample()
        if isinstance(v.get("vram_free"), int): peak_free = min(peak_free, v["vram_free"])
        elapsed = time.time() - t0
        hist = json.load(urllib.request.urlopen(COMFY + f"/history/{pid}"))
        if pid in hist:
            h = hist[pid]
            status = h.get("status", {})
            if status.get("status_str") == "error":
                json.dump(h, open(os.path.join(args.outdir, "trellis_history.json"), "w"), indent=1)
                for m in status.get("messages", []):
                    if m[0] == "execution_error":
                        print(json.dumps(m[1], indent=1)[:3000]); break
                sys.exit("TRELLIS failed (%s)" % args.prefix)
            if status.get("status_str") == "success":
                json.dump(h, open(os.path.join(args.outdir, "trellis_history.json"), "w"), indent=1)
                break
        if int(elapsed) % 60 == 0:
            print(f"waiting {elapsed:.0f}s vram_free={v.get('vram_free')}", flush=True)
    dur = time.time() - t0
    cands = []
    for root, _, files in os.walk(GLB_ROOT):
        for f in files:
            if f.endswith(".glb") and f.startswith(args.prefix):
                cands.append(os.path.join(root, f))
    if not cands:
        sys.exit(f"no GLB with prefix {args.prefix} in {GLB_ROOT}")
    found = max(cands, key=os.path.getmtime)
    dst = os.path.join(args.outdir, args.prefix + ".glb")
    shutil.copy2(found, dst)
    meta.update({"glb_source": found, "glb_dst": dst, "duration_s": round(dur, 1),
                 "vram_peak_used_bytes": meta["vram_before"]["vram_total"] - peak_free if peak_free != 10**18 else None,
                 "vram_after": vram_sample(),
                 "glb_sha256": hashlib.sha256(open(dst, "rb").read()).hexdigest(),
                 "glb_bytes": os.path.getsize(dst)})
    json.dump(meta, open(os.path.join(args.outdir, "trellis_meta.json"), "w"), indent=1)
    print("GLB_DONE", dst, meta["glb_bytes"], "duration_s", meta["duration_s"],
          "vram_peak_used_GB", round(meta["vram_peak_used_bytes"] / 1e9, 2) if meta["vram_peak_used_bytes"] else None, flush=True)


if __name__ == "__main__":
    main()
