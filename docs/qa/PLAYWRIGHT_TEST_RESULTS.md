# Playwright Test Results

Suite: `tools/e2e` (existing, reused unchanged). Command: `cd tools/e2e && npm test`.
Configuration: default Playwright (chromium), base URL localhost:11080 via test helpers.

**Result: 17 passed, 0 failed (36.7 s).**

Covered by existing suite: health endpoint UP; Prometheus exposes `fraud.*` meters; operator UI
renders all panels; live flags panel shows a freshly flagged transaction and expands evidence;
flags table paginates forward/back; Detection Lab sliders/gauge/rule explanations; story
playthrough ends BLOCK; AI view stage explorer + live config status; Architecture view diagram;
secure-mode login gate + PKCE flow start; rules panel cards ≥8 with hit rates; rule toggle via UI
stops firing without restart; SHADOW mode flags persist without affecting decision.

Gaps vs this QA scope (covered instead by `tools/e2e/qa-assessment.py`): validation matrix,
boundary values per rule, concurrency/idempotency depth, security probes, DB assertions.
No HTML report produced by default config (`test-results/` empty on success); console output
preserved in execution log. Recommendation: enable `reporter: [['html'],['list']]` in config
and upload traces on failure in CI (e2e.yml already uploads artefacts).
