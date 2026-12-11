#!/usr/bin/env bash
# Banana anchor-only rollout:
#  A) generate missing south_west anchors per figure type (sheet method)
#  B) generate all non-SW directions with anchor method
#  C) generate all items with GUI-icon reference
set -u
cd /home/pluto/Dokumente/repos/settlers-remake
FIG=sprite3d-pipeline/output/roman/sprites_figures_dirs
ANCH=sprite3d-pipeline/output/roman/sprites_banana_anchors
ALL=sprite3d-pipeline/output/roman/sprites_banana_anchor_all
mkdir -p "$ANCH" "$ALL"

echo "=== A anchors $(date) ==="
inputs=()
for f in "$FIG"/*_south_west.png; do
  b=$(basename "$f")
  [ -f "$ANCH/$b" ] || inputs+=("$f")
done
echo "missing anchors: ${#inputs[@]}"
if [ ${#inputs[@]} -gt 0 ]; then
  python3 sprite3d-pipeline/upscale_banana.py "${inputs[@]}" \
    --outdir "$ANCH" \
    --sheet-dir sprite3d-pipeline/output/roman/ref_sheets \
    --prep-scale 8 --jobs 2
  cp "$ANCH"/*.png "$ALL"/ 2>/dev/null
fi

echo "=== B figures anchor-only $(date) ==="
inputs=()
for f in "$FIG"/*.png; do
  case "$f" in *_south_west.png) continue;; esac
  inputs+=("$f")
done
python3 sprite3d-pipeline/upscale_banana.py "${inputs[@]}" \
  --outdir "$ALL" \
  --anchor-dir "$ANCH" \
  --prep-scale 8 --jobs 2

echo "=== C items (GUI ref) $(date) ==="
python3 sprite3d-pipeline/upscale_banana.py sprite3d-pipeline/output/roman/sprites_items2/*.png \
  --outdir "$ALL" \
  --ref-dir sprite3d-pipeline/output/roman/sprites_items_gui \
  --prep-scale 8 --jobs 2

echo "=== DONE $(date) count=$(ls "$ALL" | wc -l) ==="
python3 sprite3d-pipeline/prep_banana_sprites.py
