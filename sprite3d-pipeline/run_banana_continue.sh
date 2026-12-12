#!/usr/bin/env bash
# Continuation after anchor QA fixes:
# - bowman types use south_east anchor (south_west looked animal-like)
# - pikeman/thief/forester anchors regenerated
# - remaining figure directions (anchor method) + all items (GUI ref)
set -u
cd /home/pluto/Dokumente/repos/settlers-remake
while ! grep -q "BUILDINGS_DONE" /tmp/opencode_banana_buildings.log 2>/dev/null; do sleep 30; done
FIG=sprite3d-pipeline/output/roman/sprites_figures_dirs
ANCH=sprite3d-pipeline/output/roman/sprites_banana_anchors
ALL=sprite3d-pipeline/output/roman/sprites_banana_anchor_all
mkdir -p "$ANCH" "$ALL"
cp sprite3d-pipeline/output/roman/sprites_banana_bowman_se_test/*.png "$ANCH"/
rm -f "$ANCH"/roman_figure_bowman_l1_south_west.png "$ANCH"/roman_figure_bowman_l2_south_west.png "$ANCH"/roman_figure_bowman_l3_south_west.png
cp "$ANCH"/*_south_west.png "$ALL"/ 2>/dev/null

echo "=== CONTINUE figures $(date) ==="
inputs=()
for f in "$FIG"/*.png; do
  case "$f" in
    *_south_west.png)
      case "$f" in *bowman*) inputs+=("$f");; esac
      ;;
    *) inputs+=("$f") ;;
  esac
done
python3 sprite3d-pipeline/upscale_banana.py "${inputs[@]}" \
  --outdir "$ALL" \
  --anchor-dir "$ANCH" \
  --prep-scale 8 --jobs 2

echo "=== CONTINUE items $(date) ==="
python3 sprite3d-pipeline/upscale_banana.py sprite3d-pipeline/output/roman/sprites_items2/*.png \
  --outdir "$ALL" \
  --ref-dir sprite3d-pipeline/output/roman/sprites_items_gui \
  --prep-scale 8 --jobs 2

echo "=== CONTINUE_DONE count=$(ls "$ALL" | wc -l) $(date) ==="
python3 sprite3d-pipeline/prep_banana_sprites.py
