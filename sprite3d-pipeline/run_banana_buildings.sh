#!/usr/bin/env bash
# Banana upscale for all building sprites (36), queued after the figure/item anchor rollout.
# Output: output/roman/sprites_banana_buildings/ (input for later TRELLIS GLB renders)
set -u
cd /home/pluto/Dokumente/repos/settlers-remake
while ! grep -q "=== DONE" /tmp/opencode_banana_anchor_rollout.log 2>/dev/null; do sleep 60; done
echo "=== buildings banana $(date) ==="
mkdir -p sprite3d-pipeline/output/roman/sprites_banana_buildings
cp sprite3d-pipeline/output/roman/sprites_banana_buildings_test/*.png sprite3d-pipeline/output/roman/sprites_banana_buildings/ 2>/dev/null
python3 sprite3d-pipeline/upscale_banana.py sprite3d-pipeline/output/roman/sprites_buildings/*.png \
  --outdir sprite3d-pipeline/output/roman/sprites_banana_buildings \
  --prep-scale 4 --jobs 2
echo "=== BUILDINGS_DONE count=$(ls sprite3d-pipeline/output/roman/sprites_banana_buildings | wc -l) $(date) ==="
