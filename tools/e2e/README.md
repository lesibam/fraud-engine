# End-to-end tests (Playwright)

Browser tests for the operator UI (all three panels) plus API-level flows
at `/api/v1`. They run against a **live** fraud-engine instance — there is no
mock server.

## Prerequisites

```bash
# 1. Stack
docker compose up -d --wait        # ports default into 10000-19999; override e.g. POSTGRES_PORT=15433 if taken

# 2. App (from repo root)
mvn -q -DskipTests package
java -jar target/fraud-engine-1.0.0-SNAPSHOT.jar --spring.profiles.active=local
#    (app defaults DB_URL to localhost:$POSTGRES_PORT/fraud, matching Compose)

# 3. Test deps + browser (once)
cd tools/e2e
npm install
npx playwright install chromium
```

If nothing is listening on the base URL, Playwright boots the packaged jar itself
(`webServer` in `playwright.config.ts`, `reuseExistingServer: true` when you
started it manually). `POSTGRES_PORT`/`DB_URL` env vars feed that auto-boot.

## Run

```bash
cd tools/e2e
npm test               # headless, against http://localhost:10080
npm run test:headed    # watch it drive a real browser
E2E_BASE_URL=http://localhost:10080 npm test
npx playwright test tests/operator-ui.spec.ts   # single file
```

## What's covered

| File | Covers |
|---|---|
| `health.spec.ts` | `/actuator/health` UP; Prometheus exposes `fraud.*` meters |
| `operator-ui.spec.ts` | All 3 panels render; live flags table shows a seeded flag and expands its evidence; 8 rule cards with controls |
| `evaluation-form.spec.ts` | "Test a transaction" form: benign → ALLOW, blocklisted+large → BLOCK with reasons |
| `rule-toggle.spec.ts` | UI toggle disables a rule (takes effect immediately, restored after); SHADOW mode persists flags without scoring (restored after) |
| `flags-api.spec.ts` | Keyset pagination over flags: no repeats/gaps; unknown flag → RFC 9457 404 |

Tests use unique customer ids/external ids per run and restore any rule state
they change, so they are safe to re-run against a long-lived dev instance.
Suite runs serially (`workers: 1`) because rule toggles are global.

## Config

`E2E_BASE_URL` (default `http://localhost:10080`), `POSTGRES_PORT` / `DB_URL`
(only for auto-boot), `CI` (switches the reporter).
