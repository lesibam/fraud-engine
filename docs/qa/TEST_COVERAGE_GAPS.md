# Test Coverage Gaps

| # | Gap | Risk | Recommended closure |
|---|---|---|---|
| G-1 | Secure-profile auth not re-executed live in this run (unit/IT + prior live evidence only) | Auth regressions in real IdP wiring could ship undetected | Live secure smoke in target-like env (Keycloak realm + PKCE + service client) as a release gate |
| G-2 | No CVE/dependency scan configured (`dependency-check` absent) | Known-vulnerable transitive deps undetected | Add OWASP dependency-check to CI (pinned, fail on HIGH+) |
| G-3 | Rule-exception isolation not injectable live (FUNC-13) | Partial-evaluation decision behaviour rests on unit tests only | Fault-injection test rule in a dedicated QA profile (test-only bean that throws), assert Errored + fail-open decision |
| G-4 | DB outage / pool-exhaustion failure modes blocked by safety rules | Recovery behaviour unverified | Isolated QA stack with approved fault injection (kill DB, pause, latency) |
| G-5 | ML model behaviour with a real artifact: prediction validity, non-finite outputs, timeouts, SHADOW→ACTIVE effect | No production model exists yet by design (synthetic demo only) | When first real model lands: contract tests vs golden feature vectors, timeout/non-finite probes, shadow-vs-rules decision diff report |
| G-6 | Train/test leakage & metrics for ML pipeline | Pipeline verified on synthetic data only; no labels yet | Re-run `tools/ml` on matured labels; publish precision/recall/FPR/FNR/confusion vs rule baseline |
| G-7 | Performance at production data volumes / agreed SLA | QA-D7 degradation; no TPS target agreed | Tune history queries → **done** `ef33c2f` (DESC+LIMIT; dev-DB query 306 ms → 10 ms); re-baseline on production-like dataset, agree SLOs (see OBSERVABILITY plan) — still open |
| G-8 | Playwright HTML report/traces not configured locally (CI uploads artefacts) | Failure forensics weaker locally | Enable html reporter + trace retention in playwright config |
| G-9 | Multi-instance load on target hardware (only dev-VM paired run: no gain, DB-bound) | Scaling expectations unproven at prod size | Re-run paired steady test on target-sized infra after QA-D7 fix |
| G-10 | Long-soak (hours) + restart-during-load | Memory/GC behaviour over days unknown | 24 h soak with steady load + rolling restarts in staging |
