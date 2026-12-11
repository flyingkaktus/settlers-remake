# Workflow V2b – Figuren / Items / Bäume: Sprite → GLB

Aufbauend auf `WORKFLOW_V2.md` (Gebäude-Gewinner: TRELLIS.2-512 „Mesh bereinigen“,
Remesh solid/256 unverändert, Decimate/Unwrap/Bake auf HD, 40k Faces, gebackene
Textur statt Pixeltextur). Geprüft wurde dieselbe Übertragung auf die drei
Kleinteil-Kategorien mit 21 TRELLIS-Läufen + 5 Post-only-Nachtests an 9 Stichproben.
Alle Artefakte in `output/workflow-v2b/` (Finals in `final/` mit Label-Präfix,
**kein** bestehendes Modell in `output/roman/models/` verändert – per `git status`
verifiziert). Vergleichsrenders mit identischem Setup (`blender_process.py render`,
512×512, 5 Ansichten) in `output/workflow-v2b/renders/` (Baseline, Präfix `base_`)
und `final/renders/` (Varianten); Montagen `montage_*_wave2/3.png` in
`output/workflow-v2b/`. Zahlen: `output/workflow-v2b/compare_metrics.json`
(`compare_metrics_v2b.py`), Baseline-Maße: `baseline_dims.json`.

## Empfehlung in einem Satz pro Kategorie

- **Figuren:** V2-HD (12k Faces, Textur 512 aus 2048er-Bake, **Höhen-Normalisierung**
  auf die Baseline-Höhe) + **Tiefen-Aufdickung 0,35** gegen die Relief-Form;
  **Bearer zusätzlich Inputwechsel** auf das materialfreie Idle-Frame (das einzige
  reproduzierbar volumetrische Ergebnis).
- **Items:** V2-HD (8k Faces, Textur 512, **Längen-Normalisierung**), Einzel-Item-
  Stack-Frame 0 wie bisher; GUI-Icon nur fürs Schwert gleichwertig, sonst verworfen.
- **Bäume:** V2-HD (20k Faces, Textur 1024, Höhen-Normalisierung) + **Aufdickung 0,25**.

Der HD-Gewinn (Texturschärfe ×2–4, Farbtreue) überträgt sich, aber **die Form bleibt
bei frontalen Sprites ein Relief** (Tiefe/Höhe ≈ 0,004, von der Seite unsichtbar) –
das ist der eigentliche Qualitätsmangel gegenüber dem Sprite, und HD allein heilt
ihn nicht (s. u.). Die Aufdickung ist der einzige getestete Hebel, der das
zuverlässig behebt, mit ehrlichem Tradeoff (gestreckte Seitenwände).

## Gewonnener Workflow (V2b) – exakte Parameter

Gemeinsam (wie V2-Gebäude): NN-Upscale ganzzahlig auf längste Kante ≥ 512 px,
Workflow `TRELLIS.2 - Mesh bereinigen.json`, Seed **43**, Remesh **solid/256**
unverändert, Comfy-Decimate **150 000**, Unwrap **2048**, BakeTexture **2048**.
Danach Blender: Insel-Cleanup (< 4 % wie bisher), Decimate auf Kategorie-Faces,
Normalisierung auf Kategorie-Achse (s. u.), gebackene Textur per Lanczos auf
Kategorie-Größe (keine Pixelierung), `blender_finalize.py`, optional Aufdickung
(`blender_thicken_v2b.py`) **vor** dem Finalize, QA mit `qa_check.py`.

| Kategorie | Faces | Textur (final) | Normalisierung | Aufdickung |
|---|---|---|---|---|
| Figuren | 12 000 (186→40k-Test s. u.) | 512 (post-only als äquivalent zu 1024 verifiziert, halb so groß) | **Höhe** = Baseline-Höhe je Typ (GLB-`dims[1]`, Default 0,4) | 0,35 (Tiefe/Höhe) |
| Items | 8 000 | 512 | **längste Kante** = Baseline-Max (Default 0,5) | keine |
| Bäume | 20 000 | 1024 | **Höhe** = Baseline-Höhe je Typ (Default 0,9) | 0,25 |

Warum nicht mehr die alte Breiten-Normalisierung (Footprint = 0,4/0,5/0,9 Tiles)?
Sie macht die Höhe von der Pose abhängig (Laufpose breit → Figur klein) und
erzeugte Ausreißer (Donkey/Pioneer/Smith mit Höhe 0,27/0,4 vertauscht skaliert,
s. `baseline_dims.json`, alle 117 Baseline-Modelle vermessen). Höhen-/Längen-Ziele
aus der Baseline übernehmen die In-Game-Größe komponentenweise exakt
(Vergleich: Bird3D skaliert Figuren mit `figureScaleMul`, Bäume/Items fest,
s. `LwjglBird3DRenderer.java:415-459`).

**Ausnahme-Eingaben (wichtig):** Das Inventar nahm für Figuren den *ersten*
`SETTLER_MATERIAL`-Treffer aus `movables-ROMAN.txt` – beim Bearer ist das das
**Stein-tragende** Frame (Seq 2, Hash-identisch verifiziert). Für den Rollout
vorher je Typ das materialfreie/`*`-Idle-Frame 0 als Input nehmen (Generik:
`movables.txt`, Makros unten) und für den Bearer explizit Seq 0:
`output/workflow-v2b/input_maps/B_nm.json`.

## Quellenprüfung (was die Alternativen taugen)

Sprite-Layout aus den Makro-Definitionen in `movables.txt:9-62` abgeleitet:
`SETTLER_MATERIAL` = Idle-Frames pro Richtung an Indizes **0/12/24/36/48/60**
(SW/W/NW/NE/E/SE), Laufstarts 1/13/25…, `SETTLER_ACTION` analog ab 1/13/…;
Donkey explizit `movables.txt:434-439` (Idle 72–77). 93 Kandidaten-Frames per
`SpriteExporter` exportiert (`manifest_candidates.tsv`, `inputs_raw/`), je
Canvas-Größe + opake Pixelzahl vermessen (Skriptlauf, Ausgabe im Experiment-Log).

- **GUI-Figuren (linkmap `SETTLER_GUI`, z. B. `original_14_GUI_207`):** opake
  24×36-Rahmenbilder, nur **Büste** (keine Beine), Hintergrund Blaustein+schwarzer
  Rahmen. Freistellung per Region-Growing/`prep_gui_extract.py` bzw.
  Rahmenfarben-Distanz unzuverlässig (Figur-Farben überlappen Hintergrundpalette;
  Kontaktblätter `gui_extract*_contact.png`). Als Vollfigur-Input **unbrauchbar**,
  kein TRELLIS-Lauf (Büste-Ergebnis per Konstruktion falsch).
- **GUI-Items (`EMaterialType` guiFile/guiBase):** opake 18×18-Icons; das Subjekt
  ist *nicht* größer als im Stack-Frame 0 (Schwert ≈ 13 px diagonal vs. 14×12).
  Freistellung nur beim Schwert sauber (58 px Subjekt); beim Bogen scheiterte sie
  (12 px Fragmente → Müllmodell, s. u.). GUI-Schwert als Input getestet (s. u.).
- **Stack-Frames > 0 sind Haufen, keine größeren Einzel-Items:** opake Pixelzahl
  wächst linear mit der Frame-Nummer (Schwert 65→408 px, Planken 321→1284 px),
  Sichtprüfung `inputs_contact.png` bestätigt Stapel. Semantisch falsch fürs
  Einzel-Item-Modell in der Spiel-Beschreibung → **verworfen ohne TRELLIS-Lauf**
  (Frame 0 bleibt richtig; „höchster Stapel“ ist als Hebel widerlegt).
- **Mehransichten:** `Pixal3DMultiViewConditioning`/`Hunyuan3Dv2ConditioningMultiView`
  existieren in `/object_info` (ComfyUI 0.42.5, 680 Nodes), aber **keine Gewichte**
  (`models/diffusion_models/` enthält nur `trellis_2_int8_convrot`). TRELLIS.2 selbst
  hat nur `Trellis2Conditioning` (Einzelbild). Ohne Download lokal nicht testbar →
  **verworfen**. Einzelne Richtungs-Frames scheitern zudem als „bessere“ Front:
  Profil-Inputs (Swordsman E-Idle, Donkey E-Idle) ergaben *ebenfalls* Reliefs
  (Tiefe/Höhe 0,004 bzw. 0,007; Donkey-Profil war sogar schlechter als das
  Baseline-3/4-Frame, das volumetrisch bleibt).
- **Quadratisches Padding wirkungslos:** `ImageCropToMask` (512×512, pad 1.1)
  schneidet im Workflow ohnehin aufs Masken-Bounding-Box × pad und skaliert aufs
  Quadrat – Eingangs-Canvas-Padding wird negiert (Knotenparameter aus
  `trellis_api_prompt.json` verifiziert). Kein Lauf nötig.
- **Qwen-Image-Bildverbesserung lokal nicht lauffähig:** Die 4 gespeicherten
  Workflows referenzieren `qwen_image_2.1_*.safetensors` + `qwen3vl_8b_*`, die in
  keinem Modellordner liegen (Diffusion-Models nur TRELLIS, Checkpoints leer,
  Upscaler leer). Ohne Download/Kosten **verworfen** (dokumentiert statt getestet).
- **Seed-Lotterie gegen Flachheit:** Swordsman Seed 44/45 (gleicher Input) blieben
  Reliefs (Tiefe/Höhe 0,008/0,027). Kein verlässlicher Hebel.

Erwartungswidrig *reproduzierbar volumetrisch* war nur **Bearer + materialfreies
Idle-Frame 0 (Rückenansicht, 15×32)**: Tiefe/Höhe 0,41 (Seed 43) und 0,29 (Seed 44),
in beiden Ansichten als stehende Figur lesbar. Ob das an Input (schmal/Rücken) oder
am weißen Hemd liegt, ist offen – empirisch 2/2 Seeds, gegenüber 5/5 Reliefen beim
Swordsman (Idle 0/48/60 × Seeds 43/44/45). Für den Rollout heißt das: Eingabe nach
„materialfrei“ bereinigen und Tiefe/Höhe je Modell automatisch prüfen; wer flach
bleibt, wird aufgedickt.

## Getestete Varianten je Kategorie (alle Seed 43, wenn nicht angegeben)

### Figuren – Stichproben swordsman_l1, bearer, lumberjack, donkey

| Label | Input | Post | Ergebnis |
|---|---|---|---|
| `F_same` | Baseline-Sprite (SW-Idle) | V2b 12k/1024/Höhe | Schärfe 7,17→14,23, Farben satter (Helm/Schwert sichtbar); **weiter Relief** (0,0045), Seitenansicht = Haarlinie |
| `F_prof` | E-Idle-Frame 48 (Profil) | wie oben | Relief (0,0042), keine bessere Form |
| `F_idle60` | SE-Idle-Frame 60 (schmal) | wie oben | Relief (0,0042), dunklere Textur (7,41) |
| `F_s44`/`F_s45` | wie `F_same`, Seeds 44/45 | wie oben | Reliefs (0,008/0,027) |
| `B_same` | Baseline (Stein tragend!) | V2b | Relief, Stein-Blob bleibt |
| `B_nm` (+`B_nm44`) | **materialfrei Seq 0 Frame 0** | V2b | **Volumetrisch (0,29–0,41), stehende Figur** – Sieger für Bearer; Schärfe nur 4,23→4,58 (wenig Texturdetail bei 15-px-Input) |
| `L_same` | Baseline-Sprite | V2b | Schärfe 3,08→7,88, aber Render blass (helles Hemd); Relief |
| `D_same` | Baseline-Frame (3/4, Seq 15/0) | V2b | Bereits volumetrisch (1,48); Schärfe 2,64→3,51; rote Satteltaschen treuer |
| `D_prof` | E-Idle-Frame 76 (Profil) | V2b | **Verschlechterung: Relief (0,007)** – Baseline-Input behalten |
| `F40` (nur Post) | `F_same`-Rohmesh | 40k statt 12k Faces | Kein sichtbarer Gewinn (Montage Wave 3), 3,96→1,92 MB – 12k behalten |
| `F_thick2` | wie `F_same` | + Aufdickung 0,35 | Tiefe/Höhe exakt 0,35; Front unverändert, Seite = lesbare Säule statt Nichts (Montage `montage_swordsman_wave2.png`) |
| `F_tex512` (nur Post) | wie `F_same` | Textur 512 statt 1024 | Visuell identisch (Montage `montage_tex512.png`), 1,08 MB statt 1,92 MB → 512 für Figuren |

### Items – Stichproben sword, plank, bow

| Label | Input | Post | Ergebnis |
|---|---|---|---|
| `I_same` | Stack-Frame 0 | V2b 8k/512/Länge | Schwert Schärfe 2,11→8,66, erkennbar; Planke 1,08→2,52 (flaches Brett, korrekt liegend); **Bogen bleibt Würfel-Blob** (beide Generationen) |
| `S_gui` | GUI-Icon freigestellt (58 px) | V2b | Längste lesbare Klinge aller Schwert-Varianten, Tiefe/Höhe 0,106 (dicker als 0,031); Schärfe 7,21 < 8,66. Knapp hinter `I_same`, Freistellung fragil |
| `S_lanczos` | Schwert, Lanczos-Prep 512 | V2b | **Desaster**: rot-blauer Klumpen (Farbfransen der weichen Kanten) – Lanczos-Prep verworfen |
| `S_r384` | Schwert, Remesh solid/384 | V2b | ≈ `I_same`, kein Gewinn (wie Gebäude-Variante E in V2) |
| `Bow_gui` | GUI-Bogen, Freistellung gescheitert (12 px) | V2b | Müllmodell ([0,5; 0,13; 0,02]) – Beleg gegen GUI-Extraktion |

Item-Fazit: `I_same`-Pipeline gewinnen lassen; dünne/gebogene Items (Bogen,
Speere) bleiben TRELLIS-Schwäche – für den Bogen wäre Handmodellierung der
ehrliche nächste Schritt, kein weiterer Eingangs-Trick hat hier geholfen.

### Bäume – Stichproben nature_tree_0 (Eiche), nature_tree_5 (Palme)

| Label | Input | Post | Ergebnis |
|---|---|---|---|
| `T_same` | Baseline-Sprite (= Seq 1 bzw. 16, Frame 0; Hash-verifiziert) | V2b 20k/1024/Höhe | Textur Schärfe 6,5→16,0 bzw. 7,0→13,6; Baum im Bild **klar erkennbar** (Baseline zeigt sägezahnige Tarnfarben-Karte); weiter Relief (0,0046) |
| `T_thick` (0,5) | wie oben | Aufdickung 0,5 | Buch-Attrappe, gestreifte Seitenwände – zu viel |
| `T025` (0,25, nur Post) | wie oben | Aufdickung 0,25 | Front unverändert, Seite schmale lesbare Platte statt Nichts; Kompromiss zwischen Karte und Buch |

Baum-Fazit: `T_same` + Aufdickung 0,25. In FP rotieren Bäume je nach Position
(`tt*51°`), ein Relief wäre von der Seite unsichtbar; die 0,25-Platte bleibt aus
allen Winkeln sichtbar, ohne im Frontblick zu stören.

## Vergleichszahlen (Baseline → V2b; volle Tabelle in `compare_metrics.json`)

¹ Schärfe = mittlerer |Horizontalgradient| der eingebetteten Textur bei 512²
(baseline-seitig 512er-Pixeltextur aus 128er-Basis; als Richtwert lesen).
² TRELLIS warm; Kaltstart +~30–60 s. VRAM-Peak aus `trellis_meta.json` (5-s-Sampling).

| Subjekt / Variante | Faces | Größe | Textur¹ | Tiefe/Höhe | TRELLIS² | VRAM² |
|---|---|---|---|---|---|---|
| swordsman_l1 `F_same` | 3k→12k | 0,17→1,92 MB (1,08 mit tex512) | 7,2→14,2 | 0,005→0,005 | 30 s | 7,1 GB |
| bearer `B_same` / `B_nm` | 3k→12k | 0,17→1,85/1,66 MB | 4,2→10,9/4,6 | 0,004→0,004/**0,41** | 30 s | 8,0/8,5 GB |
| lumberjack `L_same` | 3k→12k | 0,16→1,40 MB | 3,1→7,9 | 0,005→0,005 | 30 s | 8,5 GB |
| donkey `D_same` | 3k→12k | 0,22→1,76 MB | 2,6→3,5 | 1,48→1,49 | 35 s | 8,5 GB |
| sword `I_same` (`S_gui`) | 2k→8k | 0,11→0,65 (0,55) MB | 2,1→8,7 (7,2) | 0,03→0,03 (0,11) | 25 (20) s | 7,8 GB |
| plank `I_same` | 2k→8k | 0,12→0,64 MB | 1,1→2,5 | 2,16→2,17 | 25 s | 8,1 GB |
| bow `I_same` | 2k→8k | 0,14→0,78 MB | 3,4→6,3 | 1,00→1,00 | 30 s | 8,5 GB |
| tree_0 `T_same` | 3k→20k | 0,18→2,65 MB | 6,5→16,0 | 0,005→0,005 | 30 s | 8,1 GB |
| tree_5 `T_same` | 3k→20k | 0,18→2,46 MB | 7,0→13,6 | 0,004→0,004 | 30 s | 8,0 GB |

Visuell (Montagen): V2b-Texturen sind dem Sprite in Farbe und Detail klar näher
(Helm/Klinge, Baumkrone/Stamm, Palmenwedel statt Tarnkarten); die Pixeltextur der
Baseline ist im Spiel-Render dagegen blass/verwaschen. **Aber**: wo die Baseline
schon volumetrisch war (Esel), ist der Gewinn klein; wo sie Relief war
(8/9 Stichproben), bleibt es ohne Aufdickung ein Relief – die Aufdickung ist
der eigentliche Formgewinn, die HD-Textur der Detailgewinn.

## Lauffähige Skripte (ohne mich ausführbar)

Neuer Runner `batch_convert_v2b.py` (Kategorie-Defaults wie Tabelle oben,
resumbar, Status-JSON je Lauf, schreibt nie nach `output/roman/models`):

```bash
cd sprite3d-pipeline
# Vorbereitung (einmalig): Baseline-Maße erzeugen
python3 gen_baseline_dims.py   # GLB-Accessor-min/max -> output/workflow-v2b/baseline_dims.json

# Figuren (35): materialfreie Inputs + Aufdickung; Bearer-Sonderinput per Map
python3 batch_convert_v2b.py --category figures --label rollout_fig --thicken-ratio 0.35 \
    --outdir output/workflow-v2b/rollout-figuren
python3 batch_convert_v2b.py --category figures --label rollout_bearer --thicken-ratio 0.35 \
    --input-map output/workflow-v2b/input_maps/B_nm.json bearer
# Items (37): Stack-Frame 0 wie bisher, keine Aufdickung
python3 batch_convert_v2b.py --category items --label rollout_item \
    --outdir output/workflow-v2b/rollout-items
# Bäume (9): adulte Sequenzen-Frame 0 (Bestands-Sprites), Aufdickung 0,25
python3 batch_convert_v2b.py --category nature --label rollout_tree --thicken-ratio 0.25 \
    --outdir output/workflow-v2b/rollout-baeume
# Einzeltest / Varianten: Substring als letztes Argument, --seed/--prep/--remesh-res/--faces/--tex/--norm-mode/--render
python3 batch_convert_v2b.py --category figures --label test --prefix-final --render swordsman_l1
```

Vor dem Figuren-Rollout die Input-Bereinigung prüfen: `make_inventory.py` nimmt
den ersten Material-Treffer – alle Typen, deren ROMAN-Eintrag einen Gegenstand
trägt (Bearer/Stein, Donkey_farmer/Wasser …), auf Idle-Frame 0 der
materialfreien Sequenz umstellen (Vorlage: `input_maps/*.json` +
`inputs_raw/`-Exporte per `SpriteExporter`, s. `manifest_candidates.tsv`).
Voraussetzungen wie V2: ComfyUI auf :8190 (vor Batch `POST /free`, Peak
7,1–8,5 GB), Blender headless, Python3+Pillow.

Neue/geänderte Dateien dieses Experiments (nichts committet):

- `batch_convert_v2b.py` – Kategorie-Runner (Defaults, Input-Maps, Aufdickung).
- `blender_process_v2b.py` – `blender_process.py` + Normalisierungs-Achse
  (width/height/longest); Diff minimal.
- `blender_thicken_v2b.py` – Tiefen-Aufdickung flacher Reliefs.
- `prep_gui_extract.py` – GUI-Icon-Freistellung (Region-Growing; nur Schwert ok).
- `compare_metrics_v2b.py` – Baseline/V2b-Zahlen (`compare_metrics.json`).
- `gen_baseline_dims.py` – Baseline-Bounding-Boxes für die Normalisierungsziele.
- `output/workflow-v2b/` – 21 TRELLIS-Läufe (Roh-GLBs, `trellis_meta.json` je Lauf),
  Finals `final/` (u. a. `F_same/F_prof/F_idle60/F_s44/F_s45/B_same/B_nm/B_nm44/
  L_same/D_same/D_prof/F_thick/F_thick2/I_same/S_gui/S_lanczos/S_r384/Bow_gui/
  T_same/T_thick/T025/F40/F_tex512`), Renders + `montage_*wave2/3.png`,
  Kandidaten-Sprites `inputs_raw/` + `manifest_candidates.tsv`, `input_maps/`.

## Rollout-Prognose und Risiken

- **Laufzeit:** TRELLIS warm 20–35 s + Blender ≈ 15 s ⇒ Figuren 35×~45 s ≈ 26 min,
  Items 37×~40 s ≈ 25 min, Bäume 9×~45 s ≈ 7 min, gesamt ≈ 1 h (kalt +1 min/Modell
  fürs erste Laden). VRAM-Peak ≤ 8,5 GB – passt auf die RTX 3080 10 GB, aber knapp;
  keine Parallel-GPU-Last.
- **Dateigröße ×6–12:** Figuren 35×~1,1 MB (tex512) ≈ 39 MB, Items 37×~0,65 MB
  ≈ 24 MB, Bäume 9×~2,6 MB ≈ 23 MB (Baseline zusammen ~12 MB). Im Spiel
  Lade-/VRAM-Kosten entsprechend – vor dem Ersetzen der Modelle einen In-Game-
  Gegencheck (`-Djsettlers.bird3d=true` + FP) machen, wie schon in V2 empfohlen.
- **Form-Risiko bleibt:** Aufgedickte Reliefs sehen von der Seite wie Platten/Säulen
  aus (gestreckte Textur an den Seitenwänden). Wer das nicht will, lässt die
  Aufdickung weg und behält die Relief-Form der Baseline – nur eben schärfer
  texturiert. Figuren mit Tiefe/Höhe < 0,05 nach dem Lauf automatisch markieren
  (`compare_metrics_v2b.py`-Logik) und sichten.
- **Bogen & Co.:** Dünne gebogene Items (Bogen, Speer, Sichel) bleiben Würfel-
  Blobs – HD ändert daran nichts. Für diese Typen ist Handmodellierung oder ein
  MultiView-Modell wie Pixal3D (Gewichte herunterladen nötig) der nächste Schritt.
- **Nichtdeterminismus:** Gleiche Parameter ≠ bytegleich (zuletzt F_thick2 vs.
  manuelles F_thick nur über Decimate/Unwrap); Parameter stehen in jedem
  `trellis_meta.json`. Die Bearer-Volumetrie war über 2 Seeds stabil, bleibt aber
  eine Eigenschaft dieses einen Inputs – nicht auf andere Figuren übertragen.

## Kernbefund zu V2 (Gebäude) für diese Kategorien

Der V2-Gewinn *Textur/Faces* überträgt sich vollständig (Schärfe ×2–4, gleiche
Parameter, gleiche Laufzeit-Klasse). Zwei V2-Annahmen gelten hier jedoch nicht:
(1) „Input-Prep NN behalten“ bleibt richtig (Lanczos war hier katastrophal,
nicht nur schlechter), und (2) die Relief-Form der Kleinteile ist das
Dominanz-Problem, das es bei Gebäuden (Iso-Sprites → echte Volumen) nie gab.
Wer nur Textur/Faces wollte, kann V2b ohne Aufdickung fahren; wer im Spiel aus
mehreren Winkeln schaut, braucht die Aufdickung (oder später echte
Mehransichten-Modelle mit heruntergeladenen Pixal3D-Gewichten).
