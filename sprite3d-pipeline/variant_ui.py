#!/usr/bin/env python3
"""Variant comparison UI for Banana figure upscales.

Shows per figure type the 6 directions for each available method:
  original  - exported game sprites (sprites_figures_dirs)
  blatt     - reference-sheet method (sprites_banana_sheet_test / sprites_banana_all)
  anker     - anchor-only method (sprites_banana_anchor_test, SW = sheet_test)
  hybrid    - anchor + sheet (sprites_banana_hybrid_test, SW = sheet_test)
Vote your favourite method per figure; saved to variant_answers.json.
Start: python3 sprite3d-pipeline/variant_ui.py [port]  -> http://127.0.0.1:8766
"""
import json, os, sys, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, unquote

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PIPE = os.path.dirname(os.path.abspath(__file__))
ANSWERS = os.path.join(PIPE, "variant_answers.json")
LOCK = threading.Lock()
DIRS = ["south_west", "west", "north_west", "north_east", "east", "south_east"]
METHODS = [
    ("original", "Original"),
    ("blatt", "Blatt-only"),
    ("anker", "Anker-only"),
    ("hybrid", "Hybrid"),
]
SOURCES = {
    "original": ["sprite3d-pipeline/output/roman/sprites_figures_dirs"],
    "blatt": ["sprite3d-pipeline/output/roman/sprites_banana_sheet_test",
              "sprite3d-pipeline/output/roman/sprites_banana_all"],
    "anker": ["sprite3d-pipeline/output/roman/sprites_banana_anchor_test",
              "sprite3d-pipeline/output/roman/sprites_banana_sheet_test"],
    "hybrid": ["sprite3d-pipeline/output/roman/sprites_banana_hybrid_test",
               "sprite3d-pipeline/output/roman/sprites_banana_sheet_test"],
}


def rel(path):
    return os.path.relpath(path, ROOT).replace(os.sep, "/")


def find(method, fig, d):
    name = f"{fig}_{d}.png"
    # anker/hybrid SW comes from sheet_test (listed second; anchor dirs do not contain SW)
    for base in SOURCES[method]:
        p = os.path.join(ROOT, base, name)
        if os.path.exists(p):
            if method in ("anker", "hybrid") and d == "south_west" and "sheet_test" not in base:
                continue
            return rel(p)
    return None


def collect():
    types = set()
    for base in SOURCES["blatt"] + SOURCES["original"]:
        d = os.path.join(ROOT, base)
        if os.path.isdir(d):
            for f in os.listdir(d):
                if f.endswith(".png"):
                    for dirn in sorted(DIRS, key=len, reverse=True):
                        if f.endswith("_" + dirn + ".png"):
                            types.add(f[: -(len(dirn) + 5)])
                            break
    out = []
    for fig in sorted(types):
        rows = {}
        for m, _label in METHODS:
            rows[m] = [find(m, fig, d) for d in DIRS]
        if any(rows["blatt"]):
            out.append({"id": fig, "rows": rows})
    return out


def load_answers():
    if os.path.exists(ANSWERS):
        try:
            return json.load(open(ANSWERS))
        except Exception:
            return {}
    return {}


def save_answers(data):
    with LOCK:
        tmp = ANSWERS + ".tmp"
        json.dump(data, open(tmp, "w"), indent=1, ensure_ascii=False)
        os.replace(tmp, ANSWERS)


PAGE = r"""<!DOCTYPE html>
<html lang="de"><head><meta charset="utf-8">
<title>Banana-Varianten Vergleich</title>
<style>
body{font-family:system-ui,sans-serif;background:#1c1e22;color:#eee;margin:0;padding:12px}
header{position:sticky;top:0;background:#1c1e22;padding:8px 0;z-index:5;border-bottom:1px solid #444}
h1{font-size:18px;margin:4px 0} h3{margin:4px 0}
.card{background:#26282e;border-radius:10px;padding:10px;border:1px solid #3a3d45;margin-top:12px}
.card.fav{border-color:#d9a400}
.row{display:flex;gap:6px;align-items:center;margin-top:6px}
.row .lbl{width:96px;flex:none;font-size:12px;color:#bbb}
.row figure{margin:0;flex:1;text-align:center}
.row img{width:100%;height:120px;object-fit:contain;background:repeating-conic-gradient(#3a3a3a 0% 25%, #2c2c2c 0% 50%) 0 0/16px 16px;border-radius:6px}
.row.loser{opacity:.45}
button{background:#333;color:#eee;border:1px solid #555;border-radius:14px;padding:4px 12px;cursor:pointer}
button.active{background:#7a5b12;border-color:#d9a400}
.vote{width:150px;flex:none;text-align:center}
</style></head><body>
<header><h1>Banana-Varianten: welche Methode gefällt dir am besten?</h1>
<div>Zeilen = Methode, Spalten = Richtung (SW, W, NW, NO, O, SO). Stimme pro Figur ab, dann dem Agenten Bescheid geben.</div>
<div style="margin-top:6px"><span id="prog"></span> <span id="saveState" style="color:#8d8">gespeichert</span></div>
</header>
<div id="grid"></div>
<script>
const METHODS=[["original","Original"],["blatt","Blatt-only"],["anker","Anker-only"],["hybrid","Hybrid"]];
const DIRS=["SW","W","NW","NO","O","SO"];
let figs=[], ans={};
async function load(){
  figs=await (await fetch("/api/assets")).json();
  ans=await (await fetch("/api/answers")).json();
  render();
}
function render(){
  const g=document.getElementById("grid"); g.innerHTML="";
  let done=0;
  for(const f of figs){ if(ans[f.id]) done++; }
  document.getElementById("prog").textContent=`${done}/${figs.length} Figuren abgestimmt`;
  for(const f of figs){
    const card=document.createElement("div"); card.className="card"+(ans[f.id]?" fav":"");
    let html=`<h3>${f.id}</h3>`;
    for(const [m,label] of METHODS){
      const imgs=f.rows[m];
      if(m!=="original" && !imgs.some(Boolean)) continue;
      const isFav = ans[f.id]===m;
      html+=`<div class="row ${ans[f.id]&&!isFav&&m!=="original"?"loser":""}">`;
      html+=`<div class="lbl">${label}</div>`;
      for(let i=0;i<6;i++){
        html+=`<figure>${imgs[i]?`<img loading="lazy" src="/files/${encodeURIComponent(imgs[i])}" alt="${DIRS[i]}">`:`<div style="height:120px;display:flex;align-items:center;justify-content:center;color:#666">–</div>`}<figcaption style="font-size:11px;color:#aaa">${DIRS[i]}</figcaption></figure>`;
      }
      html+= m==="original" ? `<div class="vote"></div>` : `<div class="vote"><button class="${isFav?"active":""}" onclick="vote('${f.id}','${m}')">${isFav?"★ Favorit":"Als Favorit wählen"}</button></div>`;
      html+=`</div>`;
    }
    card.innerHTML=html;
    g.appendChild(card);
  }
}
async function vote(id,m){
  ans[id]=m;
  document.getElementById("saveState").textContent="speichert…";
  await fetch("/api/answers",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({id,entry:m})});
  document.getElementById("saveState").textContent="gespeichert ✓";
  render();
  window.scrollTo({top:0});
}
load();
</script></body></html>"""


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def send_json(self, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        u = urlparse(self.path)
        if u.path == "/":
            body = PAGE.encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        elif u.path == "/api/assets":
            self.send_json(collect())
        elif u.path == "/api/answers":
            self.send_json(load_answers())
        elif u.path.startswith("/files/"):
            relp = unquote(u.path[len("/files/"):])
            full = os.path.normpath(os.path.join(ROOT, relp))
            if not full.startswith(os.path.abspath(ROOT)) or not os.path.isfile(full):
                self.send_response(404); self.end_headers(); return
            data = open(full, "rb").read()
            self.send_response(200); self.send_header("Content-Type", "image/png")
            self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
        else:
            self.send_response(404); self.end_headers()

    def do_POST(self):
        u = urlparse(self.path)
        if u.path != "/api/answers":
            self.send_response(404); self.end_headers(); return
        length = int(self.headers.get("Content-Length", 0))
        payload = json.loads(self.rfile.read(length) or b"{}")
        data = load_answers()
        if "id" in payload and "entry" in payload:
            data[payload["id"]] = payload["entry"]
        save_answers(data)
        self.send_json({"ok": True, "count": len(data)})


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8766
    print(f"Varianten-UI: http://127.0.0.1:{port}  (Antworten -> {ANSWERS})")
    ThreadingHTTPServer.allow_reuse_address = True
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
