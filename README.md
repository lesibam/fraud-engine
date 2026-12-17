# Fraud Rule Engine

A production-shaped fraud rule engine: it consumes categorized transaction events from Kafka,
evaluates versioned rules against each one, persists an explainable evaluation result, and exposes
that result over a read API. Every flag records which rule fired, why, and with what evidence;
new rules can run in shadow (dry-run) mode before they affect decisions.

## Quickstart (< 5 minutes)

Prerequisite: JDK 25 and Docker.

```bash
export JAVA_HOME=$(brew --prefix openjdk@25)/libexec/openjdk.jdk/Contents/Home   # macOS/Homebrew
docker compose up -d --wait          # Postgres 17 + Kafka 4 (KRaft) + Kafka UI on :10089
mvn spring-boot:run -Dspring-boot.run.profiles=local
curl localhost:11080/actuator/health  # {"status":"UP",...}
```

**Fully containerised alternative** — the Compose `app` service builds the layered
image from `./Dockerfile` and runs everything in Docker (the `docker` Spring profile
points the app at the internal Postgres/Kafka listener; Ollama's analyst endpoint uses
`http://ollama:11434` container-to-container):

```bash
docker compose up -d --build --wait   # infra + app, UI on http://localhost:11080
docker compose --profile ai up -d ollama ollama-init   # optional local LLM
```

Don't run both the host jar and the container app at once (both want 11080); the
run-e2e script detects and reuses whichever instance is already healthy.

Open `http://localhost:11080/` for the operator UI (live flags, rule toggles, test a transaction).
All host ports default into the 10000–19999 range (app 11080, Postgres 15432, Kafka 19092,
Kafka UI 10089, Keycloak 18180). Remap Postgres with e.g. `POSTGRES_PORT=15433 docker compose up -d --wait`
(the app picks the same port up via `POSTGRES_PORT` in its datasource URL).

**Resource budget** (`compose.yaml`): services carry lean caps so the stack fits a small
dev VM — Postgres 256m/1 cpu (tuned `shared_buffers=32MB`, `max_connections=50`), Kafka
768m/2 cpu (heap `-Xmx512m`, 2 network/IO threads, 64MB segments, 24h retention),
Kafka UI 384m, Keycloak 768m (profile `secure`), Ollama 1280m/2 cpu (profile `ai`, one
model, ctx 2048), one-shot init jobs 128m. Nominal worst case with everything up is
~3.1 GiB; on a ~4 GiB VM, stop Kafka UI/Keycloak when idle. Measured idle after tuning:
Postgres ~18 MiB, Kafka ~320 MiB.

## Architecture

Hexagonal layers in one Maven module, enforced by ArchUnit (`domain` → pure Java only;
`application` → use cases/engine, no framework; `adapter.in/out`; `config` wiring only):

```mermaid
flowchart LR
    subgraph CFG["config — wiring only"]
        W["RuleEngineConfig · SecurityConfig · KafkaConfig"]
    end
    subgraph IN["adapter.in"]
        KIN["Kafka listener<br/>fraud.transactions.categorized.v1"]
        REST["REST API /api/v1<br/>operator UI"]
    end
    subgraph APP["application — use cases + engine"]
        UC["Evaluate · Replay · Outcomes"]
        ENG["RuleEngineImpl<br/>history loaded once"]
    end
    subgraph DOM["domain — pure Java"]
        RULES["8 code rules + declarative YAML rules"]
        SNAP["Immutable history snapshot"]
    end
    subgraph OUT["adapter.out"]
        PG[("PostgreSQL<br/>evaluations · flags · outbox")]
        KOUT["Flag publisher<br/>fraud.flags.raised.v1"]
        ML["ONNX scorer · LLM analyst<br/>(optional, off by default)"]
    end
    W --> KIN & REST & OUT
    KIN --> UC
    REST --> UC
    UC --> ENG --> RULES
    ENG --> SNAP
    UC --> PG
    PG -.->|"outbox relay"| KOUT
    ENG -.-> ML
```

Key decisions (see ADRs): rules are pure functions over an immutable history snapshot; rules
declare the signals they need and history is loaded once; a throwing rule is recorded as
`Errored`, never fatal; idempotency is enforced by a database primary key, not memory;
all windows use event time.

## The 8 rules

| Rule | Signals | Catches |
|---|---|---|
| `amount-threshold` | — | Amount above the per-currency ceiling |
| `velocity-count` | recent transactions | Burst of transactions in a short window |
| `velocity-amount` | recent transactions | Spend velocity in a window |
| `impossible-travel` | last location | Country change faster than feasible travel time |
| `spending-spike` | baseline stats | Amount far above the customer's median |
| `new-merchant-high-value` | merchant history | First high-value transaction with a new merchant |
| `blocklist` | — | Blocklisted merchant, country or MCC |
| `structuring` | recent transactions | Many transactions just under a reporting threshold |

### How detection works, in plain English

Every payment is checked against the rules above. Each rule that spots its pattern
adds risk points (capped at 100 total) and records exactly what it saw; under 30 points
the payment is **allowed**, 30–69 goes to **review**, and 70+ is **blocked**. One
exception (AUD-02): an ACTIVE `blocklist` hit is a mandatory control and forces
**blocked** regardless of points (configurable via
`fraud.engine.decision.mandatory-block-rule-ids`). Lone weak signals below 30 points
(velocity bursts, first-time-merchant) therefore allow on their own — deliberate
policy, documented in `docs/rules-guide.md` (AUD-06). Repeat alerts for the same
customer+rule are suppressed for one hour by default (AUD-06 cooldown). Points are
not a verdict — most reviews end with the payment going through, and every decision can
be explained rule-by-rule. New or retuned rules run in **shadow mode** first (they record
what they *would* have done without affecting payments) until their real-world false-alarm
rate is acceptable.

The full non-technical walkthrough — what each rule looks for, everyday examples, a worked
story, and what happens when you're declined — is in
**[docs/rules-guide.md](docs/rules-guide.md)**.

## Adding a ninth rule

27 rules are seeded in total: the 8 code rules above plus 19 declarative YAML rules
(10 catalogue-adoption, 5 auth-signal Phase B1, 4 cross-customer Phase B2/C — all
disabled/SHADOW until measured; see `docs/RULE_CATALOGUE_GAP_ANALYSIS.md`).

**Quick path — declarative YAML** (no Java): add an entry to
`src/main/resources/declarative-rules.yaml` (condition tree over named facts:
amount, hour, velocity counts/sums, merchant familiarity, median ratios, structuring
bands, auth-event counts, merchant-global and device-network aggregates, country
share, …), seed a disabled `rule_definition` row (Flyway), restart, then enable via the
admin API. Thresholds can reference `rule_definition.params` (`param:`) for no-redeploy
tuning. Full reference: [docs/DECLARATIVE_RULES.md](docs/DECLARATIVE_RULES.md).

**Full path — code rule** (when facts can't express the logic):

1. Write a `final class …Rule implements FraudRule` in `domain/rules` (pure, params-only thresholds).
2. Register it as a bean in `config/RuleEngineConfig`.
3. Seed a `rule_definition` row (next Flyway migration, or an admin `PUT` after seeding disabled).
4. Add unit tests (fires / not-fires / boundary / insufficient history).
5. Ship it in `SHADOW` mode, watch `GET /api/v1/stats/rule-hits`, then flip to `ACTIVE`.

## Shadow mode

`SHADOW` rules are evaluated and their flags persisted (`shadow=true`) but excluded from
`total_score` and the decision. Use them to measure a new/retuned rule against live traffic.

## API (`/api/v1`, RFC 9457 problem+json errors)

| Method | Path | Purpose |
|---|---|---|
| POST | `/evaluations` | Evaluate a transaction synchronously |
| GET | `/evaluations/{transactionId}` | Latest evaluation |
| GET | `/flags` | Search flags (keyset-paginated) |
| GET | `/flags/{flagId}` | One flag with evidence |
| GET | `/customers/{customerId}/risk-summary` | Aggregates over a window |
| GET | `/rules` | Definitions + hit stats |
| PUT | `/rules/{ruleId}` | Enable/disable, mode, params (no redeploy) |
| POST | `/replay` | Re-evaluate a window (`dryRun` supported) |
| GET | `/stats/rule-hits` | Fire rates per rule |

## Keycloak (`secure` profile)

```bash
docker compose --profile secure up -d --wait keycloak   # http://localhost:18180 (admin/admin)
mvn spring-boot:run -Dspring-boot.run.profiles=secure
```

Scopes: `fraud:read`, `fraud:write`, `fraud:admin`. The `local` profile (default) disables auth.

The Keycloak login page itself is themed to match the console (graphite + Rao gold, House of Zod sigil)
via the custom theme in `keycloak/themes/fraud/`, mounted into the Keycloak container and selected as the
realm's `loginTheme` by `tools/scripts/setup-keycloak.sh`.

**Enabling auth locally:** provision first (`tools/scripts/setup-keycloak.sh`, optionally with
`DRU_ZOD_PASSWORD=…` to create the owner account `dru-zod` with all three roles — password via env only,
never committed), then run the app with the `secure` profile
(`java -jar target/fraud-engine-1.0.0-SNAPSHOT.jar --spring.profiles.active=secure`): the UI shows a
**Log in** button and drives the Keycloak PKCE flow; without a token the API returns 401.
(Containerised `secure` mode additionally needs the issuer hostname made consistent between browser and
container — see the production checklist — so the host-run jar is the supported local secure setup.)

## CI pipelines (GitHub Actions)

Build/test/validation only — **no deployment, image publishing, or releases**.
All workflows run with least-privilege `contents: read`; third-party actions are
pinned to full commit SHAs.

| Workflow | Trigger | What it does |
|---|---|---|
| `ci.yml` | push/PR to `main`/`develop`, manual | Temurin JDK 25 + `./mvnw verify` (compile, enforcer, unit + integration tests via Surefire/Failsafe/Testcontainers, JaCoCo ≥90% domain gate); uploads Surefire/Failsafe reports + JaCoCo HTML |
| `e2e.yml` | manual (browser choice: chromium/firefox/webkit), PRs touching UI/adapter-in | Compose Postgres+Kafka, builds & starts the jar, bounded health-check wait, Playwright suite (`tools/e2e`); uploads HTML report + traces/screenshots on failure |
| `performance.yml` | manual only | k6 (`grafana/k6:2.4.0` pinned) against `tools/performance` scripts with scenario input (`smoke`/`load`/`stress`); `local` target boots the stack on the runner, `external` requires an explicit non-production `base_url` (production-looking URLs are rejected); uploads the k6 summary JSON |

No secrets are required by any workflow. To target an external performance
environment later, pass it via the `base_url` input (keep credentials, if ever
needed, in GitHub Secrets/environment variables — never in workflow inputs).

Run manually:

```bash
gh workflow run ci.yml
gh workflow run e2e.yml -f browser=chromium
gh workflow run performance.yml -f script=evaluations.js -f scenario=smoke -f target=local
```

Local equivalents:

```bash
./mvnw verify                                   # all Maven tests (unit + ITs) + coverage gate
./mvnw test                                     # unit/slice tests only
./mvnw test -Dtest=PersistenceAdapterTest       # one class (Testcontainers needs Docker)
(cd tools/e2e && npm ci && npx playwright install chromium && npm test)   # app must be running
(cd tools/performance && ./run.sh evaluations.js smoke)                    # app must be running
```

Troubleshooting: integration/E2E/performance jobs need Docker (Testcontainers /
Compose). On macOS with Rancher Desktop, plain `./mvnw verify` / `mvn clean install`
just works: the `rancher-desktop-macos` Maven profile (auto-activated when
`~/.rd/docker.sock` exists, see `pom.xml`) injects `DOCKER_HOST` and
`TESTCONTAINERS_RYUK_DISABLED=true` into the test JVMs — Testcontainers otherwise
fails with "Could not find a valid Docker environment" because it probes
`/var/run/docker.sock`, which Rancher Desktop doesn't create. Setting those env
vars manually also works and takes precedence in spirit (same values).
If a default port is taken locally, remap it (`POSTGRES_PORT` for Postgres,
`PORT` for the app) consistently for Compose and the app. E2E startup
failures upload `app.log` as an artefact. Artefacts: test reports and JaCoCo
(14 days, CI), Playwright reports/traces (14 days, E2E), k6 summaries (30 days).

## End-to-end run script

`tools/scripts/run-e2e.sh` brings the whole system up (or reuses what's already
running) and smoke-tests it end to end — the fastest "does it all work?" check
after a fresh clone or a big change, and the local equivalent of the CI
pipelines above.

```bash
tools/scripts/run-e2e.sh                      # infra + app + smoke, then stops the app it started
tools/scripts/run-e2e.sh --build              # force a Maven rebuild first
tools/scripts/run-e2e.sh --keep-running       # leave the app up afterwards (UI on :11080)
tools/scripts/run-e2e.sh --down               # also tear down Compose volumes at the end
tools/scripts/run-e2e.sh --skip-kafka         # skip the Kafka produce/idempotency check
```

**How it works**

1. **Prerequisites** — requires Docker (with Compose), `curl`, `python3` (JSON
   assertions), and JDK 25. If your default `java` is older and Homebrew's
   `openjdk@25` exists, the script exports it as `JAVA_HOME` automatically.
2. **Infrastructure** — `docker compose up -d --wait postgres kafka kafka-init`
   (idempotent: already-running containers are reused). Host Postgres port is
   `$POSTGRES_PORT` (default 15432); Kafka topic creation is handled by the
   `kafka-init` service in `compose.yaml`.
3. **Build** — uses the existing `target/fraud-engine-1.0.0-SNAPSHOT.jar`; pass
   `--build` to repackage with `./mvnw -DskipTests package` first.
4. **App startup** — if something already answers `GET /actuator/health` on
   `BASE_URL` (default `http://localhost:11080`), it's reused and *never stopped*
   by the script. Otherwise the jar is started (`--spring.profiles.active=local`,
   default) with logs going to `$APP_LOG` (default `$TMPDIR/fraud-engine-app.log`)
   and the script polls the health endpoint with a bounded budget
   (`APP_WAIT_SECONDS`, default 120) — no fixed sleeps. Startup failure dumps
   the log tail and exits non-zero.
5. **Smoke checks** (any failure exits 1 immediately):
   health is `UP` → benign REST evaluation is `ALLOW` → flagged evaluation
   (KP + 30,000 ZAR) is `BLOCK` with a blocklist flag → flags search finds it →
   `GET /flags/{id}` returns it → `GET /rules` lists ≥8 rules → a real Kafka
   event keyed by `customerId` is evaluated exactly once even when produced
   twice (duplicate `eventId`) → operator UI page serves the three panels →
   Prometheus exposes `fraud_rule_evaluations` and `fraud_evaluation_duration`.
6. **Cleanup (trap on exit)** — stops the app *only if the script started it*
   (unless `--keep-running`), removes its temp dir, and leaves infrastructure
   running unless `--down` (`docker compose down -v`) was passed.

Env vars: `BASE_URL`, `POSTGRES_PORT`, `DB_URL` (overrides the derived JDBC URL),
`APP_PROFILE`, `APP_WAIT_SECONDS`, `KAFKA_WAIT_SECONDS` (default 45), `APP_LOG`.
Typical problems it surfaces clearly: port 15432/11080 already bound by something
else (set `POSTGRES_PORT`, or stop/reuse on `BASE_URL`), Docker daemon down,
wrong JDK (`JAVA_HOME` must point at 25). Exit code 0 = all checks passed.

## Upstream event contract

The engine consumes categorized transactions from Kafka topic
`fraud.transactions.categorized.v1`, **keyed by `customerId`** (load-bearing: it keeps one
customer's events ordered on a single partition, which the velocity rules depend on).
The payload contract is formalized in
[`tools/upstream/transaction-event.v1.schema.json`](tools/upstream/transaction-event.v1.schema.json):
`amount` is a decimal **string**, `occurredAt` is event time, `schemaVersion` must be `1`,
and `eventId` is the producer's idempotency key (redelivery is processed exactly once).
Payloads that fail validation are routed to `fraud.transactions.categorized.v1.dlt`
without stalling the partition. A real upstream categorization service only has to
publish to that topic/key/schema — the engine side needs no changes (topic names are
configurable via `fraud.kafka.*`). Flag notifications go out on
`fraud.flags.raised.v1`, also keyed by `customerId`, with an `idempotency-key` header
carrying the `evaluationId`.

## Mock producer

`tools/mock-producer/` generates realistic events (including injected velocity-burst,
impossible-travel and structuring patterns). See its README. The same patterns are also
available in-app via the `mock-producer` profile (rate/customers via
`fraud.mock-producer.*`): `--spring.profiles.active=local,mock-producer`.

## AI/ML extension (staged, OFF by default)

The deterministic engine is unchanged when AI is off: **ML mode `OFF` means no model is
invoked and decisions are byte-for-byte the rules-only behaviour.** Stages land
incrementally behind ports, per the staged roadmap:

| Stage | Status | What |
|---|---|---|
| 1 Outcome capture | ✅ implemented | `POST/GET /api/v1/fraud/evaluations/{id}/outcome` (+history), append-only audit trail, UI panel, rule-performance reporting (`GET /api/v1/fraud/rules/performance`) |
| 2 Feature extraction | ✅ implemented | Versioned `fraud-features-v1` contract (`FraudFeatureVector`), event-time-correct extractor reusing the history snapshot, historical export at `GET /api/v1/fraud/ml/feature-export` |
| 3 Offline GBM pilot | ✅ pipeline implemented, awaiting labels | `tools/ml` (export → LightGBM train → ONNX via onnxmltools → metrics vs rule baseline, chronological split, insufficient-data guards). Verified end-to-end on synthetic data and with the Java scorer consuming the artifact in SHADOW; a *real* model still waits for accumulated mature outcomes |
| 4 ML adapter | ✅ plumbing (no artifact) | `ModelScorerPort` + ONNX Runtime adapter (`adapter.out.ml`); loads `fraud.ai.ml.model-path` at startup, rejects schema/version mismatches, enforces timeout, fail-open. No model ships in this repo yet — SHADOW mode therefore records nothing until an artifact is configured |
| 5 Decision integration | ✅ policy implemented, gated OFF | `DecisionAggregator`: rules keep blocking authority; ML only adjusts inside the REVIEW band (configurable) using calibrated combination — never additive. My `ACTIVE` requires offline validation first |
| 6 Analyst copilot | ✅ adapter (disabled by default) | Spring AI `ChatClient` adapter behind `AnalystAssistantPort`, structured `FraudCaseSummary` output, persisted separately from decisions; `POST /api/v1/fraud/evaluations/{id}/analyst-summary` → 503 while disabled. Advisory only — cannot change decisions; prompt-injection-guarded system prompt. Provider selectable: native Ollama (default) or OpenAI (incl. Ollama's OpenAI-compatible endpoint) — see below |
| 7 Adaptive anomaly | ⏳ port defined | `AnomalyScorerPort` + disabled stub; statistical/multivariate baselines after labels exist |

**Operating modes** are independent for ML (`OFF`/`SHADOW`/`ACTIVE`) and the analyst
assistant (on/off). Runtime control is through the versioned DB store exposed at
`GET|PUT /api/v1/admin/ai-config` (`fraud:admin` scope; every change is persisted with
actor + monotonically increasing `scoringConfigurationVersion` and swapped atomically —
an in-flight evaluation always sees one snapshot; rollback = PUT the previous values).
Deployment defaults live under `fraud.ai.*` in `application.yaml` (all off;
`OPENAI_API_KEY` is only read when the analyst is enabled — a dummy default keeps
Spring AI auto-configuration inert otherwise).

**Versioning/replay:** ML scores + the exact feature snapshot are persisted per evaluation
(`ml_score` table) with model/feature-schema/scoring-config versions — but only when ML
actually scored. With ML `OFF` no row is written and evaluations carry no ML imprint,
preserving exact backward compatibility. SHADOW scores never affect decisions.

### Analyst provider: Ollama (local) or OpenAI

The analyst assistant talks to an LLM through Spring AI. Two providers are wired —
`fraud.ai.analyst.provider` (`OPENAI`|`OLLAMA`, env `FRAUD_AI_PROVIDER`, default
`OLLAMA`) selects the `ChatModel` bean (`ollamaChatModel` / `openAiChatModel`); both
starters are on the classpath but only the selected one's bean is used, and neither is
invoked while the analyst is disabled.

**Ports (the whole point of this section):** Ollama listens on **11434 inside its
container**; Compose publishes it on the host as **11435** (`127.0.0.1:11435:11434`),
so a default Ollama install on the same host (11434) doesn't clash. Host port 11434 is
never required by this project.

```bash
docker compose --profile ai up -d ollama ollama-init   # init pulls ${OLLAMA_MODEL:-llama3.2:1b-instruct-q4_K_M} once
curl localhost:11435/api/tags                          # host-side check (11435, not 11434)
```

Networking depends on where the app runs:

| App location | OpenAI-compatible base-url (`AI_BASE_URL`) | Native Ollama base-url (`OLLAMA_BASE_URL`) |
|---|---|---|
| On the host (`java -jar`, IDE) | `http://localhost:11435` (default) | `http://localhost:11435` (default) |
| In Docker, same Compose network | `http://ollama:11434` | `http://ollama:11434` |

Container-to-container traffic always uses the **internal** port (11434) and the service
name — never the host port. The `ollama-init` service likewise pulls via
`OLLAMA_HOST=http://ollama:11434`. Model lifecycle is owned by that init service:
`spring.ai.ollama.init.pull-model-strategy: NEVER`, so app startup never blocks on or
requires Ollama. To use real OpenAI instead: `FRAUD_AI_PROVIDER=OPENAI`,
`OPENAI_API_KEY=…`, `AI_BASE_URL=https://api.openai.com`.

Then enable the analyst (runtime toggle, no restart):

```bash
curl -X PUT localhost:11080/api/v1/admin/ai-config \
  -H 'Content-Type: application/json' -d '{"analystEnabled":true}'
curl -X POST localhost:11080/api/v1/fraud/evaluations/<evaluationId>/analyst-summary
```

## Observability & bank-wide integration

```bash
docker compose --profile observability up -d --wait prometheus grafana loki alloy alertmanager app
# Prometheus :19090 (targets UP) · Grafana :13000 (Fraud dashboard) · Loki :13100 · Alertmanager :19093
```

Every REST call / Kafka record carries `X-Correlation-Id` (+ W3C `traceparent`), echoed in
logs, `problem+json`, and outbound flag headers (CloudEvents `ce-*`) — one id joins bank
logs to engine logs. Contracts for other bank systems live in `contracts/` (OpenAPI +
AsyncAPI); onboarding rules in `docs/INTEGRATION_GUIDE.md`; SLOs and the implementation plan in
`docs/OBSERVABILITY_AND_INTEGRATION_PLAN.md`; alert→action steps in `docs/RUNBOOK.md`.

## Design records

[0001](docs/adr/0001-rule-engine-design.md) · [0002](docs/adr/0002-single-module.md) ·
[0003](docs/adr/0003-retention.md) · [0004](docs/adr/0004-flag-publishing.md) ·
[0005](docs/adr/0005-rule-discovery.md) · [0006](docs/adr/0006-pii-logging.md) ·
[0007](docs/adr/0007-ai-ml-extension.md)
· Build plan: [docs/PLAN.md](docs/PLAN.md)

## Production readiness checklist

Current status (see "Known limitations" below for detail): **production-lite ready**
(single-node pilot with rotated secrets, live-proven secure mode/TLS, fault-injection
and soak evidence — see `docs/qa/PRODUCTION_LITE_REPORT.md`); **not yet production-ready
for internet-facing, decision-authoritative use** (HA Postgres/Kafka, real certs,
central monitoring, legal retention sign-off still open).

- [x] Deterministic core, idempotency, DLT, outbox, replay, shadow mode, outcome capture
- [x] Tests: unit + Testcontainers ITs + Playwright E2E + k6; CI (build/test/coverage gates), ≥90% domain coverage
- [x] Loopback-only data-plane ports in Compose; lean per-service resource limits
- [x] Per-IP rate limiting on `/api/v1/**` (429 + `Retry-After`); actuator metrics require `fraud:read` under `secure`
- [x] Layered Dockerfile (build + boot verified locally and in CI) — deploy `./mvnw package` jar or the image; secrets via env (`DB_PASSWORD`, `KEYCLOAK_ADMIN_PASSWORD`, `OPENAI_API_KEY`…) with dev-only defaults that **must be overridden** outside local dev
- [x] **TLS mechanism** — optional app-level TLS (`SSL_ENABLED=true` + PKCS12 keystore env) verified with a self-signed cert; production still needs real certs, ideally terminated at a reverse proxy/ingress
- [x] **Live Keycloak validation** — real realm/client/users provisioned by `tools/scripts/setup-keycloak.sh`; verified live: anonymous 401 (incl. Prometheus), reader 403 on writes, writer 200 on outcome/evaluations, admin 200 on AI-config. Note: scopes must be **optional** client scopes (default scopes grant everything to everyone)
- [x] **Backup/restore scripts** — `tools/scripts/backup.sh` + `restore.sh` verified by round-trip into a scratch DB (84k evaluations). Still needed for production: managed PITR/WAL archiving + off-site copies and scheduled drills; Postgres remains a single primary (use managed HA), Kafka RF=1 single broker (use 3-broker RF≥3 or managed)
- [x] **Alerting/dashboards/runbooks + remote logging** — Compose `observability` profile (Prometheus/Grafana/Loki/Alloy/Alertmanager): `fraud.*` metrics incl. outbox backlog/age, Kafka ingest & DLT counters; JSON logs ship file→Loki with `correlationId`/`traceparent` propagated REST↔Kafka; SLOs + runbook in `docs/OBSERVABILITY_AND_INTEGRATION_PLAN.md` / `docs/RUNBOOK.md`. Bank side still supplies: central Prometheus/Grafana/Loki endpoints, Alertmanager receivers, OTLP collector (env switches documented in the plan). Bank-wide contracts: `contracts/openapi.yaml` + `contracts/asyncapi.yaml` + `docs/INTEGRATION_GUIDE.md`
- [x] **Secret rotation (production-lite)** — Postgres/Keycloak/Grafana passwords rotated live (no data loss), persisted only in gitignored `.env.production-lite` via `--env-file`; old dev defaults verified rejected (see `docs/qa/PRODUCTION_LITE_REPORT.md` §1)
- [x] **Fault injection** — broken-rule fail-open, DB pause (atomic, no partials), Kafka pause (lag → 0) executed live (`PRODUCTION_LITE_REPORT.md` §5)
- [x] **Soak-lite + rolling restart** — steady k6 with mid-run container restart: zero failures outside the restart minute, zero lost evaluations; paired-instance re-baseline post-QA-D7 (70.6 req/s aggregate vs 36.7 pre-fix)
- [ ] **Load validation at production scale** — numbers in `tools/performance` are dev-VM baselines; re-run k6 + Kafka drain tests on target-sized infra, multi-instance included
- [ ] **First real ML model** — accumulate mature labels, train via `tools/ml`, shadow-measure a full maturity window before any ACTIVE use
- [ ] **Restore + rollback drills** — DB restore drilled (backup 8.4 s / restore 17.7 s, counts match); jar/image rollback rehearsal and retention period (default 365d) legal/compliance sign-off still open

## Known limitations

**Handled / mitigated**

- **Unbounded table growth** — nightly retention (`RetentionCleanup`): `processed_event`
  and published `flag_outbox` rows older than 7 days are pruned; transactions (with
  cascaded evaluations/flags) older than `fraud.engine.retention.transaction-days`
  (default **365**, env `FRAUD_RETENTION_TRANSACTION_DAYS`, `0` disables) are deleted in
  bounded batches. Trade-off: replay only covers the retention window.
- **Outbound duplicates** — flag publishing is at-least-once via the transactional
  outbox (ADR 0004): a crash between publishing and marking the outbox row (or two
  instances racing the relay) can re-send. **Consumers must dedupe on `evaluationId`**
  (payload field and `idempotency-key` Kafka header) within their retention window.
- **Scale-out of the app tier** — instances are stateless, share one Kafka consumer
  group (scale ≤ partition count, currently 6), and pick up rule changes via the
  30 s registry poll. DB pool size is env-tunable (`DB_POOL_MAX`, `DB_POOL_MIN_IDLE`,
  `DB_POOL_TIMEOUT_MS`).

**Remaining limitations**

- **No declarative partitioning.** The current strategy is retention + indexing
  (ADR 0003). Naive monthly `RANGE` partitioning is *not* a drop-in: Postgres requires
  unique indexes on partitioned tables to include the partition key, which conflicts
  with this schema's `UNIQUE(external_id)` and `UNIQUE(transaction_id, ruleset_version)`
  idempotency keys. Hash partitioning by the id columns would satisfy the constraints
  but gives no time-based pruning. Adopting partitioning means redesigning those keys
  (or accepting the caveat) — deliberately deferred, with retention as the interim answer.
  Note full-window aggregates (e.g. `GET /rules` hit stats) slow down as tables grow.
- **Single database primary, single region.** Read APIs hit the primary; there is no
  read-replica routing or multi-region active-active. In production, run Postgres as a
  managed HA service (Multi-AZ / Patroni) and spread app instances across AZs.
- **Upstream is simulated in this repo.** No real categorization service is included;
  the contract above (`tools/upstream/transaction-event.v1.schema.json`) plus the mock
  producer are the reference implementation to build/point a real producer against.

**Out of scope by design** (per the build guide §1): ML scoring/model serving,
case-management workflow (assignment, queues, SLAs), and multi-tenancy.
