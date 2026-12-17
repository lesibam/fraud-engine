# Production-Lite Report (2026-12-14)

Hardening pass over the QA-D1…D10-fixed codebase, executed live on the dev VM
(Rancher Desktop, Docker Compose project `fraud-engine`). Everything below was
executed; anything not executable here is listed as an accepted production-lite
risk with the exact production TODO — nothing is claimed without evidence.

## Configuration used

- App (normal stack): container `app`, profile `local,docker`, host port 11080.
- Secure-mode proof: host jar, `--spring.profiles.active=secure`, **port 11082**
  (issuer `http://localhost:18180/realms/fraud` matches the browser-side origin).
- TLS proof: host jar, profile `local`, **port 11443**, self-signed PKCS12 chained
  to a locally generated CA (CN=localhost, SAN DNS:localhost/IP:127.0.0.1).
- Secrets: rotated (below), persisted **only** in gitignored `.env.production-lite`
  (mode 600; `.gitignore` now covers `.env.*`). Compose is always invoked with
  `--env-file .env.production-lite` for password-bearing services. **No secret
  values appear in this repo, docs, or commits.**
- Perf runs: `FRAUD_RATE_LIMIT_RPS=100000` temporarily (removed afterwards; back to
  the 200/s default) — see the rate-limiter finding under Item 6.

## 1. Secret rotation — DONE (commit `81ae9e9` for the ignore rule)

Procedure (no data loss): generate 48-hex-char passwords → `ALTER ROLE fraud`
(Postgres, existing volume) → Keycloak master-admin credential reset via Admin API
(`PUT /admin/realms/master/users/{adminId}/reset-password`, 204) → Grafana admin
password change via `PUT /api/user/password` (200) → recreate
postgres/keycloak/grafana/app with `--env-file .env.production-lite`.

Evidence after restart: app health **UP** (DB component UP ⇒ new Postgres password
works); Keycloak admin login new **200** / old **401**; Grafana login new **200** /
old **401**. Old dev defaults (`fraud`/`admin`/`admin`) no longer work anywhere.
Residual: dev-default fallbacks still exist in `compose.yaml` interpolation for
fresh machines — production must inject real values (see TODOs).

## 2. Live secure-mode validation (G-1) — DONE (commit `d1c1fac`)

Host-jar secure instance on :11082 against the live Keycloak realm `fraud`
(users from `tools/scripts/setup-keycloak.sh`: reader/writer/adminuser demo
accounts; the owner `dru-zod` password env was not available in this shell, so
demo users were used — no credentials invented).

| Check | Result |
|---|---|
| Anonymous `GET /api/v1/flags` | **401** |
| Anonymous `GET /actuator/prometheus` | **401** |
| Anonymous `POST /api/v1/evaluations` | **401** |
| Reader: flags 200, prometheus 200 | **200 / 200** |
| Reader: POST evaluations / PUT rules / PUT ai-config | **403 / 403 / 403** |
| Writer: POST evaluations | **200** |
| Writer: POST outcome (`CONFIRMED_FRAUD`) | **200** |
| Writer: PUT rules / PUT ai-config | **403 / 403** |
| Admin: GET rules, PUT rule (identical-back), GET+PUT ai-config | **200 / 200 / 200 / 200** |

Browser PKCE: driven with Playwright (Chromium) through the themed Keycloak page —
UI gate → KC login (reader) → redirect to `http://localhost:11082/?code=…` →
token exchange → gate closes, UI shows `reader | READ`, flags API 200s.
Two live-config facts found and fixed: (a) the `fraud-ui` client's redirect URIs /
web origins only allowed :11080 — :11082 had to be registered (Admin API 204;
`setup-keycloak.sh` patched in `d1c1fac` to register both ports); (b) requesting
`fraud:*` scopes from the browser client is correctly rejected (`invalid_scope`) —
browser users get authority from realm roles, never from requested scopes.
Secure instance shut down cleanly; normal local app on 11080 left running.

## 3. TLS proof — DONE (no repo change; keystore generated outside the tree)

Generated a local CA + CN=localhost server cert (SAN DNS:localhost, IP:127.0.0.1)
with `keytool`, exported PKCS12 (alias `fraud-engine`), ran the jar with
`SSL_ENABLED=true SSL_KEYSTORE=… SSL_KEYSTORE_PASSWORD=…` on :11443.

- `curl --cacert ca.pem https://localhost:11443/actuator/health` → **200** (proper
  chain verification, no `-k`).
- Wrong CA → curl exit **60** (certificate verification failure).
- Plain HTTP on the TLS port → Tomcat **400 "This combination of host and port
  requires TLS"**.
- `openssl s_client -CAfile ca.pem -verify_return_error` → `Verify return code: 0 (ok)`,
  subject CN=localhost, issuer CN=Fraud Lite Local CA.
Instance stopped; keystore/CA deleted from the worktree (never in git).
Generation recipe is the keytool sequence above; production must use real certs
(preferably terminated at ingress).

## 4. CVE scan first run (G-2) — EXECUTED, BLOCKED BY NVD RATE LIMITING (honest)

Three real attempts, no report produced yet:

1. **GitHub Actions, plugin 12.1.0** (run 49228229901): NVD update looped on an
   oversized reference URL (`Value too long for column URL … 1115 chars`) and hit
   the 30-minute job timeout → cancelled, no artifact.
2. **GitHub Actions, plugin 12.2.2** (run 49233410134, 60-min timeout): NVD API
   returned **429** (no API key) → update aborted → H2 cascade errors → exit 1,
   no artifact (job "success" only via `continue-on-error`).
3. **Local run, plugin 12.2.2**: NVD API repeatedly 429-retrying but progressing
   (310,000/445,880 CVEs downloaded, 70%, over ~40 min); stopped at the time-box
   before analysis — **no report produced**. Fixes landed: 12.2.2 bump + 60-min
   timeout (`c01e0cc`).

Disposition: **no HIGH/CRITICAL finding can be claimed or denied** — the scan has
not completed. Production TODO: run with an NVD API key (`NVD_API_KEY` secret) or
a pre-seeded CVE database; do not sign off dependency risk until a report exists.

**Update 2026-12-17 (CVE alternatives):** OWASP-NVD remains blocked (429 without
API key; a third local attempt reached only 25% of the NVD download at time-box).
Operating path is now **Trivy + Dependabot**: `.github/dependabot.yml` (weekly
maven + github-actions, grouped minor/patch) and manual-only
`.github/workflows/security-scan-trivy.yml` (Trivy 0.58.2 fs scan, HIGH/CRITICAL,
report-only artifact). GitHub run **50121910917 completed**: `trivy-fs.json`
shows **0 HIGH/CRITICAL vulnerabilities** in the `pom.xml` dependency tree at
scan time. A local container scan was started but produced no output (container
exited during the secret-scan phase) — the GH artifact is the executed evidence.
OWASP disposition stays **BLOCKED-awaiting-API-key** (no clean claim from NVD).

## 5. Fault injection — DONE

**5a Rule-failure isolation (live):** backed up amount-threshold params
(`thresholds {EUR 1400, USD 1500, ZAR 25000}, default 1500`), PUT broken params
(`thresholds.ZAR = "not-a-number"`), submitted evaluations: **200s, decision
computed fail-open** (single-txn probe ALLOW, broken rule absent), `rule_error`
row persisted (`threshold value is not numeric: not-a-number`). Restored params →
amount-threshold fires again (REVIEW). (An earlier `thresholds="not-a-map"` payload
did *not* error — the rule falls back to `default`; documented leniency.)

**5b DB pause (25 s, `docker pause postgres`):** timed prober (0.5 s interval):
68×200, 2 client **timeouts** during the pause (requests block on the pool, they
do not fail fast); immediate recovery on unpause. Consistency after: probe
customer `transaction` = 70, `evaluation` = 70, **0 transactions without
evaluation**; the 2 client-timed-out submissions *did* persist server-side
(atomically — client timeout ≠ server abort); outbox pending 0; health UP.

**5c Kafka pause (~10 s effective, `docker pause kafka`):** baseline consumer lag
0 on all 6 partitions; 5 events produced while paused blocked in the producer and
were acked on unpause; afterwards 8/8 probe transactions evaluated, 0 orphans,
lag back to **0** on every partition. (The pause was manually bounded by unpausing
once the queued produces were observed blocked.)

## 6. Soak-lite + rolling restart — DONE, WITH A FINDING THAT CHANGED THE RUN

First attempt (15-min custom steady, 10 VU) was **contaminated and discarded**:
post-QA-D7 evaluations are fast enough that 10 VUs from one IP exceed the
fixed-window rate limiter (exactly 12,000/min = 200/s cap) and spin cheap 429
iterations; a mid-run restart then produced 165k instant transport-fail iterations
in the restart minute. Root cause is the limiter, not the engine.

Clean re-run (repo `steady`, 10 VU, 5 min, `FRAUD_RATE_LIMIT_RPS=100000` for the
run only, compose passthrough added in `c01e0cc`):

- 210,462 iterations; **93,661 succeeded** (expected-response avg 27.6 ms,
  p95 60 ms, p99 93 ms); 116,801 failed — **all 116,801 transport failures fall in
  the single restart minute** (verified from k6 log timestamps); zero failures
  outside the restart window.
- **No lost evaluations**: DB transaction delta = 93,661 = successful iterations
  exactly.
- Rolling restart at 52% elapsed (`docker compose restart app`): connection-refused
  during the ~40–60 s boot window, then full recovery; health UP; first-half vs
  second-half behaviour consistent once the window is excluded.
- Heap/GC (Prometheus, post-restart JVM): Eden ~71 MB, Old ~91 MB used;
  GC pauses 1,197 count / 5.34 s cumulative. (Counters reset on restart — compared
  as snapshots, not deltas.)

**Finding:** production must size `FRAUD_RATE_LIMIT_RPS` above the expected
aggregate client rate (a single-IP load generator, or a small number of bank
service IPs, will otherwise hit 429s that look like engine failures).

## 7. Paired-instance re-baseline (G-9) — DONE (post-QA-D7)

Second instance via the §6 recipe (fresh image, rotated DB password, raised
limiter), two concurrent repo `steady` runs (10 VU each, 5 min):

| | Instance 1 (app:11080) | Instance 2 (app2:11081) | Aggregate |
|---|---|---|---|
| Requests | 14,629 (26.1/s) | 24,786 (44.5/s) | **39,415 (70.6/s)** |
| Failures | 451 transport (3.08%) | 9 (0.03%) | 460 |
| Expected avg / p95 / p99 | 109 ms / 148 ms / 255 ms | 132 ms / 214 ms / 395 ms | — |

vs pre-fix paired (11,015 req, ~36.7/s, avg ~493 ms, 0% errors): **~1.9× aggregate
throughput and ~4× lower latency** after QA-D7. Honest caveats: instance 1 showed
a failure tail and extreme max latencies (~2m39s) under dual-instance contention
on the 1-CPU dev Postgres (plus a coincident local CVE scan competing for VM
memory — app+Kafka were OOM-killed (137) once and recovered cleanly; see Risks).
DB transaction delta (38,964) ≈ successful iterations (38,955; +9 persisted
despite client-side transport failure — explained by server-side completion).
Outbox: backlog built during the runs and drained afterwards at the relay's
~150–200/s ceiling (batch 200/cycle — see finding below); instance 2 removed after.

**Outbox throughput finding (Items 6+7):** the relay (batch 200, ≥1 s cycle,
sequential load phase) tops out ≈150–200 publishes/s. Burst flag generation under
load (~313/s observed) therefore grows a backlog (peak ~94k in Item 6) that
drains at the same ceiling once load stops. At-least-once semantics held
throughout; production tuning should raise batch/parallel-load if burst flag
rates can exceed ~200/s sustained.

## 8. Backup/restore drill — DONE

`tools/scripts/backup.sh`: 465 MB dump in **8.4 s** (sha256 recorded by the script;
`backups/` is gitignored). Restored into scratch DB `fraud_restore_drill` via
`restore.sh` in **17.7 s**. Row counts matched the source exactly for every major
table: transaction 381,413; evaluation 381,413; fraud_flag 951,676; rule_error 11;
flag_outbox 380,639; processed_event 15,038. Scratch DB dropped. Ran under the
rotated credentials.

## Residual production TODOs (accepted production-lite risks)

1. **HA Postgres + PITR/WAL archiving + off-site backups** (single primary today).
2. **Kafka: 3 brokers, RF ≥ 3** (single broker RF=1 today; pause test proved
   recovery, not broker-loss survival).
3. **Real certificates + TLS termination at ingress** (self-signed local CA today).
4. **Central monitoring receivers** (bank Prometheus/Loki/Alertmanager/OTLP);
   local obs stack only.
5. **Secret management**: inject via bank vault/K8s secrets; remove dev-default
   fallbacks from compose; rotate the `fraud-secret-dev` Keycloak client secret.
6. **CVE sign-off**: complete an OWASP scan with an NVD API key (Item 4 blocked).
7. **Retention legal/compliance sign-off** (365-day default) and rollback drill
   (jar/image) rehearsal.
8. **Agreed TPS/latency SLA + load validation on target-sized hardware**
   (dev-VM numbers only; dual-instance tail latency under DB contention observed).
9. **Rate-limiter sizing** per deployment (Item 6 finding) and **outbox relay
   throughput tuning** if sustained flag rates > ~200/s are expected.
10. **Real ML model lifecycle (G-5/G-6)**: mature labels, shadow measurement,
    before any ACTIVE blending.
11. **Secure-mode in the target environment**: re-validate realm issuer/hostname
    alignment for the deployed origin (this proof used host-jar :11082 with its
    origin explicitly registered).

## Recommended verdict

**READY for production-lite** (single-node, controlled pilot traffic, local
observability, rotated secrets, TLS available, secure mode proven live) —
**still conditional for full production** until TODOs 1–8 are closed on target
infrastructure. The two evidence gaps that most deserve early closure are the
completed CVE scan (Item 4) and an SLA-backed load test on production-sized
Postgres (Items 6–7 show the engine itself is no longer the bottleneck; the
shared DB and relay/limiter sizing are).

**Addendum (pg_hba)**: dev volume pg_hba was trust on local/loopback (any password accepted there); switched to scram-sha-256 + reload and POSTGRES_HOST_AUTH_METHOD in compose. Verified wrong-password rejection and app health.
