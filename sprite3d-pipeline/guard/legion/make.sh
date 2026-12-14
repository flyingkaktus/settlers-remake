#!/bin/bash
set -eu
cd "$(dirname "$0")"
source .venv/bin/activate
export OPENBLAS_NUM_THREADS=1
python reconstruct.py
python polish.py
bash render.sh
python verify.py
