# Fraud Rule Engine

> **A production-shaped fraud rule engine** — consumes categorized transaction events from Kafka, evaluates versioned rules against each one, persists an explainable evaluation result, and exposes that result over a read API. Every flag records which rule fired, why, and with what evidence; new rules can run in shadow (dry-run) mode before they affect decisions.

[![Build](https://github.com/lesibam/fraud-engine/actions/workflows/ci.yml/badge.svg)](https://github.com/lesibam/fraud-engine/actions/workflows/ci.yml)
[![Coverage](https://img.shields.io/badge/coverage-domain%2098%25-brightgreen)](https://github.com/lesibam/fraud-engine/actions)
[![Java](https://img.shields.io/badge/Java-25-orange)](https://openjdk.org/projects/jdk/25/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-brightgreen)](https://spring.io/projects/spring-boot)
[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

---

## 📖 Table of Contents

- [About](#about)
- [Features](#features)
- [Architecture](#architecture)
- [Quickstart](#quickstart)
- [Technologies](#technologies)
- [Configuration](#configuration)
- [API Reference](#api-reference)
- [Rules & Detection](#rules--detection)
- [AI/ML Extension](#aiml-extension)
- [Testing](#testing)
- [CI/CD](#cicd)
- [Project Structure](#project-structure)
- [Roadmap](#roadmap)
- [Known Limitations](#known-limitations)
- [Contributing](#contributing)
- [License](#license)
- [Contact](#contact)

---

## 🎯 About

The **Fraud Rule Engine** is the central decisioning platform for real-time and batch fraud detection. It solves the problem of scattered, inconsistent fraud logic across payment channels by centralizing detection into a single, versioned, auditable platform with four integration lanes:

| Lane | Protocol | Use Case |
|------|----------|----------|
| **Stream In** | Kafka | High-volume categorization service streams |
| **Stream Out** | Kafka | Case management & downstream consumers |
| **Sync REST** | HTTPS/JSON | Payment channels, operator UI |
| **Feedback** | HTTPS/JSON | ML training labels, rule performance |

**Why it exists:** Historically, fraud logic lived in payment channels, case tools, and manual queues — leading to inconsistent decisions, no audit trail, slow iteration (weeks for rule changes), and no feedback loop. This engine centralizes all of that with exactly-once guarantees, shadow-mode testing, and full traceability.

**Who it's for:**
- **Payment channels** — real-time fraud decisions (<500ms)
- **Fraud ops analysts** — rule tuning, investigation, analyst AI assistant
- **ML engineers** — labeled feature export for model training
- **Platform operators** — deploy, monitor, scale
- **Security/compliance** — audit trails, least-privilege scopes

---

## ✨ Features

- **Deterministic rule engine** — Pure functions over immutable history snapshots; same input = same output
- **27 rules (8 code + 19 declarative YAML)** — Shadow → ACTIVE promotion workflow
- **Exactly-once processing** — DB claim + transactional outbox; safe retries
- **Idempotent REST API** — Client-generated or server UUIDv7 keys
- **Versioned, auditable rules** — SHA-256 ruleset hash on every evaluation
- **AI/ML ready** — ONNX scorer + LLM analyst assistant (staged, OFF by default)
- **Outcome feedback loop** — Ground truth labels → rule performance → feature export
- **Multi-tenant ready** — Customer-scoped history, partitioned Kafka by `customerId`
- **Full observability** — Prometheus metrics, structured JSON logs, correlation IDs
- **Secure by default** — OAuth2 scopes (`fraud:read/write/admin`), CSRF, security headers

---

## 🏗 Architecture

Hexagonal (ports & adapters) in a **single Maven module** with ArchUnit-enforced boundaries:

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

**Key decisions** (see [ADRs](docs/adr/)):
- Rules are pure functions over immutable history snapshots
- Rules declare required signals; history loaded once per evaluation
- Throwing rule → `Errored` (persisted), never fatal
- Idempotency enforced by DB primary key, never memory
- All windows use event time (`Transaction.occurredAt`)

---

## 🚀 Quickstart

### Prerequisites
- **JDK 25** (Temurin recommended)
- **Docker + Compose** (for Postgres, Kafka, Keycloak, etc.)
- **Maven 3.9+** (wrapper included)

### Local Development (5 minutes)

```bash
# 1. Clone & enter
git clone https://github.com/lesibam/fraud-engine.git
cd fraud-engine

# 2. Start infrastructure (Postgres 17 + Kafka 4 KRaft + Kafka UI)
docker compose up -d --wait

# 3. Run the app (local profile = no auth, in-memory rate limit)
export JAVA_HOME=$(brew --prefix openjdk@25)/libexec/openjdk.jdk/Contents/Home  # macOS only
./mvnw spring-boot:run -Dspring-boot.run.profiles=local

# 4. Verify
curl localhost:11080/actuator/health
# {"status":"UP",...}
```

### Fully Containerized (alternative)

```bash
# Builds image from Dockerfile, runs everything in Docker
docker compose up -d --build --wait        # UI on http://localhost:11080
docker compose --profile ai up -d ollama ollama-init  # optional local LLM
```

### Operator UI
Open **http://localhost:11080/** for live flags, rule toggles, and a test-transaction form.

---

## ⚙️ Technologies

| Layer | Technology | Purpose |
|-------|------------|---------|
| **Language** | Java 25 (Temurin) | Virtual threads, pattern matching, records |
| **Framework** | Spring Boot 4.2 | Modular starters, Jakarta EE 11 |
| **Build** | Maven 3.9+ | Enforcer (JDK 25), profiles for Rancher Desktop |
| **Database** | PostgreSQL 17 | JSONB params, advisory locks, `FOR UPDATE SKIP LOCKED` |
| **ORM** | Spring Data JPA / Hibernate 7 | Entity/DTO separation, `@JdbcTypeCode(SqlTypes.JSON)` |
| **Migration** | Flyway | Versioned, repeatable, baseline V1 |
| **Messaging** | Apache Kafka 4.x (KRaft) | 6 partitions, exactly-once via outbox |
| **Serialization** | Jackson 3 (`tools.jackson`) | Boot 4 requirement, JDK 25 compatible |
| **Security** | Spring Security 7, OAuth2 RS256 | JWT, scope-to-role mapping, CSRF for SPA |
| **Observability** | Micrometer + Prometheus | Counters, histograms, gauges, actuator |
| **Testing** | JUnit 5, Testcontainers, ArchUnit, Playwright | Docker-free unit tier, ITs in `verify` |
| **AI/ML** | ONNX Runtime 1.32, Spring AI 2.1 | Port-based, OFF by default, fail-open |
| **UUID** | uuid-creator 6.1.1 (UUIDv7) | Time-ordered, index-friendly PKs |
| **Rate Limit** | Bucket4j 8.10 | Token bucket, configurable RPS |

---

## ⚙️ Configuration

### Environment Variables

| Variable | Default | Description |
|----------|---------|-------------|
| `DB_URL` | `jdbc:postgresql://localhost:15432/fraud` | PostgreSQL JDBC URL |
| `DB_USERNAME` | `fraud` | DB username |
| `DB_PASSWORD` | — | **Required in production** |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:19092` | Kafka brokers |
| `SPRING_PROFILES_ACTIVE` | `local` | `local` \| `secure` \| `docker` \| `mock-producer` |
| `FRAUD_RATE_LIMIT_RPS` | `200` | Per-IP rate limit |
| `FRAUD_RETENTION_TRANSACTION_DAYS` | `365` | Transaction retention (0 = disabled) |
| `OPENAI_API_KEY` | — | For analyst assistant (OpenAI provider) |
| `FRAUD_AI_PROVIDER` | `OLLAMA` | `OLLAMA` \| `OPENAI` |

### Profiles

| Profile | Description |
|---------|-------------|
| `local` | Default. No auth, in-memory rate limit, loopback ports |
| `secure` | OAuth2 Resource Server (Keycloak), scopes enforced |
| `docker` | Container-to-container networking (Compose `app` service) |
| `mock-producer` | In-app event generator for local testing |

---

## 📡 API Reference

Base URL: `http://localhost:11080/api/v1` (local) · All errors: RFC 9457 `ProblemDetail`

### Authentication
| Profile | Method |
|---------|--------|
| `local` | None (permit all) |
| `secure` | OAuth2 `client_credentials` → JWT RS256. Scopes: `fraud:read`, `fraud:write`, `fraud:admin` |

### Endpoints

| Method | Path | Scope | Description |
|--------|------|-------|-------------|
| `GET` | `/` | read | Service discovery document |
| `POST` | `/evaluations` | write | Evaluate transaction (sync) |
| `GET` | `/evaluations/{id}` | read | Get evaluation by transactionId |
| `GET` | `/flags` | read | Search flags (keyset pagination) |
| `GET` | `/flags/{flagId}` | read | Single flag with evidence |
| `GET` | `/customers/{id}/risk-summary` | read | Aggregates over window |
| `GET` | `/rules` | read | Definitions + hit stats |
| `PUT` | `/rules/{ruleId}` | admin | Enable/disable, mode, params |
| `POST` | `/replay` | admin | Re-evaluate window (`dryRun`) |
| `GET` | `/stats/rule-hits` | read | Fire rates per rule |

### Fraud Outcomes & Feedback
| Method | Path | Scope | Description |
|--------|------|-------|-------------|
| `POST` | `/fraud/evaluations/{id}/outcome` | write | Record ground truth |
| `GET` | `/fraud/evaluations/{id}/outcome` | read | Latest outcome |
| `GET` | `/fraud/evaluations/{id}/outcome/history` | read | Full history |
| `POST` | `/fraud/evaluations/{id}/analyst-summary` | write | AI analyst summary |
| `GET` | `/fraud/rules/performance` | read | Rule effectiveness by outcome |
| `GET` | `/fraud/ml/feature-export` | read | Labeled feature vectors |

### AI Config (Runtime)
| Method | Path | Scope | Description |
|--------|------|-------|-------------|
| `GET` | `/admin/ai-config` | admin | Current AI snapshot |
| `PUT` | `/admin/ai-config` | admin | Update config (versioned, audited) |

### Example: Evaluate Transaction

```bash
curl -X POST localhost:11080/api/v1/evaluations \
  -H 'Content-Type: application/json' \
  -d '{
    "externalId": "TXN-20261222-001",
    "customerId": "CUST-12345",
    "amount": "30000.00",
    "currency": "ZAR",
    "merchantId": "MERCH-999",
    "merchantCategoryCode": "5812",
    "country": "ZA",
    "channel": "CARD_NOT_PRESENT",
    "category": "ENTERTAINMENT",
    "occurredAt": "2026-12-22T13:00:00Z"
  }'
```

**Response (200):**
```json
{
  "evaluationId": "01a29daf-d28c-768a-bfae-ec5d812e99c5",
  "transactionId": "01a29daf-d1fd-7b83-b5bc-03d721d16d1b",
  "customerId": "CUST-12345",
  "rulesetVersion": "c36a9e1d881f9444",
  "decision": "BLOCK",
  "totalScore": 95,
  "flags": [
    { "ruleId": "amount-threshold", "severity": "HIGH", "score": 35,
      "reason": "Amount 30000.0000 ZAR exceeds the ZAR threshold of 25000.",
      "evidence": {"amount":"30000.0000","threshold":"25000","currency":"ZAR"}, "shadow": false },
    { "ruleId": "blocklist", "severity": "CRITICAL", "score": 60,
      "reason": "Transaction matched the country blocklist on KP.", "shadow": false }
  ],
  "outcome": "EVALUATED"
}
```

> Full API docs: [api-documentation.html](api-documentation.html) (standalone, offline-capable)

---

## 🎯 Rules & Detection

### 8 Core Code Rules (ACTIVE)

| Rule | Signals | Catches |
|------|---------|---------|
| `amount-threshold` | — | Amount > per-currency ceiling |
| `velocity-count` | recent transactions | Burst in short window |
| `velocity-amount` | recent transactions | Spend velocity |
| `impossible-travel` | last location | Country change faster than feasible |
| `spending-spike` | baseline stats | Amount far above customer median |
| `new-merchant-high-value` | merchant history | First high-value with new merchant |
| `blocklist` | — | Blocklisted merchant/country/MCC |
| `structuring` | recent transactions | Many just under reporting threshold |

### 19 Declarative YAML Rules (SHADOW)

Seeded disabled; enable via admin API after calibration:
- **Catalogue adoption (10)**: unusual time, dormant activity, geographic velocity, card testing, unusual channel, duplicate indicator, CNP anomaly, round amounts, night-time high-value, high-value new merchant
- **Auth signals Phase B1 (5)**: failed logins, failed payment burst, password reset → payment, new device → payment, beneficiary added → payment
- **Cross-customer Phase B2/C (4)**: merchant velocity anomaly, shared device, unusual country share, beneficiary concentration

### How Decisions Work

1. Each fired rule adds risk points (capped at 100 total)
2. **< 30 → ALLOW**, **30–69 → REVIEW**, **≥ 70 → BLOCK**
2. **Exception (AUD-02)**: ACTIVE `blocklist` hit forces BLOCK regardless of score
3. SHADOW rules record flags (`shadow=true`) but don't affect score/decision

> Full non-technical walkthrough: [docs/rules-guide.md](docs/rules-guide.md)

### Adding a Rule

**Quick (declarative YAML):**
1. Add entry to `src/main/resources/declarative-rules.yaml`
2. Seed disabled `rule_definition` row (Flyway)
3. Restart, enable via `PUT /api/v1/rules/{id}`

**Full (code rule):**
1. Write `final class …Rule implements FraudRule` in `domain/rules/`
2. Register bean in `config/RuleEngineConfig`
3. Seed `rule_definition` row (Flyway or admin PUT)
4. Add unit tests (fire / not-fire / boundary / insufficient history)
5. Ship SHADOW → watch `GET /stats/rule-hits` → flip to ACTIVE

---

## 🤖 AI/ML Extension (Staged, OFF by Default)

The deterministic engine is unchanged when AI is off.

| Stage | Status | What |
|-------|--------|------|
| 1 Outcome capture | ✅ | `POST/GET /fraud/evaluations/{id}/outcome`, rule performance |
| 2 Feature extraction | ✅ | `fraud-features-v1` contract, export at `/fraud/ml/feature-export` |
| 3 Offline GBM pilot | ✅ pipeline | `tools/ml` export → LightGBM → ONNX → metrics |
| 4 ML adapter | ✅ plumbing | `ModelScorerPort` + ONNX Runtime, SHADOW only |
| 5 Decision integration | ✅ gated OFF | `DecisionAggregator`: rules keep block authority |
| 6 Analyst copilot | ✅ disabled | Spring AI `ChatClient`, `POST /fraud/evaluations/{id}/analyst-summary` |
| 7 Adaptive anomaly | ⏳ port defined | Statistical baselines after labels exist |

**Runtime control:** `GET|PUT /api/v1/admin/ai-config` (`fraud:admin`) — versioned, audited, rollback = PUT previous values.

### Analyst Provider
```bash
# Local Ollama (Compose publishes 11434→11435 on host)
docker compose --profile ai up -d ollama ollama-init
curl localhost:11435/api/tags

# Enable analyst
curl -X PUT localhost:11080/api/v1/admin/ai-config \
  -H 'Content-Type: application/json' -d '{"analystEnabled":true}'
curl -X POST localhost:11080/api/v1/fraud/evaluations/<eid>/analyst-summary
```

---

## 🧪 Testing

```bash
# Unit + slice tests (no Docker)
./mvnw test

# All tests + coverage gate + SpotBugs
./mvnw verify

# Single class (Testcontainers needs Docker)
./mvnw test -Dtest=PersistenceAdapterTest

# E2E (app must be running)
cd tools/e2e && npm ci && npx playwright install chromium && npm test

# Performance (k6)
cd tools/performance && ./run.sh evaluations.js smoke
```

**Coverage gate:** JaCoCo ≥ 90% line coverage on `domain.*` (currently **98% model / 95% rule**)

**Static analysis:** Error Prone (compile-time) + SpotBugs (deep analysis, non-blocking in CI)

---

## 🔄 CI/CD

| Workflow | Trigger | What |
|----------|---------|------|
| `ci.yml` | push/PR to `main`/`develop` | `./mvnw verify` (compile, unit+IT, JaCoCo gate, SpotBugs) |
| `e2e.yml` | manual / UI changes | Compose + Playwright (chromium/firefox/webkit) |
| `performance.yml` | manual | k6 scripts (`smoke`/`load`/`stress`) |

All workflows: least-privilege `contents: read`, actions pinned to SHAs, no secrets required.

```bash
# Run manually
gh workflow run ci.yml
gh workflow run e2e.yml -f browser=chromium
gh workflow run performance.yml -f script=evaluations.js -f scenario=smoke -f target=local
```

---

## 📁 Project Structure

```
fraud-engine/
├── src/
│   ├── main/
│   │   ├── java/com/druzod/fraud/engine/
│   │   │   ├── adapter/
│   │   │   │   ├── in/           # REST controllers, Kafka listeners
│   │   │   │   └── out/          # Persistence, Kafka publisher, ML, AI
│   │   │   ├── application/      # Use cases, rule engine, history loader
│   │   │   ├── config/           # Spring wiring, security, observability
│   │   │   ├── domain/
│   │   │   │   ├── model/        # Value types, entities, enums
│   │   │   │   ├── port/         # Port interfaces (in/out)
│   │   │   │   ├── rule/         # Rule abstractions, signals, outcomes
│   │   │   │   └── rules/        # 8 code rule implementations
│   │   │   └── FraudEngineApplication.java
│   │   └── resources/
│   │       ├── db/migration/     # Flyway migrations (V1..V13)
│   │       ├── declarative-rules.yaml
│   │       └── application.yaml
│   └── test/                     # Unit, slice, ArchUnit tests
├── docs/
│   ├── adr/                      # 7 Architectural Decision Records
│   ├── INTEGRATION_GUIDE.md
│   ├── RULE_CATALOGUE_GAP_ANALYSIS.md
│   └── DECLARATIVE_RULES.md
├── tools/
│   ├── e2e/                      # Playwright tests
│   ├── performance/              # k6 scripts
│   ├── ml/                       # LightGBM → ONNX pipeline
│   ├── mock-producer/            # Realistic event generator
│   └── scripts/                  # run-e2e.sh, backup.sh, etc.
├── contracts/                    # OpenAPI + AsyncAPI specs
├── deploy/                       # Helm chart, K8s overlays
├── api-documentation.html        # Standalone architecture + API docs
├── pom.xml
├── compose.yaml
├── Dockerfile
└── README.md
```

---

## 🗺 Roadmap

### Phase 1 — Stabilize (Months 1-3)
- [ ] Read replicas for history query isolation
- [ ] Redis cache for CustomerHistory + event-driven invalidation
- [ ] Resilience4j circuit breakers & bulkheads
- [ ] Schema registry (Apicurio) + contract tests
- [ ] OpenTelemetry distributed tracing
- [ ] Secret rotation automation (Vault)

### Phase 2 — Optimize (Months 4-6)
- [ ] Event-driven rule cache invalidation (<1s propagation)
- [ ] Kafka partition increase (6 → 12)
- [ ] Multi-AZ deployment (DB, Kafka, Keycloak)
- [ ] SLO-based alerting + error budgets
- [ ] ABAC authorization (OPA)

### Phase 3 — Scale (Months 7-12)
- [ ] CQRS / materialized views for history
- [ ] Feature store (Feast) + online serving
- [ ] Auto-calibration (threshold optimization)
- [ ] Self-service rule authoring UI + GitOps

### Phase 4 — Evolve (Year 2+)
- [ ] Multi-region active-active
- [ ] Federated learning pipeline
- [ ] Natural language → YAML rules (LLM-assisted)

---

## ⚠️ Known Limitations

| Limitation | Status | Mitigation |
|------------|--------|------------|
| Unbounded table growth | Handled | Nightly retention (7d events, 365d transactions) |
| Outbound duplicates | Handled | At-least-once outbox; consumers dedupe on `evaluationId` |
| Scale-out bound | Handled | 6 partitions = max 6 instances (partition increase planned) |
| No declarative partitioning | Remaining | Retention + indexing interim; partitioning conflicts with idempotency keys |
| Single DB primary, single region | Remaining | Use managed HA (Multi-AZ/Patroni) in production |
| Upstream simulated | By design | Contract in `tools/upstream/transaction-event.v1.schema.json` |

> Full details: [Known limitations section](https://github.com/lesibam/fraud-engine/blob/main/README.md#known-limitations) in this README

---

## 🤝 Contributing

1. **Fork** the repository
2. **Create a branch** (`feat/...`, `fix/...`, `docs/...`)
3. **Write tests** for new behavior (unit + integration where applicable)
4. **Run locally**: `./mvnw verify` (must pass)
5. **Open a PR** with clear description

**Standards:**
- ArchUnit enforced: domain purity, no framework deps in domain/application
- Error Prone + SpotBugs clean
- JaCoCo ≥ 90% domain line coverage
- Conventional commits (`feat:`, `fix:`, `docs:`, `refactor:`)

**Report bugs** via GitHub Issues with reproduction steps.  
**Suggest features** via GitHub Discussions.

---

## 📄 License

MIT License — see [LICENSE](LICENSE) for details.

---

## 📞 Contact

- **Maintainer**: [Architecture Team](mailto:architecture@bank.example.com)
- **Issues**: [GitHub Issues](https://github.com/lesibam/fraud-engine/issues)
- **Discussions**: [GitHub Discussions](https://github.com/lesibam/fraud-engine/discussions)
- **Architecture Docs**: [api-documentation.html](api-documentation.html) (standalone, offline)
- **Integration Guide**: [docs/INTEGRATION_GUIDE.md](docs/INTEGRATION_GUIDE.md)
- **Runbooks**: [docs/RUNBOOK.md](docs/RUNBOOK.md)

---

> **Production status**: *production-lite ready* (single-node pilot, live-proven secure mode/TLS, fault-injection evidence). **Not yet production-ready for internet-facing, decision-authoritative use** — HA Postgres/Kafka, real certs, central monitoring, legal retention sign-off still open. See [Production Readiness Checklist](#production-readiness-checklist) in the full README.