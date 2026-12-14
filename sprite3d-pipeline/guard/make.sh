#!/bin/bash
set -eu
cd "$(dirname "$0")"
blender -b --factory-startup "$PWD/Aurelius.blend" -t 8 --python-exit-code 1 -P "$PWD/render_sprites.py" -- "$@"
python3 compare.py
