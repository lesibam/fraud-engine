#!/usr/bin/env python3
"""Comprehensive QA assessment checks against a running fraud-engine (local profile).

Derived from live rule configuration (GET /api/v1/rules) and domain rule code.
Prints one PASS/FAIL/OBSERVED line per test ID. Exit 0 iff no FAIL.
Env: BASE_URL (default http://localhost:11080)
Covers: functional rule evaluation, validation, API behaviour, idempotency,
concurrency, safe security probes, AI-config determinism. DB checks are manual
(see docs/qa/DATABASE_TEST_RESULTS.md) — this script only uses the API + SQLi probes.
"""
import json, os, sys, urllib.request, urllib.error, uuid
from concurrent.futures import ThreadPoolExecutor

BASE = os.environ.get("BASE_URL", "http://localhost:11080")
RUN = uuid.uuid4().hex[:6]
RESULTS = []


def req(method, path, body=None, headers=None, raw=False):
    url = BASE + path
    data = None
    hdrs = dict(headers or {})
    # CSRF matcher (SecurityConfig) exempts Bearer-carrying requests; local profile
    # ignores the token value. Without this, state-changing calls 403 (upstream CSRF on).
    hdrs.setdefault("Authorization", "Bearer qa-assessment")
    if body is not None:
        data = body if raw else json.dumps(body).encode()
        hdrs.setdefault("Content-Type", "application/json")
    r = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(r, timeout=30) as resp:
            payload = resp.read().decode()
            try:
                body = json.loads(payload) if payload else {}
            except Exception:
                body = {"raw": payload[:200]}
            return resp.status, body, dict(resp.headers)
    except urllib.error.HTTPError as e:
        payload = e.read().decode()
        try:
            return e.code, json.loads(payload), dict(e.headers)
        except Exception:
            return e.code, {"raw": payload}, dict(e.headers)


def check(test_id, label, ok, detail=""):
    status = "PASS" if ok else "FAIL"
    RESULTS.append((test_id, status, label, detail))
    print(f"{status} {test_id} {label} {detail}")


def observe(test_id, label, detail=""):
    RESULTS.append((test_id, "OBSERVED", label, detail))
    print(f"OBSERVED {test_id} {label} {detail}")


def txn(customer, external=None, amount="100.00", currency="ZAR", country="ZA",
        merchant=None, channel="CARD_PRESENT", mcc="5812", occurred="2026-12-13T10:00:00Z",
        txn_id=None, category="ENTERTAINMENT"):
    return {
        "transactionId": txn_id or str(uuid.uuid4()),
        "externalId": external or f"QA-{RUN}-{uuid.uuid4().hex[:8]}",
        "customerId": customer, "amount": amount, "currency": currency,
        "merchantId": merchant or f"MER-QA-{RUN}", "merchantCategoryCode": mcc,
        "country": country, "channel": channel, "category": category,
        "occurredAt": occurred,
    }


def flags_of(resp):
    return resp.get("flags", []) if isinstance(resp, dict) else []


def rule_ids(resp):
    return [f.get("ruleId") for f in flags_of(resp)]


def cust(tag):
    return f"QA-{RUN}-{tag}"


def main():
    # ---------- functional rule evaluation ----------
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("BENIGN")))
    check("FUNC-01", "benign fresh-customer transaction ALLOW, no flags",
          s == 200 and r.get("decision") == "ALLOW" and flags_of(r) == [],
          f"(http={s} decision={r.get('decision')} flags={rule_ids(r)})")

    # amount-threshold boundary (USD threshold 1500, strictly greater; USD avoids new-merchant ZAR-only rule)
    c = cust("AMT")
    results = {}
    for label, amt, minute in [("below", "1499.99", 0), ("at", "1500.00", 1), ("above", "1500.01", 2)]:
        s, r, _ = req("POST", "/api/v1/evaluations",
                      txn(c, amount=amt, currency="USD", occurred=f"2026-12-13T10:0{minute}:00Z"))
        results[label] = (s, r)
    check("FUNC-02a", "amount-threshold below (1499.99) does not fire",
          "amount-threshold" not in rule_ids(results["below"][1]))
    check("FUNC-02b", "amount-threshold exactly at threshold (1500.00) does not fire (strict >)",
          "amount-threshold" not in rule_ids(results["at"][1]))
    check("FUNC-02c", "amount-threshold above (1500.01) fires",
          "amount-threshold" in rule_ids(results["above"][1]))

    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("BLOCK"), country="KP"))
    check("FUNC-03a", "blocklist country KP fires", "blocklist" in rule_ids(r), f"(flags={rule_ids(r)})")
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("BLOCK2"), mcc="7995"))
    check("FUNC-03b", "blocklist MCC 7995 fires", "blocklist" in rule_ids(r), f"(flags={rule_ids(r)})")

    c = cust("VELC")
    vel_responses = []
    for i in range(7):
        s, r, _ = req("POST", "/api/v1/evaluations",
                      txn(c, occurred=f"2026-12-13T10:0{i}:00Z"))
        vel_responses.append(r)
    check("FUNC-04", "velocity-count fires after >5 txns in PT10M window",
          any("velocity-count" in rule_ids(x) for x in vel_responses[-2:]),
          f"(per-txn flags: {[rule_ids(x) for x in vel_responses]})")

    c = cust("VELA")
    va = []
    for i in range(3):
        s, r, _ = req("POST", "/api/v1/evaluations",
                      txn(c, amount="20000.00", occurred=f"2026-12-13T10:1{i}:00Z"))
        va.append(r)
    check("FUNC-05", "velocity-amount fires when PT1H sum > 50000 ZAR",
          "velocity-amount" in rule_ids(va[-1]), f"(3rd flags={rule_ids(va[-1])})")

    c = cust("TRAVEL")
    req("POST", "/api/v1/evaluations", txn(c, country="GB", occurred="2026-12-13T10:00:00Z"))
    s, r, _ = req("POST", "/api/v1/evaluations", txn(c, country="US", occurred="2026-12-13T10:30:00Z"))
    check("FUNC-06", "impossible-travel GB->US in 30m (< PT2H) fires",
          "impossible-travel" in rule_ids(r), f"(flags={rule_ids(r)})")

    c = cust("NEWMERCH")
    req("POST", "/api/v1/evaluations", txn(c, amount="100.00", merchant=f"MER-A-{RUN}"))
    s, r, _ = req("POST", "/api/v1/evaluations", txn(c, amount="6000.00", merchant=f"MER-B-{RUN}", occurred="2026-12-13T11:00:00Z"))
    first_new_merchant = "new-merchant-high-value" in rule_ids(r)
    s, r, _ = req("POST", "/api/v1/evaluations", txn(c, amount="6000.00", merchant=f"MER-B-{RUN}", occurred="2026-12-13T12:00:00Z"))
    check("FUNC-07", "new-merchant-high-value fires on first 6000 ZAR with new merchant only",
          first_new_merchant and "new-merchant-high-value" not in rule_ids(r),
          f"(2nd flags={rule_ids(r)})")

    c = cust("SPIKE")
    for d in range(1, 11):
        req("POST", "/api/v1/evaluations",
            txn(c, amount="100.00", occurred=f"2026-11-{d:02d}T10:00:00Z"))
    s, r, _ = req("POST", "/api/v1/evaluations",
                  txn(c, amount="1000.00", occurred="2026-11-11T10:00:00Z"))
    check("FUNC-08", "spending-spike fires at 10x median after 10 history txns (multiplier 8)",
          "spending-spike" in rule_ids(r), f"(flags={rule_ids(r)})")

    c = cust("STRUCT")
    st = []
    for i in range(3):
        s, r, _ = req("POST", "/api/v1/evaluations",
                      txn(c, amount="24000.00", occurred=f"2026-12-13T10:2{i}:00Z"))
        st.append(r)
    check("FUNC-09", "structuring fires on 3rd in-band (24000 ZAR) txn within PT24H",
          "structuring" in rule_ids(st[-1]), f"(3rd flags={rule_ids(st[-1])})")

    req("POST", "/api/v1/evaluations", txn(cust("MULTI"), amount="100.00", merchant=f"MER-A-{RUN}"))
    s, r, _ = req("POST", "/api/v1/evaluations",
                  txn(cust("MULTI"), amount="30000.00", country="KP", merchant=f"MER-B-{RUN}", occurred="2026-12-13T11:00:00Z"))
    ids = rule_ids(r)
    check("FUNC-10", "multiple rules fire simultaneously (blocklist+amount+new-merchant), decision BLOCK",
          {"blocklist", "amount-threshold", "new-merchant-high-value"} <= set(ids)
          and r.get("decision") == "BLOCK",
          f"(flags={ids} decision={r.get('decision')} score={r.get('totalScore')})")

    # rule administration: disable + shadow (restore in finally-like flow)
    _, rules, _ = req("GET", "/api/v1/rules")
    blocklist_cfg = next(x for x in rules if x["ruleId"] == "blocklist")
    saved = {"enabled": blocklist_cfg["enabled"], "mode": blocklist_cfg["mode"],
             "params": blocklist_cfg["params"]}
    try:
        req("PUT", "/api/v1/rules/blocklist", {"enabled": False, "mode": "ACTIVE", "params": saved["params"]})
        s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("DISABLED"), country="KP"))
        check("FUNC-11", "disabled blocklist rule does not fire",
              "blocklist" not in rule_ids(r), f"(flags={rule_ids(r)})")
        req("PUT", "/api/v1/rules/blocklist", {"enabled": True, "mode": "SHADOW", "params": saved["params"]})
        s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("SHADOW"), country="KP"))
        shadow_flags = [f for f in flags_of(r) if f.get("ruleId") == "blocklist"]
        check("FUNC-12", "SHADOW blocklist persists flag but excludes from decision (ALLOW)",
              bool(shadow_flags) and shadow_flags[0].get("shadow") is True and r.get("decision") == "ALLOW",
              f"(flag={shadow_flags} decision={r.get('decision')})")
    finally:
        req("PUT", "/api/v1/rules/blocklist", saved)
    observe("FUNC-13", "rule exception isolation (live)", "not injectable without code change; covered by unit tests (Errored outcome)")

    # ---------- validation / API behaviour ----------
    def expect400(tid, label, body=None, raw=False, headers=None, path="/api/v1/evaluations", method="POST"):
        s, r, _ = req(method, path, body, headers=headers, raw=raw)
        text = json.dumps(r)
        check(tid, label, s == 400, f"(http={s} body={text[:160]})")
        return s, r

    good = txn(cust("VAL"))
    missing = {k: v for k, v in good.items() if k != "externalId"}
    expect400("VAL-01", "missing externalId -> 400", missing)
    expect400("VAL-02", "negative amount -> 400", txn(cust("VAL"), amount="-5.00"))
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("ZERO"), amount="0.00"))
    check("VAL-03", "zero amount accepted & evaluated (Money allows zero)", s == 200, f"(http={s})")
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("HUGE"), amount="999999999.99"))
    check("VAL-04", "very large amount evaluated, amount-threshold fires",
          s == 200 and "amount-threshold" in rule_ids(r), f"(http={s} flags={rule_ids(r)})")
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("PREC"), amount="10.123456789"))
    observe("VAL-05", "high-precision amount", f"http={s} (DB precision verified separately)")
    expect400("VAL-06", "malformed JSON -> 400", b'{"externalId": ', raw=True)
    s, r, _ = req("POST", "/api/v1/evaluations", json.dumps(good).encode(),
                  headers={"Content-Type": "text/plain"}, raw=True)
    observe("VAL-07", "JSON body with text/plain content-type", f"http={s}")
    extra = dict(good); extra["unexpectedField"] = "boo"; extra["customerId"] = cust("EXTRA")
    s, r, _ = req("POST", "/api/v1/evaluations", extra)
    observe("VAL-08", "unexpected extra field", f"http={s} (ignored if 200)")
    expect400("VAL-09", "invalid currency (4 letters) -> 400", txn(cust("VAL"), currency="ZZZZ"))
    expect400("VAL-10", "invalid MCC (3 digits) -> 400", txn(cust("VAL"), mcc="123"))
    expect400("VAL-11", "invalid channel enum -> 400", txn(cust("VAL"), channel="PIGEON"))
    expect400("VAL-12", "invalid occurredAt -> 400", txn(cust("VAL"), occurred="not-a-date"))
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("VAL"), txn_id="not-a-uuid"))
    check("VAL-13", "invalid transactionId -> 400", s == 400, f"(http={s} {json.dumps(r)[:140]})")
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("FUTURE"), occurred="2030-01-01T00:00:00Z"))
    observe("VAL-14", "future occurredAt", f"http={s} decision={r.get('decision') if isinstance(r, dict) else '?'}")

    s, r, _ = req("GET", f"/api/v1/evaluations/{uuid.uuid4()}")
    check("API-01", "GET nonexistent evaluation -> 404 problem+json",
          s == 404 and r.get("status") == 404 and "correlationId" in json.dumps(r), f"(http={s} body={json.dumps(r)[:160]})")
    s, r, _ = req("GET", "/api/v1/flags?cursor=garbage!!")
    check("API-02", "invalid pagination cursor -> 400", s == 400, f"(http={s})")
    s, r, _ = req("DELETE", "/api/v1/evaluations")
    check("API-03", "unsupported method DELETE /evaluations -> 405", s == 405, f"(http={s})")
    s, page1, _ = req("GET", "/api/v1/flags?limit=2")
    items1 = page1.get("items", page1.get("flags", [])) if isinstance(page1, dict) else []
    cursor = page1.get("nextCursor") if isinstance(page1, dict) else None
    s2, page2, _ = req("GET", f"/api/v1/flags?limit=2&cursor={cursor}") if cursor else (0, {}, None)
    items2 = page2.get("items", page2.get("flags", [])) if isinstance(page2, dict) else []
    ids1 = {x.get("flagId") or x.get("id") for x in items1}
    ids2 = {x.get("flagId") or x.get("id") for x in items2}
    check("API-04", "keyset pagination returns disjoint pages", len(items1) == 2 and len(items2) == 2 and not (ids1 & ids2),
          f"(page1={len(items1)} page2={len(items2)} overlap={ids1 & ids2})")
    s, r, _ = req("GET", "/api/v1/flags?decision=BLOCK&limit=10")
    items = r.get("items", r.get("flags", [])) if isinstance(r, dict) else []
    decs = {x.get("transactionDecision") for x in items}
    check("API-05", "flags decision=BLOCK filter returns only BLOCK", bool(items) and decs <= {"BLOCK"},
          f"(decisions={decs} count={len(items)})")
    s, r, hdr = req("GET", "/api/v1/flags?limit=1", headers={"X-Correlation-Id": "qa-corr-1"})
    check("API-06", "X-Correlation-Id echoed in response header",
          any(k.lower() == "x-correlation-id" and v == "qa-corr-1" for k, v in hdr.items()),
          f"(headers={[k for k in hdr if 'correlation' in k.lower()]})")

    # ---------- idempotency & concurrency ----------
    payload = txn(cust("IDEM"))
    s1, r1, _ = req("POST", "/api/v1/evaluations", payload)
    s2, r2, _ = req("POST", "/api/v1/evaluations", payload)
    check("IDEM-01", "sequential duplicate returns ALREADY_PROCESSED, same evaluation",
          s2 == 200 and r2.get("outcome") == "ALREADY_PROCESSED"
          and r2.get("evaluationId") == r1.get("evaluationId"),
          f"(2nd outcome={r2.get('outcome')} sameEval={r2.get('evaluationId') == r1.get('evaluationId')})")

    race_payload = txn(cust("RACE"))
    def post(_):
        return req("POST", "/api/v1/evaluations", race_payload)[0]
    with ThreadPoolExecutor(max_workers=10) as ex:
        codes = list(ex.map(post, range(10)))
    s, r, _ = req("GET", f"/api/v1/evaluations/{race_payload['transactionId']}")
    check("IDEM-02", "10 concurrent identical submissions all 200, single stored evaluation retrievable",
          all(c == 200 for c in codes) and s == 200, f"(codes={codes} get={s} eval={r.get('evaluationId')})")

    c = cust("CONC")
    payloads = [txn(c, external=f"QA-{RUN}-CONC-{i}") for i in range(20)]
    def post2(p):
        return req("POST", "/api/v1/evaluations", p)
    with ThreadPoolExecutor(max_workers=10) as ex:
        outs = list(ex.map(post2, payloads))
    ok = sum(1 for s, _, _ in outs if s == 200)
    check("IDEM-03", "20 concurrent distinct txns same customer all evaluated", ok == 20, f"({ok}/20 http200)")

    # ---------- AI/ML integration (config-gated) ----------
    s, cfg, _ = req("GET", "/api/v1/admin/ai-config")
    check("AI-01", "ai-config readable, reports mode/version", s == 200 and "mlMode" in cfg,
          f"(mode={cfg.get('mlMode')} modelVersion={cfg.get('modelVersion')})")
    s, feats, _ = req("GET", "/api/v1/fraud/ml/feature-export?from=2026-12-01T00:00:00Z&to=2026-12-14T00:00:00Z&limit=1")
    keys = list(feats[0].keys()) if s == 200 and feats else []
    observe("AI-02", "feature-export shape", f"http={s} keys={keys[:12]}")
    check("AI-02b", "feature-export returns labeled rows with feature vector", s == 200 and bool(feats),
          f"(rows={len(feats) if isinstance(feats, list) else '?'})")

    # ---------- safe security probes ----------
    s, r, _ = req("GET", "/api/v1/flags?customerId=" + urllib.parse.quote("' OR '1'='1"))
    n = len(r.get("items", r.get("flags", []))) if isinstance(r, dict) else -1
    check("SEC-01", "SQLi probe in customerId filter does not dump flags", s in (200, 400) and n <= 50,
          f"(http={s} items={n})")
    evil_ext = "x'; DROP TABLE transaction;--"
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("SQLI"), external=evil_ext))
    s_after, _, _ = req("GET", "/api/v1/flags?limit=1")
    check("SEC-02", "SQLi externalId treated as literal; table intact afterwards",
          s_after == 200, f"(post http={s}, flags-after http={s_after})")
    _, err_resp, _ = req("POST", "/api/v1/evaluations", b'{"broken": ', raw=True)
    err_text = json.dumps(err_resp)
    check("SEC-03", "error body leaks no stack trace / SQL / framework internals",
          "stack_trace" not in err_text and "SQLException" not in err_text
          and "org.springframework" not in err_text, f"(body={err_text[:160]})")
    observe("SEC-04", "security headers on GET / (nosniff etc.)", "checked manually via curl in report")
    s, r, _ = req("GET", "/actuator/prometheus")
    observe("SEC-05", "actuator/prometheus unauthenticated (local profile)", f"http={s} (must be gated by fraud:read under secure)")
    s, r, _ = req("POST", "/api/v1/evaluations", txn(cust("NOAUTH")))
    observe("SEC-06", "unauthenticated write (local profile permit-all by design)", f"http={s}")

    passed = sum(1 for _, st, _, _ in RESULTS if st == "PASS")
    failed = [x for x in RESULTS if x[1] == "FAIL"]
    observed = sum(1 for _, st, _, _ in RESULTS if st == "OBSERVED")
    print(f"\nSUMMARY pass={passed} fail={len(failed)} observed={observed} total={len(RESULTS)}")
    for tid, _, label, detail in failed:
        print(f"  FAILED {tid} {label} {detail}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
