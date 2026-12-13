# Security Assessment (safe, non-destructive, controlled inputs only)

| ID | Area | Evidence | Verdict / Severity |
|---|---|---|---|
| SEC-01 | SQL injection (filter param) | `customerId=' OR '1'='1` on /flags → 200 with 0 items (parameter-bound, no dump) | PASS |
| SEC-02 | SQL injection (stored field) | `externalId="x'; DROP TABLE transaction;--"` stored as literal; subsequent GETs fine | PASS |
| SEC-03 | Error leakage | 400/404 bodies sampled: RFC9457 fields only, no stack/SQL/framework strings. **Caveat**: 500 bodies for QA-D1..D4 are generic ("unexpected error") — no leakage either | PASS |
| SEC-04 | Security headers | API responses carry `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `X-XSS-Protection: 0`, `Cache-Control: no-store`. **Static UI (`GET /`) response carries none** — QA-D6 LOW | PASS (API) / LOW (UI) |
| SEC-05 | CORS | Preflight from `Origin: http://evil.example` → no `Access-Control-Allow-Origin` (no permissive CORS) | PASS |
| SEC-06 | Authentication (live) | Running profile is `local` (permit-all by design): unauthenticated writes/metrics succeed — expected for this profile | OBSERVED (by design) |
| SEC-07 | Authentication (secure profile) | **Not re-executed live this run.** Evidence: `SecurityIT` green in `./mvnw verify`; `SecurityConfig` inspected (OAuth2 JWT, realm-role→`SCOPE_fraud:*` mapping, actuator gated by `fraud:read`); prior same-day live Keycloak validation documented in README. Keycloak container itself serves realm (HTTP 200) but its Docker healthcheck can never pass (no `curl` in image) — QA-D10 LOW (env cosmetic). Re-validate live in target env before prod | GAP (documented) |
| SEC-08 | Hardcoded credentials | Compose/yaml contain dev-only defaults (`DB_PASSWORD:-fraud`, `KEYCLOAK_ADMIN_PASSWORD:-admin`, `GRAFANA_ADMIN_PASSWORD:-admin`) — env-overridable, documented "must override" in README. No real secrets in repo (owner password env-only) | LOW (documented dev defaults) |
| SEC-09 | Sensitive data in logs | Structured JSON logs; no payloads/tokens observed in sampled lines. **Deviation**: DLT WARN line includes the Kafka record key (= customerId by topic design) — QA-D9 LOW vs ADR 0006 "no customer id in plain text at INFO" (this is WARN + key only, still worth hashing) | LOW |
| SEC-10 | Dependency vulnerabilities | **NOT EXECUTED** — OWASP dependency-check not configured in build; no CVE scan run this session. Required before production sign-off | GAP |
| SEC-11 | TLS | App TLS mechanism exists (`SSL_*`, off by default); container serves plain HTTP on loopback in dev. Production must terminate TLS at ingress with real certs | GAP (documented in plan) |

No destructive tests performed. No secrets recorded in this report.
