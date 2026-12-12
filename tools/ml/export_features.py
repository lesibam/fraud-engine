#!/usr/bin/env python3
"""Export labeled feature rows from the fraud engine for offline training (Stage 2/3).

Calls GET /api/v1/fraud/ml/feature-export (event-time-correct features + latest outcome).
INCONCLUSIVE outcomes are already excluded engine-side. Output: JSONL, one row per
evaluation: {evaluationId, transactionId, eventTime, decision, ruleScore, outcome, features}.

Usage:
  python3 export_features.py --from 2026-11-01T00:00:00Z --to 2026-12-12T00:00:00Z \
      --base-url http://localhost:11080 --out data/dataset.jsonl [--limit 5000]

Exit codes: 0 ok (even if zero rows — a warning is printed), 2 on HTTP/transport errors.
"""
import argparse
import json
import sys
import urllib.request
import urllib.error
import urllib.parse
from pathlib import Path


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--base-url", default="http://localhost:11080")
    ap.add_argument("--from", dest="from_ts", required=True, help="ISO-8601 start (inclusive)")
    ap.add_argument("--to", dest="to_ts", required=True, help="ISO-8601 end (inclusive)")
    ap.add_argument("--limit", type=int, default=5000)
    ap.add_argument("--out", default="data/dataset.jsonl")
    args = ap.parse_args()

    qs = urllib.parse.urlencode({"from": args.from_ts, "to": args.to_ts, "limit": args.limit})
    url = f"{args.base_url.rstrip('/')}/api/v1/fraud/ml/feature-export?{qs}"
    print(f"GET {url}")
    try:
        with urllib.request.urlopen(url, timeout=300) as resp:
            rows = json.load(resp)
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as e:
        print(f"export failed: {e}", file=sys.stderr)
        return 2

    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open("w") as fh:
        for row in rows:
            fh.write(json.dumps(row) + "\n")
    counts = {}
    for row in rows:
        counts[row.get("outcome", "?")] = counts.get(row.get("outcome", "?"), 0) + 1
    print(f"wrote {len(rows)} rows to {out}  outcomes={counts}")
    if len(rows) < 100:
        print("WARNING: very few labeled rows — training needs substantially more "
              "(see README: mature labels, both classes).", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
