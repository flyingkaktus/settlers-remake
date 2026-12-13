#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

JDK_DIR="$SCRIPT_DIR/local-data/jdk/jdk-17.0.19+10"
FULL_DATA_DIR="$SCRIPT_DIR/local-data/s3-ultimate/app"
DEMO_DATA_DIR="$SCRIPT_DIR/local-data/s3"
DATA_DIR="${JSETTLERS_DATA_DIR:-}"
MAPS_DIR="$SCRIPT_DIR/maps/release"
JAR_FILE="$SCRIPT_DIR/jsettlers.main.swing/build/libs/JSettlers.jar"

find_child_dir() {
	find "$1" -maxdepth 1 -type d -iname "$2" -print -quit 2>/dev/null
}

has_settlers_data() {
	[[ -n "$(find_child_dir "$1" Gfx)" && -n "$(find_child_dir "$1" Snd)" ]]
}

if [[ -z "$DATA_DIR" ]]; then
	if has_settlers_data "$FULL_DATA_DIR"; then
		DATA_DIR="$FULL_DATA_DIR"
	else
		DATA_DIR="$DEMO_DATA_DIR"
	fi
fi

if [[ -n "${JSETTLERS_GFX_VERSION_ID:-}" ]]; then
	GFX_VERSION_ID="$JSETTLERS_GFX_VERSION_ID"
elif [[ "$DATA_DIR" == "$DEMO_DATA_DIR" ]]; then
	GFX_VERSION_ID="-7625624354234896191"
else
	GFX_VERSION_ID="default"
fi

if [[ ! -x "$JDK_DIR/bin/java" ]]; then
	echo "Java not found at: $JDK_DIR/bin/java" >&2
	exit 1
fi

if ! has_settlers_data "$DATA_DIR"; then
	echo "Settlers III data not found at: $DATA_DIR" >&2
	echo "Expected Gfx/GFX and Snd/SND folders below that path." >&2
	exit 1
fi

if [[ ! -f "$JAR_FILE" ]]; then
	echo "JSettlers jar not found at: $JAR_FILE" >&2
	echo "Build it first with: ./gradlew :jsettlers.main.swing:shadowJar" >&2
	exit 1
fi

MODE_ARGS=()
if [[ -n "${JSETTLERS_GRAPHICS_MODE:-}" ]]; then
	# Grafik-Phase beim Start: original (1, Default ohne Variable) | upscaled (2) | glb (3) | glb3d (4)
	MODE_ARGS+=("-Djsettlers.graphics.mode=$JSETTLERS_GRAPHICS_MODE")
fi

exec env \
	JAVA_HOME="$JDK_DIR" \
	PATH="$JDK_DIR/bin:$PATH" \
	SETTLERS_SETTLERS-FOLDER="$DATA_DIR" \
	"$JDK_DIR/bin/java" \
	"${MODE_ARGS[@]}" \
	-Dsettlers.maps="$MAPS_DIR" \
	-Dsettlers.settlers-folder-version-id="$GFX_VERSION_ID" \
	-jar "$JAR_FILE" \
	--locale=de_de \
	"$@"
