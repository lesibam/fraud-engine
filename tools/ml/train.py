#!/usr/bin/env python3
"""Train the Stage-3 GBM fraud model offline and export it as ONNX (Stage 4 artifact).

Input: JSONL rows from export_features.py (or --synthetic N for a mechanics demo with
CLEARLY SYNTHETIC data — never a production model). Chronological split, LightGBM with
class weighting, rule-score baseline comparison, calibration check, ONNX export via
onnxmltools, and an onnxruntime self-check of the exported artifact.

Outputs (in --out-dir, default artifacts/):
  model.onnx       the GBM artifact (deploy via fraud.ai.ml.model-path)
  metrics.json     validation metrics vs the deterministic rule-score baseline
  model_meta.json  version/schema/dataset provenance for the model registry

Exit codes: 0 ok; 2 insufficient/invalid data (nothing deployed — see metrics.json);
3 ONNX conversion/self-check failure.
"""
import argparse
import json
import subprocess
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import numpy as np

# Must match FraudFeatureVector.FEATURE_NAMES_V1 exactly (domain contract).
FEATURE_NAMES = [
    "amount_vs_median", "amount_deviation", "velocity_count_1h", "velocity_sum_1h",
    "velocity_count_24h", "velocity_sum_24h", "merchant_novelty", "location_deviation",
    "travel_speed", "hour_deviation", "device_novelty", "rule_score", "rule_count",
]
SCHEMA_VERSION = "fraud-features-v1"


def load_rows(path: Path):
    rows = [json.loads(line) for line in path.read_text().splitlines() if line.strip()]
    return rows


def synthetic_rows(n: int, seed: int) -> list[dict]:
    """Demo-only data with a known signal. NEVER train a deployable model on this."""
    rng = np.random.default_rng(seed)
    base = datetime(2026, 1, 1, tzinfo=timezone.utc)
    rows = []
    for i in range(n):
        amount_vs_median = float(np.exp(rng.normal(0, 0.7)))
        velocity = int(rng.poisson(2))
        novelty_merchant = int(rng.random() < 0.3)
        travel = float(np.exp(rng.normal(-1, 0.5))) if rng.random() < 0.2 else 0.0
        logit = -3.2 + 1.1 * np.log1p(amount_vs_median) + 0.35 * velocity + 0.9 * novelty_merchant + 1.4 * travel
        p_fraud = 1 / (1 + np.exp(-logit))
        label = int(rng.random() < p_fraud)
        rule_score = int(min(100, max(0, (amount_vs_median > 3) * 35 + (velocity > 5) * 25 + novelty_merchant * 20)))
        rows.append({
            "evaluationId": f"synthetic-{i}",
            "transactionId": f"synthetic-tx-{i}",
            "eventTime": (base + timedelta(hours=int(i * 2))).isoformat().replace("+00:00", "Z"),
            "decision": "BLOCK" if rule_score >= 70 else ("REVIEW" if rule_score >= 30 else "ALLOW"),
            "ruleScore": rule_score,
            "outcome": "CONFIRMED_FRAUD" if label else "LEGITIMATE",
            "featureSchemaVersion": SCHEMA_VERSION,
            "features": {
                "amount_vs_median": amount_vs_median,
                "amount_deviation": amount_vs_median - 1,
                "velocity_count_1h": float(velocity + 1),
                "velocity_sum_1h": float((velocity + 1) * 120),
                "velocity_count_24h": float(velocity + 1),
                "velocity_sum_24h": float((velocity + 1) * 120),
                "merchant_novelty": float(novelty_merchant),
                "location_deviation": 1.0 if travel > 0 else 0.0,
                "travel_speed": travel,
                "hour_deviation": float(rng.random() < 0.3),
                "device_novelty": float(rng.random() < 0.4),
                "rule_score": float(rule_score),
                "rule_count": float(int(rule_score > 0) + novelty_merchant),
            },
        })
    return rows


def matrix(rows):
    X = np.array([[float(r.get("features", {}).get(name, np.nan)) for name in FEATURE_NAMES] for r in rows], dtype=np.float64)
    y = np.array([1 if r["outcome"] == "CONFIRMED_FRAUD" else 0 for r in rows], dtype=int)
    return X, y


def precision_at_k(y_true, scores, frac=0.05):
    k = max(1, int(len(y_true) * frac))
    idx = np.argsort(-scores)[:k]
    return float(y_true[idx].mean()), k


def recall_at_precision(y_true, scores, min_precision=0.90):
    order = np.argsort(-scores)
    y_sorted = y_true[order]
    tp = np.cumsum(y_sorted)
    precision_curve = tp / np.arange(1, len(y_sorted) + 1)
    ok = np.where(precision_curve >= min_precision)[0]
    if len(ok) == 0 or y_true.sum() == 0:
        return {"threshold": None, "recall": 0.0, "precision": None}
    k = int(ok.max()) + 1
    return {"threshold": float(scores[order][k - 1]), "recall": float(tp[k - 1] / y_true.sum()),
            "precision": float(precision_curve[k - 1])}


def expected_calibration_error(y_true, probs, bins=10):
    ece = 0.0
    for lo in np.linspace(0, 1, bins, endpoint=False):
        hi = lo + 1 / bins
        mask = (probs >= lo) & (probs < hi if hi < 1 else probs <= hi)
        if mask.sum() > 0:
            ece += mask.mean() * abs(probs[mask].mean() - y_true[mask].mean())
    return float(ece)


def evaluate_block(y_true, scores):
    from sklearn.metrics import average_precision_score, roc_auc_score
    p_at_k, k = precision_at_k(y_true, scores)
    return {
        "auc": float(roc_auc_score(y_true, scores)) if len(set(y_true)) == 2 else None,
        "average_precision": float(average_precision_score(y_true, scores)),
        "precision_at_top_5pct": p_at_k,
        "precision_at_k": k,
        "recall_at_precision_0.90": recall_at_precision(y_true, scores),
        "ece": expected_calibration_error(y_true, np.clip(scores, 0, 1)) if scores.min() >= 0 and scores.max() <= 1 else None,
    }


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--input", default="data/dataset.jsonl")
    ap.add_argument("--out-dir", default="artifacts")
    ap.add_argument("--version", default=None, help="model version (default gbm-<utcdate>-<gitsha7>)")
    ap.add_argument("--synthetic", type=int, default=0, help="demo mode: generate N synthetic rows instead of reading --input")
    ap.add_argument("--seed", type=int, default=42)
    ap.add_argument("--min-rows", type=int, default=200)
    args = ap.parse_args()

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    if args.synthetic > 0:
        rows = synthetic_rows(args.synthetic, args.seed)
        synthetic = True
    else:
        rows = load_rows(Path(args.input))
        synthetic = False

    def insufficient(reason):
        report = {
            "status": "insufficient_data", "reason": reason, "synthetic": synthetic,
            "rows": len(rows), "featureSchemaVersion": SCHEMA_VERSION,
            "generatedAt": datetime.now(timezone.utc).isoformat(),
        }
        (out_dir / "metrics.json").write_text(json.dumps(report, indent=2))
        print(f"INSUFFICIENT DATA: {reason} (see {out_dir}/metrics.json)", file=sys.stderr)
        return 2

    labeled = [r for r in rows if r.get("outcome") in ("CONFIRMED_FRAUD", "LEGITIMATE")]
    if len(labeled) < args.min_rows:
        return insufficient(f"only {len(labeled)} labeled rows (min {args.min_rows}) — accumulate outcomes first")
    labeled.sort(key=lambda r: r.get("eventTime", ""))
    X, y = matrix(labeled)
    if len(set(y.tolist())) < 2:
        return insufficient(f"single class in labeled data: {set(y.tolist())}")

    split = int(len(labeled) * 0.8)
    X_train, X_val = X[:split], X[split:]
    y_train, y_val = y[:split], y[split:]
    if len(set(y_train.tolist())) < 2 or len(set(y_val.tolist())) < 2:
        return insufficient("train or validation split is single-class (chronological split needs both classes in both)")

    import lightgbm as lgb

    neg, pos = int((y_train == 0).sum()), int((y_train == 1).sum())
    model = lgb.LGBMClassifier(
        n_estimators=300, learning_rate=0.05, num_leaves=31, max_depth=-1,
        subsample=0.9, colsample_bytree=0.9, reg_lambda=1.0,
        scale_pos_weight=neg / max(1, pos), random_state=args.seed, verbose=-1)
    model.fit(X_train, y_train)

    val_prob = model.predict_proba(X_val)[:, 1]
    rule_scores = X_val[:, FEATURE_NAMES.index("rule_score")] / 100.0
    metrics = {
        "status": "ok", "synthetic": synthetic,
        "train": {"rows": int(split), "confirmed": int(y_train.sum()), "legitimate": int((1 - y_train).sum()),
                  "from": labeled[0].get("eventTime"), "to": labeled[split - 1].get("eventTime")},
        "validation": {"rows": int(len(y_val)), "confirmed": int(y_val.sum()),
                       "legitimate": int((1 - y_val).sum()),
                       "from": labeled[split].get("eventTime"), "to": labeled[-1].get("eventTime")},
        "model": evaluate_block(y_val, val_prob),
        "rule_score_baseline": evaluate_block(y_val, rule_scores),
        "feature_importance": {name: float(imp) for name, imp in zip(FEATURE_NAMES, model.feature_importances_)},
        "featureSchemaVersion": SCHEMA_VERSION,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
    }

    # ONNX export (onnxmltools, zipmap=False -> probabilities as a plain [n,2] tensor the
    # Java OnnxModelScorer consumes) + runtime self-check
    try:
        from onnxmltools.convert import convert_lightgbm
        from onnxmltools.convert.common.data_types import FloatTensorType
        from onnxmltools.utils import save_model

        onnx_model = convert_lightgbm(
            model,
            initial_types=[("input", FloatTensorType([None, len(FEATURE_NAMES)]))],
            target_opset=12,
            zipmap=False,
        )
        onnx_path = out_dir / "model.onnx"
        save_model(onnx_model, str(onnx_path))

        import onnxruntime as ort
        sess = ort.InferenceSession(str(onnx_path), providers=["CPUExecutionProvider"])
        input_name = sess.get_inputs()[0].name
        sample = X_val[:200].astype(np.float32)
        ort_out = sess.run(None, {input_name: sample})
        prob_tensor = next(np.array(o) for o in ort_out if np.array(o).ndim == 2)
        ort_prob = prob_tensor[:, 1]
        lgb_prob = model.predict_proba(sample)[:, 1]
        max_diff = float(np.max(np.abs(ort_prob - lgb_prob))) if len(ort_prob) == len(lgb_prob) else float("inf")
        metrics["onnx_self_check"] = {"rows": int(len(sample)), "max_abs_diff_vs_lightgbm": max_diff}
        if max_diff > 0.1:
            (out_dir / "metrics.json").write_text(json.dumps(metrics, indent=2))
            print(f"ONNX self-check FAILED: max diff {max_diff}", file=sys.stderr)
            return 3
    except Exception as e:
        metrics["onnx_error"] = f"{type(e).__name__}: {e}"
        (out_dir / "metrics.json").write_text(json.dumps(metrics, indent=2))
        print(f"ONNX export failed: {e}", file=sys.stderr)
        return 3

    try:
        git_sha = subprocess.run(["git", "rev-parse", "--short", "HEAD"], capture_output=True, text=True, timeout=10).stdout.strip() or "nogit"
    except Exception:
        git_sha = "nogit"
    version = args.version or f"gbm-{datetime.now(timezone.utc).strftime('%Y%m%d')}-{git_sha}"
    meta = {
        "modelVersion": version,
        "featureSchemaVersion": SCHEMA_VERSION,
        "featureNames": FEATURE_NAMES,
        "artifact": "model.onnx",
        "synthetic": synthetic,
        "trainedAt": metrics["generatedAt"],
        "dataset": {"rows": len(labeled), "confirmed": int(y.sum()), "legitimate": int((1 - y).sum()),
                    "from": labeled[0].get("eventTime"), "to": labeled[-1].get("eventTime")},
        "deploy": "set fraud.ai.ml.model-path to this artifact and fraud.ai.ml.model-version to modelVersion; enable SHADOW first via PUT /api/v1/admin/ai-config",
    }
    (out_dir / "metrics.json").write_text(json.dumps(metrics, indent=2))
    (out_dir / "model_meta.json").write_text(json.dumps(meta, indent=2))
    print(f"model {version} -> {out_dir}/model.onnx")
    print(f"validation AUC model={metrics['model']['auc']} baseline(rule_score)={metrics['rule_score_baseline']['auc']}")
    print(f"precision@top5% model={metrics['model']['precision_at_top_5pct']:.3f} baseline={metrics['rule_score_baseline']['precision_at_top_5pct']:.3f}")
    print(f"ONNX self-check max diff: {metrics['onnx_self_check']['max_abs_diff_vs_lightgbm']}")
    if synthetic:
        print("WARNING: SYNTHETIC demo data — not a deployable model.", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
