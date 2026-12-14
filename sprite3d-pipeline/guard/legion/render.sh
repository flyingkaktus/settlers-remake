#!/bin/bash
set -eu
cd "$(dirname "$0")"
blender -b --factory-startup -t 6 --python-exit-code 1 -P "$PWD/build.py"
blender -b --factory-startup "$PWD/Legionaer.blend" -t 6 --python-exit-code 1 -P "$PWD/check_blend.py"
