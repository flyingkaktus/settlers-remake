#!/usr/bin/env python3
"""Local TRELLIS.2 image->3D via ComfyUI API.

Converts the saved UI workflow 'TRELLIS.2 - Mesh bereinigen.json' (512 geometry,
RemeshMesh narrow-band DC: resolution=256, sign_mode=solid{fill=20,qef=False},
then Decimate 60000, Unwrap 1024, BakeTextureFromVoxel 1024) into an API prompt,
uploads the input image, queues it, polls, and copies the GLB output.

Usage: python3 run_trellis.py <input.png> <out_dir> [seed]
Env: COMFY_URL (default http://127.0.0.1:8190)
"""
import copy, hashlib, json, os, shutil, sys, time, urllib.request, uuid

COMFY = os.environ.get("COMFY_URL", "http://127.0.0.1:8190")
WORKFLOW = "/home/pluto/Applications/ComfyUI/user/default/workflows/TRELLIS.2 - Mesh bereinigen.json"

# widgets per node-id taken verbatim from the saved workflow (order = schema input order)
def build_prompt(image_name, seed, save_prefix="amazon_lumberjack_512"):
    wf = json.load(open(WORKFLOW))
    links = {l[0]: l for l in wf["links"]}  # id -> [id, src, src_slot, dst, dst_slot, type]
    obj = json.load(urllib.request.urlopen(COMFY + "/object_info"))
    prompt = {}
    for n in wf["nodes"]:
        nid, typ, wv = str(n["id"]), n["type"], list(n.get("widgets_values") or [])
        inputs = {}
        # linked inputs by name, in schema order
        schema_in = obj[typ]["input"]
        linked = {}
        for inp in n.get("inputs", []):
            if inp.get("link") is not None:
                l = links[inp["link"]]
                linked[inp["name"]] = [str(l[1]), l[2]]
        wi = 0
        if typ == "KSampler" and len(wv) > 1 and wv[1] in ("fixed", "randomize", "increment", "decrement"):
            wv = [wv[0]] + wv[2:]  # drop control_after_generate (not a schema input)
        def next_widget():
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
                if isinstance(t, list):  # combo/dropdown widget
                    inputs[name] = next_widget()
                elif t in ("INT", "FLOAT", "BOOLEAN", "STRING", "COLOR", "COMBO", "LOAD_3D"):
                    inputs[name] = next_widget()
                elif t == "COMFY_DYNAMICCOMBO_V3":
                    # API format is flat: sign_mode="solid", fill=20, qef=false at top level
                    key = next_widget()
                    inputs[name] = key
                    for opt in spec[1].get("options", []):
                        if isinstance(opt, dict) and opt.get("key") == key:
                            for sub in opt.get("inputs", {}).get("required", {}):
                                inputs[f"{name}.{sub}"] = next_widget()
                # pure connection inputs without link stay unset (defaults)
        if typ == "LoadImage":
            inputs["image"] = image_name
        if typ == "KSampler":
            inputs["seed"] = seed
        if typ == "Save3DAdvanced":
            inputs["filename_prefix"] = "3d/TRELLIS2/" + save_prefix
            inputs["viewport_state"] = ""
        prompt[nid] = {"class_type": typ, "inputs": inputs}
    return prompt

def upload(path):
    import http.client, mimetypes
    from urllib.parse import urlparse
    u = urlparse(COMFY)
    boundary = "----fp" + uuid.uuid4().hex
    data = open(path, "rb").read()
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"image\"; filename=\"{os.path.basename(path)}\"\r\n"
            f"Content-Type: image/png\r\n\r\n").encode() + data + f"\r\n--{boundary}--\r\n".encode()
    req = urllib.request.Request(COMFY + "/upload/image", data=body,
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
    return json.load(urllib.request.urlopen(req))["name"]

def main():
    inp, outdir = sys.argv[1], sys.argv[2]
    seed = int(sys.argv[3]) if len(sys.argv) > 3 else 43
    os.makedirs(outdir, exist_ok=True)
    name = upload(inp)
    prompt = build_prompt(name, seed)
    meta = {"comfy_url": COMFY, "workflow": WORKFLOW, "seed": seed,
            "input_image": name, "input_sha256": hashlib.sha256(open(inp, "rb").read()).hexdigest(),
            "remesh": {"resolution": 256, "sign_mode": "solid", "fill": 20.0, "qef": False,
                       "band": 1.0, "project_back": 0.0, "fix_poles": True, "smooth_iters": 3,
                       "drop_small_components": 0.01},
            "geometry_stage": "512 (ImageCropToMask 512x512, workflow default)"}
    json.dump(meta, open(os.path.join(outdir, "trellis_meta.json"), "w"), indent=1)
    json.dump(prompt, open(os.path.join(outdir, "trellis_api_prompt.json"), "w"), indent=1)
    req = urllib.request.Request(COMFY + "/prompt",
        data=json.dumps({"prompt": prompt, "client_id": uuid.uuid4().hex}).encode(),
        headers={"Content-Type": "application/json"})
    pid = json.load(urllib.request.urlopen(req))["prompt_id"]
    print("queued", pid, flush=True)
    meta["prompt_id"] = pid
    json.dump(meta, open(os.path.join(outdir, "trellis_meta.json"), "w"), indent=1)
    while True:
        time.sleep(10)
        hist = json.load(urllib.request.urlopen(COMFY + f"/history/{pid}"))
        if pid in hist:
            h = hist[pid]
            status = h.get("status", {})
            print("status:", status.get("status_str"), flush=True)
            if status.get("status_str") == "error":
                json.dump(h, open(os.path.join(outdir, "trellis_history.json"), "w"), indent=1)
                for m in status.get("messages", []):
                    if m[0] == "execution_error":
                        print(json.dumps(m[1], indent=1)[:3000]); break
                sys.exit("TRELLIS failed")
            if status.get("status_str") == "success":
                json.dump(h, open(os.path.join(outdir, "trellis_history.json"), "w"), indent=1)
                break
    # find GLB produced
    found = None
    cands = []
    for root, _, files in os.walk("/home/pluto/Applications/ComfyUI/output/3d/TRELLIS2"):
        for f in files:
            if f.endswith(".glb") and "amazon_lumberjack_512" in f:
                cands.append(os.path.join(root, f))
    if cands:
        found = max(cands, key=os.path.getmtime)
    if not found:
        sys.exit("no GLB in output/3d/TRELLIS2/amazon_lumberjack_512")
    dst = os.path.join(outdir, "amazon_lumberjack_trellis512_remesh256.glb")
    shutil.copy2(found, dst)
    meta["glb_source"] = found; meta["glb_dst"] = dst
    meta["glb_sha256"] = hashlib.sha256(open(dst, "rb").read()).hexdigest()
    meta["glb_bytes"] = os.path.getsize(dst)
    json.dump(meta, open(os.path.join(outdir, "trellis_meta.json"), "w"), indent=1)
    print("GLB_DONE", dst, meta["glb_bytes"])

if __name__ == "__main__":
    main()
