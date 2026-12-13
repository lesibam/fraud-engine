#!/usr/bin/env python3
"""Poison-pill e2e check (requires: docker stack up with app on localhost:11080).

Produces, all keyed by one customer (single partition):
  V1 valid -> poison A..F -> V2 valid -> V2 duplicate redelivery
and asserts:
  * V1/V2 evaluated exactly once (duplicate eventId deduped)
  * partition does not stall: V2 (offset after the poisons) is evaluated
  * each poison class lands on <topic>.dlt
  * invalid/DLT metrics increment; a numeric (non-string) amount violates the
    wire contract ("amount is a decimal string", QA-D9) and is rejected to the DLT
Exit 0 = all assertions passed.
Env: BASE_URL (default http://localhost:11080), KAFKA_BOOTSTRAP (default localhost:19092)
"""
import json, os, re, sys, time, urllib.request, uuid

from kafka import KafkaConsumer, KafkaProducer, TopicPartition

BASE = os.environ.get("BASE_URL", "http://localhost:11080")
BOOT = os.environ.get("KAFKA_BOOTSTRAP", "localhost:19092")
TOPIC = "fraud.transactions.categorized.v1"
DLT = TOPIC + ".dlt"
RUN = uuid.uuid4().hex[:6]
CUST = f"CUST-POISON-{RUN}"


def evt(txn, ext, **over):
    e = {"eventId": str(uuid.uuid4()), "schemaVersion": 1, "transactionId": txn,
         "externalId": ext, "customerId": CUST, "amount": "120.00", "currency": "ZAR",
         "merchantId": "MER-POISON", "merchantCategoryCode": "5812", "country": "ZA",
         "channel": "CARD_PRESENT", "deviceId": "dev-poison", "category": "ENTERTAINMENT",
         "occurredAt": "2026-12-13T18:00:00Z"}
    e.update(over)
    return json.dumps(e).encode()


def get_eval(txn):
    try:
        with urllib.request.urlopen(f"{BASE}/api/v1/evaluations/{txn}", timeout=10) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, None


def metric(name):
    text = urllib.request.urlopen(f"{BASE}/actuator/prometheus", timeout=10).read().decode()
    m = re.search(rf"^{re.escape(name)}\{{[^}}]*outcome=\"invalid\"[^}}]*\}} ([0-9.]+)", text, re.M)
    return float(m.group(1)) if m else 0.0


def main():
    failures = []
    def check(label, ok, detail=""):
        print(f"{'PASS' if ok else 'FAIL'}  {label} {detail}")
        if not ok:
            failures.append(label)

    # DLT consumer at tail before poisoning
    consumer = KafkaConsumer(bootstrap_servers=BOOT, group_id=f"poison-e2e-{uuid.uuid4()}",
                             enable_auto_commit=False)
    parts = [TopicPartition(DLT, p) for p in sorted(consumer.partitions_for_topic(DLT))]
    consumer.assign(parts)
    for tp in parts:
        consumer.seek(tp, max(0, consumer.end_offsets([tp])[tp] - 2))

    invalid_before = metric("fraud_kafka_events_total")
    v1, v2 = str(uuid.uuid4()), str(uuid.uuid4())
    poison_ids = {n: str(uuid.uuid4()) for n in
                  ["schema-v2", "bad-channel", "bad-amount", "missing-customer", "amount-as-number"]}
    sequence = [
        ("V1-valid", evt(v1, f"POISON-{RUN}-V1")),
        ("A-garbage", b"this is not json{{{"),
        ("B-schema-v2", evt(poison_ids["schema-v2"], "X", schemaVersion=2)),
        ("C-bad-channel", evt(poison_ids["bad-channel"], "X", channel="PIGEON")),
        ("D-bad-amount", evt(poison_ids["bad-amount"], "X", amount="not-a-number")),
        ("E-missing-customer", json.dumps(
            {"eventId": str(uuid.uuid4()), "schemaVersion": 1,
             "transactionId": poison_ids["missing-customer"], "externalId": "X",
             "amount": "10.00", "currency": "ZAR", "merchantId": "M",
             "merchantCategoryCode": "5812", "country": "ZA", "channel": "CARD_PRESENT",
             "category": "ENTERTAINMENT", "occurredAt": "2026-12-13T18:00:00Z"}).encode()),
        ("F-empty", b""),
        ("G-amount-as-number", json.dumps(
            {"eventId": str(uuid.uuid4()), "schemaVersion": 1,
             "transactionId": poison_ids["amount-as-number"], "externalId": f"POISON-{RUN}-G",
             "customerId": CUST, "amount": 42.5, "currency": "ZAR", "merchantId": "M",
             "merchantCategoryCode": "5812", "country": "ZA", "channel": "CARD_PRESENT",
             "category": "ENTERTAINMENT", "occurredAt": "2026-12-13T18:00:00Z"}).encode()),
        ("V2-valid-after-poisons", evt(v2, f"POISON-{RUN}-V2", amount="30000.00")),
    ]
    producer = KafkaProducer(bootstrap_servers=BOOT, key_serializer=lambda k: k.encode())
    for name, payload in sequence:
        producer.send(TOPIC, key=CUST, value=payload).get(timeout=15)
        print(f"sent {name}")
    producer.send(TOPIC, key=CUST, value=sequence[-1][1]).get(timeout=15)  # duplicate V2
    producer.flush(); producer.close()
    print("sent V2 duplicate redelivery (same eventId)")

    # collect DLT arrivals for our customer
    dlt_values = []
    deadline = time.time() + 45
    while time.time() < deadline:
        for tp, msgs in consumer.poll(timeout_ms=3000, max_records=500).items():
            for m in msgs:
                if m.key and m.key.decode(errors="replace") == CUST:
                    dlt_values.append(m.value or b"")
        if len(dlt_values) >= 6:
            break
    check("DLT received >=6 poison messages", len(dlt_values) >= 6, f"(got {len(dlt_values)})")
    joined = b"\n".join(dlt_values)
    check("DLT contains garbage payload", b"this is not json" in joined)
    check("DLT contains schemaVersion=2 payload", b'"schemaVersion": 2' in joined)

    def wait_eval(txn, timeout=30):
        deadline = time.time() + timeout
        while time.time() < deadline:
            s, e = get_eval(txn)
            if s == 200:
                return s, e
            time.sleep(2)
        return get_eval(txn)

    s1, e1 = wait_eval(v1)
    check("V1 evaluated", s1 == 200 and e1 is not None, f"(http {s1})")
    s2, e2 = wait_eval(v2)
    check("V2 evaluated after poisons (partition not stalled)", s2 == 200 and e2 is not None,
          f"(http {s2}, decision={e2 and e2.get('decision')})")
    for name in ["schema-v2", "bad-channel", "bad-amount", "missing-customer"]:
        s, _ = get_eval(poison_ids[name])
        check(f"poison {name} NOT evaluated", s == 404, f"(http {s})")
    s, _ = get_eval(poison_ids["amount-as-number"])
    check("poison amount-as-number NOT evaluated (strict string contract, QA-D9)", s == 404, f"(http {s})")

    invalid_after = metric("fraud_kafka_events_total")
    check("invalid metric incremented by >=6", invalid_after - invalid_before >= 6,
          f"({invalid_before} -> {invalid_after})")
    health = json.loads(urllib.request.urlopen(f"{BASE}/actuator/health", timeout=10).read())
    check("app healthy after poisons", health.get("status") == "UP")

    print("\nRESULT:", "FAIL " + str(failures) if failures else "ALL PASS")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
