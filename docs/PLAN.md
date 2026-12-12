# Fraud Rule Engine — Implementation Plan

Source: `dev-guide-1.md` · Package `com.druzod.fraud.engine` · Java 25 · Spring Boot 4.2.0 · Single Maven module

## Environment verification (2026-12-12)
- JDK 25 present: `/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home/bin/java` (default `java` is 21 — all Maven calls must use `JAVA_HOME=<that path>`)
- Maven 3.9.11, Docker 29 + Compose v5, daemon OK
- `spring-boot-starter-parent:4.2.0` exists on Maven Central (verified via metadata)

## Deviations / decisions recorded up front
1. **Rule discovery (ADR 0005):** domain stays annotation-free. instead of `@Component` on rules,
   `config/RuleEngineConfig` instantiates the 8 rules as `FraudRule` beans. Preserves §3.1 domain purity
   (zero third-party imports) and the Phase-5 grep gate without exceptions.
2. **API versioning (§8 note):** path-based `/api/v1` only; Boot 4 framework versioning not mixed in.
3. **Tests vs Docker:** unit tests must pass without Docker; Testcontainers ITs (`*IT`) run in `verify`
   only when Docker is available (they will be in this env). No H2 anywhere.
4. **Deliverable sizing:** full §9 phases 0–5, but single-agent order §12 within each phase;
   Phase 2 lanes run as parallel sub-agents against frozen contracts.

## Phase 0 — Scaffold (gate: `mvn -q verify` green, health UP with compose up)
- `pom.xml`: Boot 4.2.0 parent, `java.version=25`, Boot-4 starter ids (`-webmvc`, `-jackson`,
  `-kafka`, `-flyway`, `-data-jpa`, `-validation`, `-actuator`, `-security-oauth2-resource-server`),
  Postgres/Flyway drivers, Micrometer Prometheus, ArchUnit + Testcontainers (test), JaCoCo domain gate staged in Phase 5.
- Package tree §3.3 (no `.gitkeep` needed once classes land; create dirs as files arrive).
- `compose.yaml`: Postgres 17 (healthcheck), Kafka 4.x KRaft single-node (6 partitions, topics created via
  profile/init), Kafka UI :8089, Keycloak only under `secure` profile.
- `V1__baseline.sql` verbatim §5.1; `application.yaml` (+`local` default, `secure`, `mock-producer`);
  virtual threads on; `Dockerfile` layered JRE 25; `.gitignore`; README skeleton.

## Phase 1 — Frozen contracts (gate: `mvn -q compile`, domain imports only `java.*`)
- §4.1 value types (`Money` scale-4/no-negative, `CountryCode` upper-2, ids), §4.2 `Transaction`,
  §4.3 rule abstraction (`RuleParameters`, `CustomerHistory`, sealed `RuleOutcome`, `FraudRule`,
  `RuleDefinition`, `RuleMode`, `RuleEvaluationException`), §4.4 `Evaluation`/`FraudFlag`,
  §4.5 ports, §4.6 `FlagQuery/FlagPage/FlagView/CustomerRiskSummary/RuleHitStats`, `RulesetVersion.from` (SHA-256/16 hex).
- **Frozen after this gate.** Changes only via `docs/contract-change-requests.md` + orchestrator.

## Phase 2 — Parallel lanes (gate: each lane `mvn -q verify` green; exclusive file ownership §9.1)
- **A Persistence** `adapter/out/persistence/**` + `V2__seed_rule_definitions.sql`: JPA entities (never leak),
  `ON CONFLICT DO NOTHING` for `saveIfAbsent`/`claim`, keyset pagination matching `idx_flag_created_id`,
  single-query aggregates, Hibernate-7 JSONB (`@JdbcTypeCode(SqlTypes.JSON)`), `@DataJpaTest`+Testcontainers.
- **B Rules** `domain/rules/**` (8 rules §6) + tests: pure, params-only thresholds, snake_case evidence,
  `+1` subject count in velocity rules, insufficient/empty history → `NotFired`; ≥90% line coverage target.
  Tests: fires / not-fires / exact boundary / insufficient / empty / malformed params per rule.
- **C Kafka** `adapter/in/kafka/**`, `adapter/out/kafka/**`, `tools/mock-producer/**`: explicit Jackson-3
  (`tools.jackson`) deserialisation, `InvalidPayloadException` non-retryable → DLT, exponential backoff ×3,
  key=`customerId`, outbound flags; mock producer ~200 lines w/ injected fraud patterns.
- **D REST** `adapter/in/rest/**`: all §8 endpoints, RFC9457 `ProblemDetail`, Bean Validation,
  DTO↔application mapping only (no entities/domain across HTTP), `@WebMvcTest`+mocked use cases.

## Phase 3 — Wire-up (gate: e2e event→flag→API→outbound topic)
- `application/engine`: `RuleEngine` (§7 steps 1–7, catch `RuntimeException` only), `RuleRegistry`
  (volatile immutable snapshot, swap-on-reload, 30s poll, DB is source of truth, bean-without-definition disabled),
  `HistoryLoader` (one load, union of signals, immutable snapshot, lookback/count caps),
  `ScoreAggregator` (ACTIVE only, cap 100), `DecisionPolicy` (30/70, fail-open/closed).
- `application/usecase`: all 6; `EvaluateTransactionUseCase` claim→save→evaluate→save in one tx,
  publish AFTER_COMMIT only (outbox gap → ADR 0004); returns `ALREADY_PROCESSED` on failed claim.
  Replay: same ruleset no-op (unique constraint), new ruleset inserts.
- `RuleParameters` impl over JSONB map → `RuleEvaluationException` on missing/mistyped.
- `config/**`: wiring, `SecurityConfig` (local permit-all; secure = OAuth2 resource server, scopes
  `fraud:read/write/admin`), JacksonConfig (Jackson 3), KafkaConfig, ObservabilityConfig
  (`fraud.rule.evaluations`, `fraud.evaluation.duration`, `fraud.evaluation.decisions`,
  `fraud.events.duplicates`, `fraud.ruleset.version` gauge; actuator health/info/metrics/prometheus),
  `@ConfigurationProperties` records (Appendix YAML).

## Phase 4 — Polish (parallel)
- **UI**: one static `index.html`+`app.js`+`app.css`, vanilla `fetch`, 3 panels (live flags poll 3s,
  rule cards + toggles, test-transaction form), ≤~400 LOC JS, no CDN/npm.
- **Test hardening**: ArchUnit §3.1, RuleEngine failure-isolation/shadow/cap/policy tests, Registry atomicity,
  Replay same/new ruleset, idempotency IT, DLT IT, load smoke ≥500 ev/s (best-effort, noted if env-limited),
  JaCoCo ≥90% **domain** line gate.
- **Docs**: ADRs 0001–0006, README §13 (<5 min quickstart).

## Phase 5 — Verification gate §9.4
Run every command verbatim, paste real output; tick checklist only with evidence.
Checks 3–6 (domain purity, no offset paging, no FP money, no `Instant.now()` in domain/application) print nothing.

## Risks / watchpoints
- Boot 4 starter renames & Jackson 3 (`tools.jackson`) — verify `dependency:resolve`, never `starter-classic`.
- Kafka KRaft topic creation (6 partitions) must be deterministic in compose (init job or auto-create=false + script).
- Evidence/params JSONB value types (numbers come back as Integer/BigDecimal) — mapper must normalise for rules.
- `+1` off-by-one and keyset-cursor/index mismatch — dedicated boundary tests.
- Docker-dependent ITs slow/flaky on this Mac: keep unit tier Docker-free; run ITs explicitly at gates.

## Status — implemented (2026-12-12)
- Phase 0–5 complete. `mvn -B clean verify`: **144 surefire + 5 failsafe ITs = 149 tests, 0 failures**; JaCoCo domain gate (≥90% LINE per package) enforced and met — domain overall 97.2% (model 97.6%, rules 97.8%, rule 93.3%, port 96.0%).
- ArchUnit (§3.1): 5/5 pass. Grep checks: domain purity clean, no offset pagination, no `Instant.now()` in domain/application (Clock injected instead). Check 5 (floating-point money) matches only the frozen-contract `double averageScore` statistic in `CustomerRiskSummary` (§4.6) — not money; left as contracted.
- Live E2E proven against compose (Postgres on host port 15432 here): app UP in ~3s; REST evaluation BLOCK score 95 (amount-threshold 35 + blocklist 60) with evidence; Kafka event → evaluation+flags rows → outbound flag event; duplicate eventId ⇒ exactly 1 evaluation; Prometheus exposes `fraud_rule_evaluations_total` etc.; operator UI served at `/`.
- Testcontainers need `DOCKER_HOST=unix:///Users/mac/.rd/docker.sock TESTCONTAINERS_RYUK_DISABLED=true` on this Rancher Desktop host.
- Known honest gaps: engine load smoke asserts ≥500 eval/s in-memory only (not a 6-partition stack benchmark); `secure` profile proven with mocked JwtDecoder IT, not a live Keycloak round-trip; outbox gap per ADR 0004.

## Continuation (2026-12-12, round 2)
- Contract amended: `EvaluationRepositoryPort.findFlagById` + `findById`, `SearchFlagsUseCase.findById`; `GET /flags/{flagId}` is now a direct lookup (contract-change-requests.md resolved).
- UUIDv7 everywhere ids are generated (uuid-creator 6.1.1): via `application/engine/IdGenerator` port (ArchUnit-safe) in the engine, direct use in adapters. Verified live: ids like `01a2690a-a162-71c6-...`.
- Transactional outbox implemented (V3 `flag_outbox`, same-tx write in `EvaluationPersistenceAdapter.save`, scheduled `OutboxRelay` 1s poll, at-least-once). Direct post-commit publishing removed; ADR 0004 amended. Daily `RetentionCleanup` prunes `processed_event` >7d (ADR 0003).
- Throughput fix: Kafka ack mode MANUAL_IMMEDIATE → MANUAL (per-record sync commits capped drain at ~420/s). After: burst drain ~650–700 eval/s on this dev VM (4,272-event burst fully processed; tail decay is backlog drain, not steady-state).
- Live re-verified: V3 applied on existing volume, outbox row published within seconds of a flagged REST evaluation, flag-by-id endpoint returns the flag.
