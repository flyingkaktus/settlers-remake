# Grafik-Modus: Original (Default)

Der Standard-Grafikmodus beim Spielstart ist das unveränderte Originalspiel:
alle Grafiken kommen aus den Spieldaten (`local-data/s3-ultimate/app/GFX/*.dat`)
und werden vom Spiel selbst geladen. Für diesen Modus ist **nichts** in diesem
Ordner nötig — der Ordner dokumentiert nur, wo die drei Modi liegen.

Die drei Grafik-Modi (Property `-Djsettlers.graphics.mode`, Default `original`):

| Modus | Inhalt | Wo |
|---|---|---|
| `original` | Original-Sprites aus den GFX-Daten des Spiels (Default) | `local-data/s3-ultimate/app/GFX` (Exporte zur Ansicht: `../sprites_buildings`, `../sprites_figures_dirs`, `../sprites_items2`) |
| `upscaled` | Hochskalierte Banana-Sprites als 3D-Sprites (Figuren, Items, Gebäude-Billboards in FP) | `../graphics-upscaled/` |
| `glb` | Echte GLB-Modelle für Gebäude (+ Eisen/Kohle), Figuren/Items als hochskalierte 3D-Sprites | `../graphics-glb/` (+ `../graphics-upscaled/`) |

Legacy: `-Djsettlers.bird3d=true` entspricht `glb`.
