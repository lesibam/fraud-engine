# Offline ML training pipeline (Stage 3)

Trains the GBM fraud model **outside** the Java engine and exports it as ONNX for the
`ModelScorerPort` adapter (`adapter.out.ml.OnnxModelScorer`). The engine never trains
online — replayability and determinism (guide D1/D5) require frozen artifacts.

## Prerequisites

- Python ≥ 3.11 (macOS: `brew install python@3.12`). `run_pipeline.sh` creates `.venv`
  and installs `requirements.txt` (numpy/pandas/scikit-learn/lightgbm/onnxmltools ZIPMAP tensor/onnxruntime).
- For real data: a running app with **accumulated outcomes** (Stage 1). Labels must be
  *mature* — chargebacks lag weeks, so only export outcomes older than your label-maturity
  window (e.g. outcomes recorded ≥30 days ago) to avoid teaching "recent = legitimate".

## Run

```bash
cd tools/ml
./run_pipeline.sh --from 2026-11-01T00:00:00Z --to 2026-12-01T00:00:00Z
# or, mechanics demo on synthetic data (NOT deployable):
./run_pipeline.sh --synthetic 2000
```

Steps: `export_features.py` pulls `GET /api/v1/fraud/ml/feature-export` (event-time-correct
features, `INCONCLUSIVE` excluded engine-side) to `data/dataset.jsonl`; `train.py` does a
**chronological** 80/20 split (never random — temporal leakage flatters the model), trains
LightGBM with class weighting, and reports validation metrics **vs the deterministic
rule-score baseline**: AUC, average precision, precision@top-5%, recall at precision ≥ 0.90,
calibration error (ECE), feature importances. It then exports `artifacts/model.onnx`
(onnxmltools ZIPMAP tensor), self-checks it with onnxruntime against LightGBM probabilities, and writes
`artifacts/metrics.json` + `artifacts/model_meta.json` (version, schema, dataset provenance).

Guards: <200 labeled rows, a single class, or a single-class split → exit 2 with an
`insufficient_data` report and **no artifact**. ONNX mismatch >0.1 → exit 3.

## Deploying a trained model (promotion checklist)

1. Review `metrics.json`: model must beat the rule-score baseline on validation
   (precision@k / recall@precision) with acceptable calibration — not just AUC.
2. Copy `model.onnx` somewhere durable; set `FRAUD_AI_MODEL_PATH` and
   `FRAUD_AI_MODEL_VERSION` (env) or `fraud.ai.ml.model-path/model-version` in config, restart.
3. Enable **SHADOW** first: `PUT /api/v1/admin/ai-config {"mlEnabled":true,"mlMode":"SHADOW","modelVersion":"<version>"}`.
   Compare shadow scores vs outcomes over a full label-maturity window.
4. Only then `ACTIVE` (aggregator still only adjusts inside the REVIEW band; hard rules keep
   blocking authority). Rollback = PUT the previous snapshot values.
5. Monitor: `fraud.model.evaluations`/`fraud.model.failures` meters, score distribution,
   and outcome rates vs shadow predictions (drift → retrain).

## Honest limitations

- **Synthetic mode proves mechanics only.** Its metrics are meaningless for detection quality.
- **Selective labels:** outcomes exist mostly for rule-flagged traffic. Periodically have
  analysts review a random sample of ALLOWs, or the model learns to imitate the rules.
- **Contributions:** ONNX runtime GBM gives probabilities without SHAP values (the
  TreeExplainer lives in the training environment); `contributions` are empty until that
  pipeline ships an explainer alongside the model. The persisted feature snapshot still
  enables post-hoc attribution.
- Artifacts/data/reports under `artifacts/` and `data/` are gitignored by design — models
  are versioned by `model_meta.json` + your artifact store, not by this repo.
