#!/usr/bin/env bash
# End-to-end offline training pipeline: export labeled features -> train GBM -> ONNX + metrics.
# Usage:
#   ./run_pipeline.sh [--from ISO] [--to ISO] [--synthetic N] [--version gbm-...]
# Real data (default): requires a running app (tools/scripts/run-e2e.sh) and accumulated outcomes.
# Demo: --synthetic 2000 trains on synthetic data to verify the mechanics (NOT deployable).
set -euo pipefail
cd "$(dirname "$0")"

PY="${PYTHON:-python3}"
if [ ! -d .venv ]; then
  echo "creating venv (.venv)..."
  if command -v uv >/dev/null 2>&1; then
    uv venv .venv --python 3.12
    VIRTUAL_ENV="$PWD/.venv" uv pip install -q -r requirements.txt
  else
    "$PY" -m venv .venv
    .venv/bin/pip install -q --upgrade pip
    .venv/bin/pip install -q -r requirements.txt
  fi
fi
PY=.venv/bin/python3

FROM="${FROM:-2026-01-01T00:00:00Z}"
TO="${TO:-$(date -u +%Y-%m-%dT%H:%M:%SZ)}"
SYNTHETIC=0
VERSION=""
EXTRA=()
while [ $# -gt 0 ]; do
  case "$1" in
    --from) FROM="$2"; shift 2 ;;
    --to) TO="$2"; shift 2 ;;
    --synthetic) SYNTHETIC="$2"; shift 2 ;;
    --version) VERSION="$2"; shift 2 ;;
    *) EXTRA+=("$1"); shift ;;
  esac
done

if [ "$SYNTHETIC" -gt 0 ]; then
  exec "$PY" train.py --synthetic "$SYNTHETIC" ${VERSION:+--version "$VERSION"} "${EXTRA[@]}"
fi

"$PY" export_features.py --from "$FROM" --to "$TO" --out data/dataset.jsonl
exec "$PY" train.py --input data/dataset.jsonl ${VERSION:+--version "$VERSION"} "${EXTRA[@]}"
