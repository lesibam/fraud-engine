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
curl localhost:10080/actuator/health  # {"status":"UP",...}
```

Open `http://localhost:10080/` for the operator UI (live flags, rule toggles, test a transaction).
All host ports default into the 10000–19999 range (app 10080, Postgres 15432, Kafka 19092,
Kafka UI 10089, Keycloak 18180). Remap Postgres with e.g. `POSTGRES_PORT=15433 docker compose up -d --wait`
(the app picks the same port up via `POSTGRES_PORT` in its datasource URL).

## Architecture

Hexagonal layers in one Maven module, enforced by ArchUnit (`domain` → pure Java only;
`application` → use cases/engine, no framework; `adapter.in/out`; `config` wiring only):

```
config ──► adapter.in (kafka·rest·ui) ──► application ──► domain
        └─► adapter.out (persistence) ──┘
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

## Adding a ninth rule

1. Write a `final class …Rule implements FraudRule` in `domain/rules` (pure, params-only thresholds).
2. Register it as a bean in `config/RuleEngineConfig`.
3. Seed a `rule_definition` row (new Flyway V3 or an admin `PUT` after seeding disabled).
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
tools/scripts/run-e2e.sh --keep-running       # leave the app up afterwards (UI on :10080)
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
   `BASE_URL` (default `http://localhost:10080`), it's reused and *never stopped*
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
Typical problems it surfaces clearly: port 15432/10080 already bound by something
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

## Design records

[0001](docs/adr/0001-rule-engine-design.md) · [0002](docs/adr/0002-single-module.md) ·
[0003](docs/adr/0003-retention.md) · [0004](docs/adr/0004-flag-publishing.md) ·
[0005](docs/adr/0005-rule-discovery.md) · [0006](docs/adr/0006-pii-logging.md)
· Build plan: [docs/PLAN.md](docs/PLAN.md)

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
