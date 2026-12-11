#!/usr/bin/env python3
"""Local review UI: original sprite vs. best GLB render per asset, with ratings.

Start:  python3 sprite3d-pipeline/review_ui.py [port]
Open:   http://127.0.0.1:8765
Answers are saved live to sprite3d-pipeline/review_answers.json.
When done, tell the agent "auslesen" and it will summarize the marked rework items.
Asset sources:
  buildings: output/roman/sprites_buildings + models roman_building_*.glb
  figures:   output/roman/sprites_figures   + models roman_figure_*.glb
  items:     output/roman/sprites_items     + models roman_item_*.glb
  trees:     output/roman/sprites_nature    + models nature_tree_*.glb
  amazon:    exported-assets/amazon-lumberjack-final.png + output/final/amazon_lumberjack_3d.glb
GLB renders: output/qa/review_renders/<model>_overview.png / _front.png
             (generate with blender + render_overview.py)
"""
import glob, json, os, sys, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, unquote

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PIPE = os.path.dirname(os.path.abspath(__file__))
ANSWERS = os.path.join(PIPE, "review_answers.json")
LOCK = threading.Lock()

CATEGORIES = [
    ("buildings", "Gebäude", "output/roman/sprites_buildings", "roman_building_*.glb"),
    ("figures", "Figuren", "output/roman/sprites_figures", "roman_figure_*.glb"),
    ("items", "Items", "output/roman/sprites_items", "roman_item_*.glb"),
    ("trees", "Bäume", "output/roman/sprites_nature", "nature_tree_*.glb"),
]

def collect_assets():
    assets = []
    for cat, label, sprite_dir, pattern in CATEGORIES:
        for glb in sorted(glob.glob(os.path.join(ROOT, "sprite3d-pipeline/output/roman/models", pattern))):
            base = os.path.splitext(os.path.basename(glb))[0]
            sprite = os.path.join(ROOT, "sprite3d-pipeline", sprite_dir, base + ".png")
            assets.append({
                "id": base, "name": base, "category": cat, "categoryLabel": label,
                "sprite": rel(sprite) if os.path.exists(sprite) else None,
                "glb": rel(glb),
                "overview": rel(os.path.join(ROOT, "sprite3d-pipeline/output/qa/review_renders", base + "_overview.png")),
                "front": rel(os.path.join(ROOT, "sprite3d-pipeline/output/qa/review_renders", base + "_front.png")),
            })
    assets.append({
        "id": "amazon_lumberjack", "name": "amazon_lumberjack (Testgebäude)", "category": "amazon",
        "categoryLabel": "Amazon",
        "sprite": "exported-assets/amazon-lumberjack-final.png",
        "glb": "sprite3d-pipeline/output/final/amazon_lumberjack_3d.glb",
        "overview": "sprite3d-pipeline/output/qa/review_renders/amazon_lumberjack_3d_overview.png",
        "front": "sprite3d-pipeline/output/qa/review_renders/amazon_lumberjack_3d_front.png",
    })
    return assets

def rel(path):
    return os.path.relpath(path, ROOT).replace(os.sep, "/")

def load_answers():
    if os.path.exists(ANSWERS):
        try: return json.load(open(ANSWERS))
        except Exception: return {}
    return {}

def save_answers(data):
    with LOCK:
        tmp = ANSWERS + ".tmp"
        json.dump(data, open(tmp, "w"), indent=1, ensure_ascii=False)
        os.replace(tmp, ANSWERS)

PAGE = r"""<!DOCTYPE html>
<html lang="de"><head><meta charset="utf-8">
<title>GLB Review – Sprite vs. Modell</title>
<style>
body{font-family:system-ui,sans-serif;background:#1c1e22;color:#eee;margin:0;padding:12px}
header{position:sticky;top:0;background:#1c1e22;padding:8px 0;z-index:5;border-bottom:1px solid #444}
h1{font-size:18px;margin:4px 0} .bar{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
button,.chip{background:#333;color:#eee;border:1px solid #555;border-radius:14px;padding:4px 10px;cursor:pointer}
button.active{background:#7a5b12;border-color:#d9a400}
#grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(340px,1fr));gap:12px;margin-top:12px}
.card{background:#26282e;border-radius:10px;padding:10px;border:1px solid #3a3d45}
.card.rework{border-color:#c33}.card.ok{border-color:#393}
.card h3{margin:2px 0 6px;font-size:14px}
.imgs{display:flex;gap:6px}
.imgs figure{margin:0;flex:1;text-align:center}
.imgs img{width:100%;height:150px;object-fit:contain;background:repeating-conic-gradient(#3a3a3a 0% 25%, #2c2c2c 0% 50%) 0 0/16px 16px;border-radius:6px}
.imgs figcaption{font-size:11px;color:#aaa;margin-top:2px}
select,textarea{width:100%;margin-top:6px;background:#191b1f;color:#eee;border:1px solid #555;border-radius:6px;padding:5px}
textarea{height:44px;resize:vertical}
.aspects{display:none;gap:4px;flex-wrap:wrap;margin-top:6px}
.aspects label{background:#333;border:1px solid #555;border-radius:12px;padding:2px 8px;font-size:12px;cursor:pointer}
.chip{font-size:11px;padding:1px 7px}
input[type=search]{background:#191b1f;color:#eee;border:1px solid #555;border-radius:14px;padding:5px 10px}
</style></head><body>
<header><h1>Sprite vs. GLB – was braucht Nacharbeit?</h1>
<div class="bar" id="filters"></div>
<div class="bar" style="margin-top:6px">
<input type="search" id="search" placeholder="Suchen…">
<span id="progress"></span><span id="saveState" style="color:#8d8">gespeichert</span>
</div></header>
<div id="grid"></div>
<script>
const ASPECTS=["Form","Textur","Farbe","Größe","Position","Sonstiges"];
let assets=[], answers={}, filter="alle";
async function load(){
  assets=await (await fetch("/api/assets")).json();
  answers=await (await fetch("/api/answers")).json();
  renderFilters(); render();
}
function renderFilters(){
  const cats=[["alle","Alle"],["buildings","Gebäude"],["figures","Figuren"],["items","Items"],["trees","Bäume"],["amazon","Amazon"],["rework","Nur Nacharbeit"],["unrated","Nur unbewertet"]];
  const el=document.getElementById("filters");
  el.innerHTML=cats.map(([k,l])=>`<button class="${filter===k?'active':''}" onclick="setFilter('${k}')">${l}</button>`).join("");
}
function setFilter(f){filter=f;renderFilters();render();}
document.getElementById("search").addEventListener("input",render);
function shown(a){
  const q=(document.getElementById("search").value||"").toLowerCase();
  if(q && !a.name.toLowerCase().includes(q)) return false;
  if(filter==="alle") return true;
  if(filter==="rework") return answers[a.id] && answers[a.id].status==="rework";
  if(filter==="unrated") return !answers[a.id] || !answers[a.id].status;
  return a.category===filter;
}
function render(){
  const g=document.getElementById("grid"); g.innerHTML="";
  let rated=0, rework=0;
  for(const a of assets){ if(answers[a.id]&&answers[a.id].status){rated++; if(answers[a.id].status==="rework")rework++;} }
  document.getElementById("progress").textContent=`${rated}/${assets.length} bewertet · ${rework}× Nacharbeit`;
  for(const a of assets){
    if(!shown(a)) continue;
    const ans=answers[a.id]||{status:"",aspects:[],note:""};
    const card=document.createElement("div"); card.className="card "+(ans.status||"");
    card.innerHTML=`<h3>${a.name} <span class="chip">${a.categoryLabel}</span></h3>
    <div class="imgs">
      <figure><img loading="lazy" src="/files/${encodeURI(a.sprite||"")}" alt="Sprite"><figcaption>Original-Sprite</figcaption></figure>
      <figure><img loading="lazy" src="/files/${encodeURI(a.overview||"")}" alt="GLB Übersicht"><figcaption>GLB Übersicht</figcaption></figure>
      <figure><img loading="lazy" src="/files/${encodeURI(a.front||"")}" alt="GLB Front"><figcaption>GLB Front</figcaption></figure>
    </div>
    <select onchange="setAns('${a.id}','status',this.value)">
      <option value="">Nicht bewertet</option>
      <option value="ok" ${ans.status==="ok"?"selected":""}>OK – keine Nacharbeit</option>
      <option value="rework" ${ans.status==="rework"?"selected":""}>Nacharbeit nötig</option>
    </select>
    <div class="aspects" style="display:${ans.status==="rework"?"flex":"none"}">
      ${ASPECTS.map(x=>`<label><input type="checkbox" ${ans.aspects.includes(x)?"checked":""} onchange="toggleAspect('${a.id}','${x}',this.checked)"> ${x}</label>`).join("")}
    </div>
    <textarea placeholder="Notiz (optional)…" oninput="setAns('${a.id}','note',this.value)">${ans.note||""}</textarea>`;
    g.appendChild(card);
  }
}
let saveTimer=null;
function setAns(id,field,value){
  answers[id]=answers[id]||{status:"",aspects:[],note:""};
  answers[id][field]=value;
  document.getElementById("saveState").textContent="speichert…";
  clearTimeout(saveTimer);
  saveTimer=setTimeout(async()=>{
    await fetch("/api/answers",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({id,entry:answers[id]})});
    document.getElementById("saveState").textContent="gespeichert ✓";
    if(field==="status") render();
  },350);
}
function toggleAspect(id,aspect,on){
  answers[id]=answers[id]||{status:"rework",aspects:[],note:""};
  const s=new Set(answers[id].aspects||[]);
  on?s.add(aspect):s.delete(aspect);
  answers[id].aspects=[...s]; answers[id].status="rework";
  setAns(id,"aspects",answers[id].aspects);
}
load();
</script></body></html>"""

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send_json(self, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        u = urlparse(self.path)
        if u.path == "/":
            body = PAGE.encode()
            self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        elif u.path == "/api/assets":
            self.send_json(collect_assets())
        elif u.path == "/api/answers":
            self.send_json(load_answers())
        elif u.path.startswith("/files/"):
            rel = unquote(u.path[len("/files/"):])
            full = os.path.normpath(os.path.join(ROOT, rel))
            if not full.startswith(os.path.abspath(ROOT)) or not os.path.isfile(full):
                self.send_response(404); self.end_headers(); return
            ext = os.path.splitext(full)[1].lower()
            ctype = {".png": "image/png", ".glb": "model/gltf-binary", ".json": "application/json"}.get(ext, "application/octet-stream")
            data = open(full, "rb").read()
            self.send_response(200); self.send_header("Content-Type", ctype)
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
        elif isinstance(payload, dict):
            data.update(payload)
        save_answers(data)
        self.send_json({"ok": True, "count": len(data)})

if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    print(f"Review-UI: http://127.0.0.1:{port}  (Antworten -> {ANSWERS})")
    ThreadingHTTPServer.allow_reuse_address = True
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
