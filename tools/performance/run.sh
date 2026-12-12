#!/usr/bin/env bash
# Run a k6 performance script against a running fraud-engine instance.
# Usage:
#   ./run.sh evaluations.js [smoke|load|stress]
#   ./run.sh flags-read.js  [smoke|load]
# Env: BASE_URL (default http://localhost:10080 native, http://host.docker.internal:10080 in Docker), SCENARIO
set -euo pipefail
cd "$(dirname "$0")"

SCRIPT="${1:?usage: run.sh <script.js> [scenario]}"
SCENARIO="${2:-${SCENARIO:-smoke}}"
export SCENARIO

if command -v k6 >/dev/null 2>&1; then
  exec k6 run "$SCRIPT"
else
  echo "k6 not on PATH — using grafana/k6 docker image" >&2
  exec docker run --rm \
    -v "$PWD":/work -w /work \
    -e BASE_URL="${BASE_URL:-http://host.docker.internal:10080}" \
    -e SCENARIO="$SCENARIO" \
    grafana/k6 run "$SCRIPT"
fi
