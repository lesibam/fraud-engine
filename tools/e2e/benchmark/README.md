# Synthetic fraud benchmark (500 scenarios)

Provenance: generator proposed externally, committed here as `generate_benchmark.py`
(fixed seed `20261214`). Regenerate any time with `python3 generate_benchmark.py`
(writes `financial_fraud_test_pack/`; only `full_dataset.json` + `manifest.json` are
committed — the rest is gitignored regenerable output).

Contents: 500 scenarios × 5 events across 10 families (450 suspicious, 50 BENIGN),
500 customers/accounts/merchants/devices, ZAR amounts, fully fictional entities.

## How the Playwright benchmark spec uses it

`tools/e2e/tests/benchmark.spec.ts` (part of the existing suite):

- **Default sample**: every 10th scenario (50 scenarios, 5/family, ~125 evaluated events).
  `BENCHMARK_FULL=1 npx playwright test tests/benchmark.spec.ts` runs all 500 (~1,250 evaluated events).
- **Event mapping** (engine ingests categorized transactions only): evaluated =
  `card_payment`, `merchant_payment`, `eft_out`, `withdrawal`, `refund`; skipped and
  counted = inbound (`eft_in`, `deposit`, `salary_payment`), `card_decline`, and all
  non-transaction activity (`login`, `profile_change`, `beneficiary_add`, employee events,
  `balance_check`, …). Channel map: pos/branch→`CARD_PRESENT`, online→`CARD_NOT_PRESENT`,
  mobile→`MOBILE_WALLET`. Merchant MCC from the benchmark merchant category; `eft_out`
  payee = beneficiary id as merchant. Customer country from the benchmark profile.
- **Classification**: scenario detected iff any evaluated event returns REVIEW/BLOCK.
  Scenarios with zero evaluable events (all of INSIDER by construction) are reported as
  not-evaluable, never silently counted as misses.
- **Evidence**: confusion matrix + per-family detection + rule fire counts are printed
  and attached to the Playwright report (`benchmark-metrics` attachment).

## Observed baseline (2026-12-14, sampled 50)

Evaluable 45 scenarios (INSIDER 5 excluded), 125 events: **TP16 FN24 FP0 TN5 →
precision 1.00, recall 0.40, FPR 0.00**. Floors asserted in the spec: recall ≥ 0.30,
precision ≥ 0.50 — characterization baselines for these synthetic templates.

Caveats (from the generator's own design): event amounts are sampled randomly, not
crafted per scenario, and labels are template-level ("suspicious family") rather than
per-scenario ground truth. The dataset is suitable for pipeline/integration benchmarking
and coarse classification agreement — **not** for accuracy claims. A meaningful v2 would
craft per-scenario triggering conditions, linked multi-account graphs, realistic customer
baselines, and a hidden ground-truth file for blind testing.
