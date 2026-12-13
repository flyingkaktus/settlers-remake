# Workflow Hunyuan3D – Sprite → GLB (Vergleichs-Engine zu TRELLIS.2)

Ergebnis (3 Gebäude: `barrack`, `harbor`, `lookout_tower`; je Default- und
Banana-Input): Hunyuan baut alle drei **volumetrisch korrekt** – inkl. eines
echten Lookout-Turms, den TRELLIS.2 in 15+ Versuchen nur als Flachrelief-Platte
liest. Mit Delight-Stufe sind Helligkeit/Textur auf TRELLIS-Niveau.
Artefakte: `output/workflow-v2/banana-test/` (GLBs, Montagen, Skripte),
Viewer: `banana-test/viewer.html` via `python3 -m http.server 8777`
(im Verzeichnis `banana-test/`, three.js lokal unter `vendor/`).

## Voraussetzungen / Setup (einmalig)

ComfyUI-Instanz auf Port **8191** (zweite Instanz, Custom Nodes erlaubt;
die TRELLIS-Instanz auf 8190 nicht anfassen außer `/free`):

```bash
/home/pluto/Applications/ComfyUI/.venv/bin/python main.py \
  --listen 127.0.0.1 --port 8191 --offline   # aus ComfyUI-Verzeichnis starten
```

1. **Wrapper klonen**: `ComfyUI-Hunyuan3DWrapper` (kijai) nach
   `ComfyUI/custom_nodes/`. Deps in die ComfyUI-venv installieren:
   `trimesh xatlas pygltflib pymeshlab` (uv pip).
2. **DiT-Gewicht** (4,9 GB) nach `models/diffusion_models/hy3dgen/`:
   `hunyuan3d-dit-v2-0-fp16.safetensors` von
   `Kijai/Hunyuan3D-2_safetensors` (Paint-/Delight-Modelle lädt der Wrapper
   beim ersten Lauf selbst von HF).
3. **Conditioner-Key-Remap (Pflicht-Patch)** in
   `ComfyUI-Hunyuan3DWrapper/hy3dgen/shapegen/pipelines.py`: Der aktuelle
   Wrapper instantiiert den Conditioner als HF-Dinov2Model (q_proj-Namen),
   der v2.0-Checkpoint enthält timm-Namen. Im Block
   `if 'conditioner' in new_sd:` die Keys remappen:
   `attention.attention.query→q_proj`, `key→k_proj`, `value→v_proj`,
   `attention.output.dense→o_proj`, `mlp.weights_in→` in `gate_proj`+`up_proj`
   splitten (ersten/zweiten Half), `mlp.weights_out→down_proj`.
   (Patch ist lokal angewendet; bei Wrapper-Update prüfen.)
4. **`custom_rasterizer` bauen** (für Multiview-Paint/Renders):
   pip-CUDA-Toolkit ist inkonsistent (nvcc 13.5 im `nvidia-cuda-nvcc`-Wheel
   vs. cccl-Header 13.3.5). Schritte:
   - `uv pip install ninja pybind11 nvidia-cuda-nvcc nvidia-cuda-cccl`
   - Versions-`#error` in `…/nvidia/cu13/include/cccl/cuda/std/__cccl/cuda_toolkit.h`
     auskommentieren (Zeile mit `error "CUDA compiler and CUDA toolkit headers
     are incompatible…"` → Kommentar).
   - Symlink `lib/libcudart.so → libcudart.so.13` in `nvidia/cu13/lib/` anlegen.
   - `CUDA_HOME=…/site-packages/nvidia/cu13 uv pip install --no-build-isolation
     …/hy3dgen/texgen/custom_rasterizer` (Import danach testen:
     `import custom_rasterizer`).

## VRAM-Hinweis (wichtig)

Vor Hunyuan-Läufen **beide** Instanzen leeren – der leere-POST `/free` ohne
Body entlädt nichts. Korrekt:

```bash
curl -X POST -H 'Content-Type: application/json' \
  -d '{"unload_models":true,"free_memory":true}' http://127.0.0.1:8191/free
# (4451 MB allein für die geleerte 8191-Instanz; 8190-TRELLIS-Cache ebenso)
```

## Generierung (pro Gebäude)

Eingang: Sprite (Default: `sprites_buildings/`, Banana:
`graphics-upscaled/`) per NN auf längste Kante ≥512 skalieren, zentriert auf
weißes 768×768-Canvas → `ComfyUI/input/hunyuan_<name>.png`.

Laufender Graph: **`banana-test/hunyuan_submit_v2.py <name>`**
(LoadImage → Hy3DModelLoader → Hy3DGenerateMesh (steps 50, guidance 5.5,
seed 123) → Hy3DVAEDecode (octree 384, num_chunks 32000, mc) →
Hy3DPostprocessMesh (≤50k) → Hy3DMeshUVWrap → Hy3DRenderMultiView (1024/2048,
Standard-Kamera-Config) → **Delight** (Hy3DDelightImage, Euler-A-Scheduler)
als Paint-Referenz → Hy3DSampleMultiView (paint v2-0, 25 Steps) →
Hy3DBakeFromMultiview → **Hy3DMeshVerticeInpaintTexture** →
**CV2InpaintTexture** (telea, Radius 3) → Hy3DApplyTexture →
Hy3DExportMesh (glb)). Output: `output/3D/hunyuan_<name>_NNNNN_.glb`;
das Skript kopiert nach `banana-test/hunyuan_<name>.glb`.

Fallen:
- **Namens-Kollision**: Skript schreibt immer `hunyuan_<name>.glb`.
  Banana-Läufe danach per `mv` in `hunyuan_banana_<name>.glb` umbenennen;
  Default-Originale bleiben als `…_00001_.glb` in `ComfyUI/output/3D/`.
- **Blender löst relative Pfade gegen `/app/blender`** auf → in allen
  Blender-Aufrufen **absolute** Skript- und Zielpfade verwenden.

## Nachbearbeitung

```bash
# Footprint auf 2 normalisieren (uniform skalieren, Boden z=0, zentrieren):
blender -b --factory-startup -noaudio --python normalize_glb.py -- in.glb out.glb
# Lookout: Höh/Footprint-Verhältnis 2.09 -> 1.4 destretchen (Z um Ursprung):
blender -b --factory-startup -noaudio --python lookout_fix/destretch.py -- \
  hunyuan_lookout_tower.glb 0.670 hunyuan_lookout_d14.glb   # Banana: 0.676
```

Renders: `blender_process.py render <glb> <outdir> <prefix>` (Iso + Eye-Level)
und `banana-test/render_top.py <glb> <out.png>` (Draufsicht, Ortho).

## Warum Delight + Inpaint Pflicht sind

- **Ohne Delight**: Die Paint-Pipeline übernimmt die Sprite-Schattierung ins
  Albedo → Textur 20–35 % dunkler als TRELLIS (gemessen, besonders Blau:
  Harbor B 43 vs. 59–83). Mit Delight: Helligkeitsparität
  (Barrack 133/97/66 vs. TRELLIS 113/94/79).
- **Ohne Inpaint-Stages**: ~80 % der Texel schwarz (Bake-Löcher an
  Rückseiten/Unterseiten) → sichtbare dunkle Flecke. Mit Vertice+CV2-Inpaint
  im Graphen: 95–99 % Texel genutzt. (Notfall-Fix alternativ per
  cv2.inpaint auf der extrahierten Textur, `reembed_texture.py`.)

## Befunde (3 Gebäude × Default/Banana)

| Gebäude | TRELLIS (Default/Banana) | Hunyuan3D |
|---|---|---|
| barrack | gut (Banana-V2 sauberer) | gut, gleichauf |
| harbor | Default verzerrt (Turm), Banana gut, aber Bodenplatte | zweiteilig korrekt (Anbau+Turm) |
| lookout_tower | **Flachrelief-Platte in allen Varianten** (15+ Versuche: Seeds, Padding, Shear, Rotation, Shading, Geo-1024, „Lokales 3D“, Manual-Render-Input) | **echter Turm ohne Streckung** (Verhältnis 2,09 → destretched 1,4) |

Vertikal-Streckung des Inputs (1,3×) zwingt auch TRELLIS zu einem Turm
(Verhältnis 4,65), wurde aber verworfen; Hunyuan braucht sie nicht.

## Dateien

- `banana-test/hunyuan_submit_v2.py` – produktiver Graph (Delight+Paint+Inpaint)
- `banana-test/hunyuan_geo_submit.py` – Geometrie-only-Variante (ohne Rasterizer)
- `banana-test/normalize_glb.py`, `lookout_fix/destretch.py`, `lookout_fix/bbox_measure.py`
- `banana-test/texture_*.py` – verworfene Platzhalter-Texturierungen (Box-/Kamera-Projektion, Atlas)
- `banana-test/hunyuan_*.glb` – finale Modelle (Default, Banana, Lookout-d14)
- `banana-test/paintv2_final_compare.png`, `paintv2_top_compare.png` – Vergleiche
- `banana-test/viewer.html` (+ `vendor/` three.js lokal) – Live-3D-Vergleich aller Engines
