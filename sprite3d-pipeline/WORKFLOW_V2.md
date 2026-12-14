# Workflow V2 – Sprite → GLB mit höherer TRELLIS-/Texturqualität

Ergebnis des Experiments (3 Gebäude: `roman_building_castle`,
`roman_building_lumberjack`, `roman_building_small_livinghouse`), alle Artefakte in
`output/workflow-v2/`, **kein** bestehendes Modell in `output/roman/models/` wurde
verändert. Vergleichsrenders mit identischem Setup (`blender_process.py render`,
512×512, 5 Ansichten) in `output/workflow-v2/renders/`, Montage:
`output/workflow-v2/renders/compare_montage.png`. Zahlen: `output/workflow-v2/compare_metrics.json`.

## Empfehlung in einem Satz

**TRELLIS.2-Workflow „Mesh bereinigen“ (512) unverändert lassen (Remesh solid/256),
aber Decimate/UV/Bake auf HD stellen, Blender auf 40k Faces statt 8k, und die
gebackene Textur (Lanczos auf 1024 reduziert) statt der pixelierten 256er-Textur
verwenden.** Der Gewinn kommt fast vollständig aus Bake-Auflösung + Face-Anzahl +
Verzicht auf Pixelierung – nicht aus Remesh-Modus oder höherer TRELLIS-Geometrie.

Lauffähiger neuer Standard-Runner (End-to-End getestet, s. u.):

```bash
# alle 36 Römer-Gebäude (Ergebnis landet NICHT in output/roman/models):
python3 batch_convert_v2.py            # optional: Substring-Filter, --outdir, --faces, --tex
# Einzelgebäude: python3 batch_convert_v2.py roman_building_castle
```

## Gewonnener Workflow (Variante C-HD) – exakte Parameter

Eingang (wie bisher): Sprite per Nearest Neighbor ganzzahlig so skalieren, dass die
längste Kante ≥ 512 px ist (Faktor `ceil(512/max(w,h))`), RGBA unverändert an ComfyUI.

ComfyUI-Workflow `TRELLIS.2 - Mesh bereinigen.json`, Seed **43** (alle KSampler),
mit genau diesen Overrides (via `run_trellis_v2.py`, s. Script-Liste unten):

| Node | Alt (Baseline) | Neu (V2) |
|---|---|---|
| `RemeshMesh` | resolution 256, `sign_mode=solid`, fill 20, qef=false, band 1.0, project_back 0, fix_poles true, smooth_iters 3, drop_small 0.01 | **unverändert** |
| `DecimateMesh` | 60 000, midpoint | **150 000, midpoint** |
| `UnwrapMesh` | pec, 1024, padding 1, weld 0.0002 | **pec, 2048**, padding 1, weld 0.0002 |
| `BakeTextureFromVoxel` | 1024 (mit `reference_mesh` = dichtes Shape-Mesh) | **2048** |
| `ImageCropToMask` / Geometrie-Stufe | 512×512, pad 1.1 | unverändert (512er Shape-Latent) |
| Modell | `trellis_2_int8_convrot.safetensors`, Shape-/Texture-VAE bf16, DINOv3 ViT-L, BiRefNet | unverändert |

Blender-Postprocessing danach (`blender_process.py process` + neues `blender_finalize.py`):

1. `process <raw.glb> <workdir> 40000 2.0` – Insel-Cleanup (position-verschweißte
   Komponenten < 4 % der Hauptkomponente), Decimate auf **40 000 Faces** (statt 8 000),
   Normalisierung Footprint = 2 Tiles, Boden z=0. Exportiert u. a. `texture_orig.png`
   (die gebackene 2048er-Textur).
2. `texture_orig.png` per Lanczos auf **1024×1024** reduzieren (keine Palette, keine
   Pixelierung).
3. `blender_finalize.py <processed.glb> <texture1024.png> <final.glb>` – ersetzt nur die
   Base-Color-Textur (Interpolation Linear), trennt Metallic/Roughness-Textur ab
   (Metallic 0, Roughness 0.9), exportiert ein GLB mit genau einer Textur.
4. QA mit `qa_check.py` (s. Zahlen unten).

Ergebnisgrößen: **40 000 Faces, 1 Insel** (Holzfäller: 2, Stumpf bleibt wie in der
Baseline), **0 Boundary-Edges** (Burg: 1 nicht-manifold Kante nach Weld), **2,9–3,7 MB**
pro GLB (Baseline: 0,43–0,53 MB bei 8k Faces/256er-Pixeltextur) – also ~7× größer.

## Getestete Varianten und warum sie verloren haben

Alle Läufe: Seed 43, neue Prep/Infrastruktur in `output/workflow-v2/work/<variante>/`
(jede mit `trellis_meta.json` inkl. Prompt-ID, Dauer, VRAM-Samples und GLB-SHA256).

| Variante | Was anders war | Ergebnis |
|---|---|---|
| **A: Geometrie 1024** (`TRELLIS.2 - Geometrie 1024.json`, UpsampleStage 1024) | 1024er Shape-Latent, Decimate 150k, Bake/Unwrap 2048 bzw. 1024 | **Nicht lauffähig auf RTX 3080 (10 GB)**: 2× OOM im Shape-/Texture-VAE-Decode (`torch.OutOfMemoryError`), auch nach `POST /free` (Cache leeren) und auch mit 1024er Bake. Ausgeschlossen, solange kein ≥16-GB-GPU/offload verfügbar ist. |
| **B: 512 + Remesh sdf/QEF** | Remesh resolution 384, `sign_mode=sdf`, qef=true, manifold=false, project_back 0.3, smooth_iters 1, Rest wie C-HD | **Klar schlechter**: dunkle, zerknitterte Oberflächen (Burg, Wohnhaus), beim Holzfäller zusätzlich Höhen-/Platten-Artefakt. Vermutlich inkonsistente Winding des TRELLIS-Meshes → SDF-Fehler. Blender schaffte zudem die 40k-Decimation nicht (Blender behielt 51k–114k Polys). |
| **D: 512 + Remesh udf/QEF** | wie B, aber `sign_mode=udf`, Drop-inverted/enclosed=false, smooth 2 | Weiter dunkel/matschig wie B (Burg). Verworfene Richtung. |
| **E: 512 + Remesh solid/384 + QEF** | solid, resolution 384, qef=true, sonst wie C-HD | **≈ C** (Burg optisch gleichauf, minimal schärferer Stein). Kein messbarer Gewinn für +50 % Remesh-Auflösung → nicht in den Standard übernommen. |
| **C-HD: 512 + solid/256 + HD-Bake/Decimate** (Gewinner) | s. Tabelle oben | Burg: rote Ziegeldach-Streifen, scharfe Holz-Aufsätze, Steintextur und Tor sichtbar wie im Sprite. Wohnhaus: rote Ziegel + blaue Fenster statt verwaschener Orange/ Grau-Pixeltextur. Holzfäller: Stroh/Schindel-Details, Vorbau, Stumpf wie Baseline, aber schärfer. |
| Eingangs-Prep V2 (Lanczos 1024, quadratisch, Farb-Dilation, `prep_input_v2.py`) | statt NN/nicht-quadratisch | **Nicht übernommen**: Burg/Wohnhaus ok, aber Holzfäller bekam eine große flache Bodenplatte (TRELLIS interpretierte die weichen Kanten/zentrierten Leerraum falsch) und füllte den Footprint nicht mehr. Auch NN-quadratisch war beim Holzfäller schlechter (falsche Orientierung). Fazit: alte Prep (NN, ≥512) behalten – sie hat sich in der 36er-Batch bewährt. |
| Farb-Gain-Korrektur der Textur aufs Sprite-Mittel | pro Kanal Gain Sprite/Textur-Mittel, geclippt | **Verworfen**: Die 2048er-Textur ist im Mittel bereits *heller* als das Sprite (Burg: 117,3/90,2/67,8 vs. 95,1/68,4/42,1); ein Gain < 1 macht es im Render nur dunkler (Beleg: `renders/Fgain_castle_*`). Die Dunkelheit im Workbench-Render ist Shading/Material, nicht die Textur. |

Lokale Alternativen geprüft (`/object_info`, 680 Nodes, ComfyUI 0.42.5):
`Hunyuan3Dv2*`- und `Pixal3D*`/`Pixal3DMultiView*`-Nodes sind vorhanden, aber **keine
passenden Modellgewichte** in `~/Applications/ComfyUI/models/` (nur `trellis_2_int8_convrot`
4,9 GB, Shape-/Texture-VAE bf16, `dino_v3_vit_l`, `birefnet`). Ohne Download/Kosten
daher nicht testbar. Für TRELLIS.2 selbst existiert in dieser Build kein
MultiView-Conditioning-Node; die vorhandenen Qwen-Workflows
(`Qwen-Image-2.1-*.json`) sind Text-to-Image-Graphen ohne Bild-Eingangsknoten – ein
Mehransichten-Umbau wäre ein separates Projekt und wurde nicht verfolgt.

## Quantitativer/visueller Vergleich (Baseline → V2-Final)

Quelle: `compare_metrics.py` → `output/workflow-v2/compare_metrics.json`, Renders
`renders/base_*_overview_iso.png` vs. `renders/F_*_overview_iso.png`.

| Gebäude | Faces | GLB-Größe | Textur-Schärfe¹ | TRELLIS-Dauer² | VRAM-Peak |
|---|---|---|---|---|---|
| castle | 8 000 → **40 000** | 0,53 → 3,74 MB | 3,14 → **6,65** | 75 s | 8,7 GB |
| lumberjack | 8 000 → **39 998** | 0,47 → 3,01 MB | 3,58 → 3,63 | 45 s | 8,7 GB |
| small_livinghouse | 8 000 → **40 000** | 0,43 → 2,86 MB | 2,19 → 2,35 | 50 s | 8,2 GB |

¹ Mittlerer Betrag des horizontalen Gradienten, natives Zentrumscrop (V2: gebackene
2048er-Textur; Baseline: 256er-Basis auf 1024 NN), pure PIL. Vorsicht: Auflösung der
Quelle/Texturfläche nicht identisch – als Richtwert lesen, nicht als Laborwert.
² Warm (Modelle im VRAM-Cache); kalt +~30–60 s. Blender-Postprocessing ≈ 5–10 s/Gebäude.

Farbdistanz (Render-Vordergrund-Mittel vs. Sprite-Mittel, s. `compare_metrics.json`):
Baseline 29,3/47,4/37,2 vs. V2 36,8/73,1/64,5. **Diese Metrik begünstigt per
Konstruktion die Baseline** (ihre Textur ist exakt auf die Sprite-Palette gesnappt) und
bestraft, dass die gebackene V2-Textur im Workbench-Shading dunkler rendert. Sie wird
daher *nicht* als Qualitätsurteil verwendet; visuell (Montage + Einzelrenders) gewinnt
V2 bei Dachkanten, Fenster-/Toröffnungen, Holz-/Steintextur und Silhouette deutlich,
v. a. Burg (graues Wasch-Dach → rote Ziegel) und Wohnhaus (orange Fläche → Ziegel + blaue
Fenster). Qualitativer Gewinn: von „erkennbar, aber grob“ zu „dem Sprite klar näher“ –
die grobe 8k-Silhouette und die verwaschene Pixeltextur der Baseline sind ersetzt; die
36er-Batch-Baseline-Modelle sind damit qualitativ überholt.

## Neuer Standard-Runner: `batch_convert_v2.py`

Enthält den kompletten Gewinner-Workflow in einem Befehl, resumbar (vorhandene Finals
werden übersprungen), Status in `<outdir>/_status.json`. Default-Ziel:
`output/workflow-v2/final-batch/` (überschreibt `output/roman/models/` **nicht**).
End-to-End verifiziert mit der Burg (`roman_building_castle`): ok in 80,7 s gesamt
(75,1 s TRELLIS), 40 000 Faces, 0 Boundary-/1 Nonmanifold-Kante, 1 Insel, 3,73 MB –
fast bytegleich zum Experiment-Final (GPU-Nichtdeterminismus in Decimate/Unwrap).

```bash
cd sprite3d-pipeline
python3 batch_convert_v2.py                 # alle 36 Gebäude, ~1–2 min/Gebäude
python3 batch_convert_v2.py castle          # nur Treffer mit „castle“
python3 batch_convert_v2.py --outdir output/workflow-v2/final-test --faces 40000 --tex 1024
```

Voraussetzungen: ComfyUI läuft auf `http://127.0.0.1:8190` mit den gespeicherten
TRELLIS.2-Workflows, Blender headless im PATH, Python3+Pillow. Für die alten
Kategorien (Figuren/Items) ist der V2-Runner bewusst **nicht** gedacht (winzige
Sprites, dort bleibt der alte Workflow sinnvoller).

## Empfehlung für die 36 Römer-Gebäude

1. **Standard wechseln auf V2** (`batch_convert_v2.py buildings`, Seed 43, 40k Faces,
   1024er-Finaltextur aus 2048er-Bake). Erwartete Laufzeit für 36 Gebäude:
   grob 45–75 min auf der RTX 3080 (warm), VRAM-Peak ~8,7 GB (passt in 10 GB).
2. **Vor dem Ersetzen von `output/roman/models/`**: die 3 Experiment-Finals
   (`output/workflow-v2/final/`) einmal im Spiel (`-Djsettlers.bird3d=true` bzw. F9)
   gegenchecken – die Bewertung hier basiert auf Blender-Workbench-Renders, nicht auf
   dem Spiel-Renderer (Licht/Tonemapping dort kann die V2-Modelle heller wirken lassen
   als hier). Erst danach Batch laufen lassen und Modelle austauschen.
3. Platzbedarf einplanen: ~3 MB/Gebäude ⇒ ~110 MB für 36 Gebäude (Baseline ~18 MB).

## Risiken / offene Punkte

- **Dateigröße ×7**: Ladezeiten/Speicher im Spiel steigen entsprechend; 40k-Faces-Decimate
  ist bei solid-Meshes exakt erreichbar, bei QEF/sdf-Meshes war Blender-Decimate
  unzuverlässig (51k–114k statt 40k) – ein weiterer Grund, solid/256 zu behalten.
- **VRAM**: V2 läuft mit ~8,7 GB Peak auf 10-GB-Karte – knapp. Vor der Batch ggf.
  `POST /free` an ComfyUI schicken; parallele GPU-Nutzung (z. B. zweiter Job) vermeiden.
  Geometrie-1024 ist auf dieser Karte nicht lauffähig (OOM, s. o.).
- **Input-Prep**: Lanczos/quadratische Prep erzeugen bei flachen/ breiten Sprites
  Bodenplatten-Artefakte – alte NN-Prep beibehalten und jedes neue Modell per Render
  kurz sichten (Batch-Runner macht QA-Zahlen, ersetzt aber keine Sichtprüfung).
- **Nichtdeterminismus**: Gleiche Parameter/Seed reproduzieren das Modell nicht
  bytegleich (kleine Abweichungen in Decimate/Unwrap); Parameter sind in jedem
  `trellis_meta.json` festgehalten.
- **QA-Reste**: Burg-Final hat 1 nicht-manifold Kante nach Weld (Baseline: 0) – praktisch
  harmlos (Render/Export ok), aber bei der Batch im `_status.json` mitbeobachten.
- Figuren/Items/Natur sind vom V2-Standard ausgenommen; dort bleibt der alte Workflow.

## Neue/geänderte Dateien (dieses Experiment, nichts committet)

- `sprite3d-pipeline/run_trellis_v2.py` – parametrisierbarer TRELLIS-Runner
  (Workflow-Wahl + Node-Overrides, Meta/Timing/VRAM).
- `sprite3d-pipeline/batch_convert_v2.py` – neuer Standard-Batch (s. o.).
- `sprite3d-pipeline/blender_finalize.py` – Final-Packaging (eine 1024er-Textur, linear).
- `sprite3d-pipeline/prep_input_v2.py` – getestete, **nicht** übernommene Prep-Variante
  (als Beleg/Option behalten).
- `sprite3d-pipeline/compare_metrics.py` – quantitative Baseline/V2-Metriken.
- `sprite3d-pipeline/output/workflow-v2/` – alle Roh-GLBs, Finals
  (`final/`, `final-batch/`), Renders (`renders/`, inkl. `compare_montage.png`),
  Eingangsbilder und Metadaten der Variantenläufe.

### Banana-V2-Texturen für die römischen Gebäude in F8 Phase 3 und 4

Mit NumPy, Numba und opencv-python-headless unter Python 3 erzeugt
`python3 sprite3d-pipeline/bake_buildings.py` aus dem Projektstamm die 36
`output/roman/graphics-glb/roman_building_*.glb` neu. Das Skript überschreibt
diese Ausgaben. Es liest die unveränderten Modelle aus
`output/workflow-v2/banana-test/` und die farbigen RGBA-Vorlagen aus
`output/roman/graphics-upscaled/`. Die abweichenden Quellmodelle für Hafen,
Holzfällerhütte, Eisenmine und Aussichtsturm sind in `source_path` angegeben.

`building_views.txt` enthält pro Zeile den Gebäudenamen, die Drehung um Y
und die Kameraneigung der Sprite-Vorlage in Grad. Die Neigung gilt nur für
die Texturprojektion. Das Spiel verwendet weiterhin seine eigene Kamera.
Die UV-Textur erhält die sichtbaren Details der Vorlage und auf verdeckten
Flächen die farblich angepasste TRELLIS-Textur. Beim Austausch von PNGs
den Schritt erneut ausführen und die Ausrichtung in beiden Ansichten prüfen.
