#!/bin/bash
# usage: run_game2.sh <birdshot|-> <fpshot|-> <autostart:true|false> <logfile>
R=/home/pluto/Dokumente/repos/settlers-remake
BIRD=$1; FPSHOT=$2; AUTO=$3; LOG=$4
exec env SETTLERS_SETTLERS-FOLDER="$R/local-data/s3-ultimate/app" \
  "$R/local-data/jdk/jdk-17.0.19+10/bin/java" \
  -Djsettlers.bird.screenshot="$BIRD" \
  -Djsettlers.fp.screenshot="$FPSHOT" \
  -Djsettlers.fp.autostart=$AUTO \
  -Djsettlers.fp.autostart.frames=240 \
  -Djsettlers.fp.glb="$R/sprite3d-pipeline/output/final/amazon_lumberjack_3d.glb" \
  -Dsettlers.maps="$R/maps/release" \
  -Dsettlers.settlers-folder-version-id=default \
  -jar "$R/jsettlers.main.swing/build/libs/JSettlers.jar" --locale=de_de \
  --map-file="$R/maps/test/productiontest.rmap" --target-time=2 > "$LOG" 2>&1
