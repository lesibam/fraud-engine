# ADR 0002 — Single Maven module + ArchUnit

## Context
A multi-module reactor (domain/application/adapter/boot) enforces layering at compile time,
but triples the build surface parallel agents touch and makes Spring Boot repackaging fiddlier.

## Decision
Single Maven module with package-level layering (§3.1 of the guide) enforced by ArchUnit tests
in Phase 5 hardening. Only `config` may use `@Configuration`/`@Bean`; `domain` imports only
`java.*`; `application` imports only `domain` + `java.*`; no adapter imports another adapter;
nothing imports `config`.

## Consequences
One POM to maintain and fast builds; violations surface as clear ArchUnit failures instead of
compile errors. A multi-module split remains a clean later refactor if the project outgrows this.
