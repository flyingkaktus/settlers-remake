#!/usr/bin/env bash
# Banana V2 figures:
#  A) new NO_MATERIAL anchors (prep1) for types whose old stills carried materials
#  B) new stills for those types (anchor method, prep8)
#  C) 2 walk frames per direction for ALL types (anchor = still, target = walk original)
set -u
cd /home/pluto/Dokumente/repos/settlers-remake
NOMAT=sprite3d-pipeline/output/roman/sprites_figures_nomat
ANCH=sprite3d-pipeline/output/roman/sprites_banana_anchors2
OUT=sprite3d-pipeline/output/roman/sprites_banana_nomat_all
mkdir -p "$ANCH" "$OUT"
cp sprite3d-pipeline/output/roman/sprites_banana_anchors/*.png "$ANCH"/ 2>/dev/null

TYPES="roman_figure_baker roman_figure_charcoal_burner roman_figure_dockworker roman_figure_donkey_farmer roman_figure_farmer roman_figure_melter roman_figure_miner roman_figure_pig_farmer roman_figure_sawmiller roman_figure_smith roman_figure_waterworker roman_figure_winegrower roman_figure_bearer roman_figure_thief"

echo "=== A nomat anchors $(date) ==="
inputs=()
for t in $TYPES; do inputs+=("$NOMAT/${t}_south_west.png"); done
python3 sprite3d-pipeline/upscale_banana.py "${inputs[@]}" \
  --outdir "$ANCH" --prep-scale 1 --jobs 2 --force
for t in $TYPES; do cp "$ANCH/${t}_south_west.png" "$OUT"/ 2>/dev/null; done

echo "=== B nomat stills $(date) ==="
inputs=()
for t in $TYPES; do
  for d in west north_west north_east east south_east; do
    inputs+=("$NOMAT/${t}_${d}.png")
  done
done
python3 sprite3d-pipeline/upscale_banana.py "${inputs[@]}" \
  --outdir "$OUT" --anchor-dir "$ANCH" --prep-scale 8 --jobs 2

echo "=== C walk frames $(date) ==="
python3 sprite3d-pipeline/upscale_banana.py "$NOMAT"/*_walk*.png \
  --outdir "$OUT" --anchor-dir "$ANCH" --prep-scale 8 --jobs 2

echo "=== V2_DONE count=$(ls "$OUT" | wc -l) $(date) ==="
python3 sprite3d-pipeline/prep_banana_sprites.py "$OUT"
