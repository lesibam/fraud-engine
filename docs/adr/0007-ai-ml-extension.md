# ADR 0007 — Hybrid AI/ML extension (staged, OFF by default)

## Context
The deterministic rule engine is explainable, replayable and fast (p99 < 50 ms target). Any
ML/generative component must not compromise those properties, and cannot be validated without
labeled outcomes (confirmed fraud vs legitimate), which the engine did not previously record.

## Decision
Staged hybrid architecture (see README "AI/ML extension" for the stage table):
- Stage 1 outcome capture and Stage 2 feature extraction implemented first — genuine labels
  and event-time-correct, versioned features (`fraud-features-v1`) are prerequisites for everything else.
- ML scoring behind `ModelScorerPort` (domain port) with an ONNX Runtime adapter in
  `adapter.out.ml`; Spring AI only in `adapter.out.ai` for the offline analyst copilot.
  Neither domain nor application depends on ONNX/Spring AI/provider SDKs (ArchUnit-enforced).
- Modes: ML OFF/SHADOW/ACTIVE and analyst on/off are independent runtime toggles stored in a
  versioned append-only DB table (`ai_runtime_config`), swapped atomically per evaluation.
  Deployment defaults are all OFF. OFF = no invocation, rules-only decisions.
- Decision aggregation (when ACTIVE, gated): rules keep blocking authority; ML adjusts only
  inside the REVIEW band via a calibrated blend; scorer failure follows the configured
  fail-open/closed policy and is metered, never propagated. Missing score ≠ probability 0.
- Scores + feature snapshots persist in `ml_score` keyed by evaluation (written in the same
  DB transaction), enabling SHADOW-vs-outcome comparison and offline training exports.
- Analyst summaries are structured, validated, persisted separately from decisions, and can
  never modify them; prompts treat evaluation content as untrusted data.

## Consequences
The engine remains fully functional with all AI off (regression-tested). ML cannot be
evaluated honestly until outcomes accumulate — Stage 3 (offline GBM pilot proving lift over
rules on chronological splits) must precede any ACTIVE use. ONNX contributions (SHAP) are
empty until the training pipeline supplies an explainer; the probability + versions are
persisted regardless. Spring AI/OpenAI is an optional runtime adapter: enabling the analyst
requires a real API key, and no LLM call ever occurs on the evaluation path.
