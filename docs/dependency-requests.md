# Dependency requests

## Lane D (REST) — 2026-12-12: UUIDv7 generator

Request a UUIDv7 library (e.g. `com.github.f4b6a3:uuid-creator` or equivalent) so
`EvaluationController` can generate time-ordered `TransactionId`s when the client
omits `transactionId`. Until then it uses `UUID.randomUUID()` (v4) in the adapter —
acceptable per lane brief; the domain Javadoc prefers UUIDv7 for index locality.
Lane D does not edit `pom.xml`.

## Lane C (Kafka) — 2026-12-12: no new dependencies

None requested. Everything Lane C needs is already in `pom.xml`
(`spring-boot-starter-kafka`, `spring-boot-starter-jackson` → Jackson 3
`tools.jackson`, `spring-boot-starter-kafka-test` for tests). Note for Phase 3:
Jackson 3 keeps its annotations in the legacy `com.fasterxml.jackson.annotation`
package (transitive via jackson-databind), while the mapper API is
`tools.jackson.databind.ObjectMapper` — Boot 4.2 auto-configures an
`ObjectMapper`/`JsonMapper` bean, which the inbound/outbound adapters inject.
