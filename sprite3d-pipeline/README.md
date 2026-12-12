# Sprite → 3D-Pixelart Prototyp (JSettlers Desktop)

Ein Gebäude-Sprite wird vollautomatisch (lokales TRELLIS.2 in ComfyUI, Solid Remesh)
in ein texturiertes 3D-Modell umgewandelt und im laufenden Spiel per F9 in einer
First-Person-Ansicht an derselben Kartenposition gezeigt. Details und Begründung:
`settings.json` (maschinenlesbar), QA-Ergebnisse in `output/qa/`.

## Pipeline reproduzieren

Voraussetzungen: ComfyUI lokal auf Port 8190 mit Workflow
„TRELLIS.2 - Mesh bereinigen" (512er Stufe, Remesh solid/256 ist im Workflow gesetzt),
Blender, Python+Pillow.

```bash
# 1. Eingabe: Sprite x4 per Nearest Neighbor (Transparenz bleibt, Schatten separat)
python3 -c "from PIL import Image; im=Image.open('../exported-assets/amazon-lumberjack-final.png').convert('RGBA'); im.resize((im.width*4, im.height*4), Image.NEAREST).save('output/input/lumberjack_transparent_x4.png')"
# 2. TRELLIS.2 + Solid Remesh (256, sign_mode=solid) -> GLB
python3 run_trellis.py output/input/lumberjack_transparent_x4.png output/raw 43
# 3. Blender: Reinigen (Insel entfernen), auf 8000 Faces dezimieren, auf 2 Tiles normieren
blender -b --factory-startup -noaudio --python blender_process.py -- process output/raw/amazon_lumberjack_trellis512_remesh256.glb output/processed 8000
# 4. Pixeltextur: 256 Basis, 32 Farben aus opaken Sprite-Pixeln, ins GLB tauschen
python3 pixelate_texture.py output/processed/texture_orig.png ../exported-assets/amazon-lumberjack-final.png output/processed/texture_pixel256.png 256 32
blender -b --factory-startup -noaudio --python blender_process.py -- texswap output/processed/processed_notexswap.glb output/processed/texture_pixel256.png output/final/amazon_lumberjack_3d.glb
# 5. QA (Topologie nach Weld der UV-Nähte + Renders)
blender -b --factory-startup -noaudio --python qa_check.py -- output/final/amazon_lumberjack_3d.glb output/qa/final_qa.json
blender -b --factory-startup -noaudio --python blender_process.py -- render output/final/amazon_lumberjack_3d.glb output/renders final256
```

Ergebnis: `output/final/amazon_lumberjack_3d.glb` (8k Faces, 1 Insel,
0 offene/nicht-manifold Kanten nach Weld, Textur 1024 px aus 256er-Basis).

## Desktop-Test starten

```bash
export JAVA_HOME=$PWD/local-data/jdk/jdk-17.0.19+10
./gradlew :jsettlers.main.swing:shadowJar -x test
env SETTLERS_SETTLERS-FOLDER="$PWD/local-data/s3-ultimate/app" \
  $JAVA_HOME/bin/java -jar jsettlers.main.swing/build/libs/JSettlers.jar \
  --locale=de_de --map-file="$PWD/maps/test/productiontest.rmap"
```

Im Spiel **F9** = First-Person an/aus. In FP: Maus = Umschauen, WASD/Pfeile = Laufen.
Kamera startet südöstlich des Holzfäller-Gebäudes auf Geländehöhe. GLB-Pfad per
`-Djsettlers.fp.glb=<pfad>` überschreibbar (Default `sprite3d-pipeline/output/final/amazon_lumberjack_3d.glb`).

QA-Eigenschaften (SDL-/Wayland-unabhängig, nur für Tests):
`-Djsettlers.fp.autostart=true` (FP direkt aktiv), `-Djsettlers.fp.autostart.frames=N`
(automatisch nach N FP-Frames zurück zur Vogelansicht),
`-Djsettlers.fp.screenshot=<png>`, `-Djsettlers.bird.screenshot=<png>`.

## Grafik-Modi beim Spielstart (Default: Original)

`-Djsettlers.graphics.mode=<original|upscaled|glb>` (Default `original`):

- `original`: unverändertes Originalspiel (2D-Sprites aus den GFX-Daten), kein 3D/FP.
- `upscaled`: hochskalierte Banana-Sprites als 3D-Sprites (`output/roman/graphics-upscaled/`):
  Figuren richtungsabhängig, Waffen/Werkzeuge flach liegend, Gebäude in FP als Billboards,
  in der Vogelansicht Original-2D-Gebäude, Bäume original 2D.
- `glb`: echte GLB-Modelle für Gebäude (+ Eisen/Kohle) aus `output/roman/graphics-glb/`,
  Figuren/Items wie in `upscaled`. Legacy `-Djsettlers.bird3d=true` = `glb`.

Ordnerstruktur: `output/roman/graphics-original/` (README), `graphics-upscaled/`,
`graphics-glb/`. Beispielstart (GLB-Modus) unten; für `upscaled` einfach
`-Djsettlers.bird3d=true` durch `-Djsettlers.graphics.mode=upscaled` ersetzen,
für `original` beide Optionen weglassen.

## 3D-Gebäude in der Vogelansicht (Phase 1, Java + LWJGL)

Mit `-Djsettlers.bird3d=true` werden fertige Römer-Gebäude in der normalen
Spielansicht als GLB-Modelle statt als Sprites gezeichnet (Bauzustand und
andere Zivilisationen behalten ihre Sprites):

```bash
env SETTLERS_SETTLERS-FOLDER="$PWD/local-data/s3-ultimate/app" \
  "$PWD/local-data/jdk/jdk-17.0.19+10/bin/java" -Djsettlers.bird3d=true \
  -Dsettlers.maps="$PWD/maps/release" -Dsettlers.settlers-folder-version-id=default \
  -jar jsettlers.main.swing/build/libs/JSettlers.jar --locale=de_de \
  --map-file="$PWD/maps/test/productiontest.rmap" --target-time=2
```

Feintuning per Eigenschaften: `jsettlers.bird3d.yawDeg` (35), `pitchDeg` (20),
`scaleMul` (2.8), `dxTiles`/`dyTiles` (0), `bird3d.models` (Pfad zum Modellordner).
Belege: `output/qa/game/bird3d_final.png`.

## Alle Römer-Assets (108 Modelle)

Inventar aus den Spieldaten (`make_inventory.py`): 36 Gebäude (FINAL-Bilder der
`buildings/roman/*.xml`), 35 Figuren (EMovableType, Sprite aus `movables-ROMAN.txt`),
37 Items (EMaterialType-Stacks). Schiffe (FERRY, CARGO_SHIP) sind separat definiert
und nicht enthalten.

```bash
# 1. Inventar + Manifeste erzeugen
python3 make_inventory.py
# 2. Sprites aus den GFX-.dat-Archiven exportieren (spiel-eigener DatFileReader)
java -cp exporter/classes:../jsettlers.main.swing/build/libs/JSettlers.jar \
  SpriteExporter ../local-data/s3-ultimate/app/GFX output/roman/sprites_buildings output/roman/manifest_buildings.tsv
# (analog figures/items; Exporter kompilieren: javac mit JDK 17 gegen das Shadow-Jar)
# 3. Batch-Konvertierung (überspringt bereits fertige Modelle)
python3 batch_convert.py buildings
python3 batch_convert.py figures
python3 batch_convert.py items
```

Ergebnis: `output/roman/models/<name>.glb` (36 Gebäude à 8k Faces/2 Tiles,
35 Figuren à 3k Faces/0,4 Tiles, 37 Items à 2k Faces/0,5 Tiles), Übersicht in
`output/roman/INDEX.md`, Status/QA in `output/roman/status_<kategorie>.json`.
Figuren/Items stammen aus winzigen Sprites (~20–30 px) und sind qualitativ
deutlich schwächer als die Gebäude.
