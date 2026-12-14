#!/usr/bin/env python3
"""Synthetic financial-fraud benchmark generator (fixed seed 20261214).

Produces 500 scenarios / ~2,500 events across 10 families in JSON (full +
scenarios), CSV tables and SQLite. All entities are fictional; amounts ZAR.
This is the dataset pipeline from the benchmark proposal — event sequences are
synthetic templates (amounts are sampled, not crafted per scenario), so use it
for pipeline/integration benchmarking and coarse classification agreement,
not as verified fraud labels. Run: python3 generate_benchmark.py
Output dir: financial_fraud_test_pack/ (next to this script).
"""
import csv
import json
import random
import sqlite3
from datetime import datetime, timedelta, timezone
from pathlib import Path

random.seed(20261214)
OUT = Path(__file__).resolve().parent / "financial_fraud_test_pack"
OUT.mkdir(exist_ok=True)

FAMILIES = [
    ("BANKING", "Banking transaction anomalies", [
        "unusual_amount", "dormant_account", "rapid_transfers",
        "unusual_beneficiary", "deposit_withdrawal"
    ]),
    ("CARD", "Card and payment fraud", [
        "card_testing_indicator", "unusual_online_activity",
        "duplicate_payment", "unusual_refund", "card_spending_anomaly"
    ]),
    ("AML", "AML and money laundering indicators", [
        "multiple_funding_sources", "pass_through_activity",
        "circular_funds_indicator", "unusual_cash_activity",
        "counterparty_risk"
    ]),
    ("ATO", "Account takeover", [
        "new_device", "credential_change", "unusual_session",
        "beneficiary_change", "unusual_transfer"
    ]),
    ("MERCHANT", "Merchant and business fraud", [
        "volume_anomaly", "refund_anomaly", "merchant_mismatch",
        "unusual_customer_concentration", "payment_disputes"
    ]),
    ("INSIDER", "Insider and employee risk", [
        "unusual_access", "manual_adjustment",
        "approval_anomaly", "unusual_reversal",
        "customer_record_change"
    ]),
    ("NETWORK", "Network and coordinated fraud", [
        "shared_device", "shared_beneficiary",
        "account_relationship_anomaly", "counterparty_cluster",
        "unusual_fund_flow"
    ]),
    ("IDENTITY", "Identity and onboarding fraud", [
        "identity_inconsistency", "shared_contact_details",
        "duplicate_identity_indicator", "unusual_onboarding",
        "profile_anomaly"
    ]),
    ("COMPOUND", "Cross-domain compound fraud", [
        "cross_channel_anomaly", "behavioural_deviation",
        "counterparty_risk", "unusual_transaction_sequence",
        "correlated_activity"
    ]),
    ("BENIGN", "Legitimate activity and false positives", [
        "salary_payment", "property_payment",
        "seasonal_business_activity", "family_transfer",
        "legitimate_travel"
    ])
]

SEQUENCES = {
    "BANKING": ["deposit", "eft_in", "eft_out", "eft_out", "withdrawal"],
    "CARD": ["card_payment", "card_payment", "card_decline",
             "card_payment", "refund"],
    "AML": ["eft_in", "eft_in", "eft_out", "eft_out", "balance_check"],
    "ATO": ["login", "profile_change", "beneficiary_add",
            "eft_out", "eft_out"],
    "MERCHANT": ["merchant_payment", "merchant_payment",
                 "merchant_payment", "refund", "refund"],
    "INSIDER": ["employee_login", "record_change",
                "manual_adjustment", "approval", "reversal"],
    "NETWORK": ["eft_in", "eft_in", "eft_out",
                "eft_out", "eft_out"],
    "IDENTITY": ["account_opening", "profile_change",
                 "device_registration", "eft_in", "eft_out"],
    "COMPOUND": ["login", "card_payment", "eft_in",
                 "beneficiary_add", "eft_out"],
    "BENIGN": ["salary_payment", "card_payment",
               "eft_out", "card_payment", "balance_check"]
}

ALERTS = {
    "BANKING": ["transaction_anomaly", "velocity_anomaly"],
    "CARD": ["payment_anomaly", "card_behaviour_anomaly"],
    "AML": ["source_of_funds_review", "fund_flow_anomaly"],
    "ATO": ["account_security_anomaly", "unauthorised_activity_indicator"],
    "MERCHANT": ["merchant_behaviour_anomaly", "refund_review"],
    "INSIDER": ["employee_activity_anomaly", "operational_control_review"],
    "NETWORK": ["network_relationship_anomaly", "linked_account_review"],
    "IDENTITY": ["identity_review", "onboarding_anomaly"],
    "COMPOUND": ["cross_domain_risk", "behavioural_anomaly"],
    "BENIGN": []
}


def money():
    return random.choice([
        150, 450, 850, 1200, 2500, 4800, 7500,
        12500, 25000, 48000, 85000, 150000
    ])


def create_dataset():
    scenarios = []
    events = []
    customers = []
    accounts = []
    merchants = []
    devices = []

    start = datetime(2026, 1, 1, tzinfo=timezone.utc)

    for family_index, (code, name, indicators) in enumerate(FAMILIES):

        for i in range(50):
            number = family_index * 50 + i + 1

            sid = f"SCN-{number:04d}"
            cid = f"CUS-{number:05d}"
            aid = f"ACC-{number:05d}"
            did = f"DEV-{number:05d}"
            mid = f"MER-{number:05d}"
            bid = f"BEN-{number:05d}"

            benign = code == "BENIGN"

            customers.append({
                "customer_id": cid,
                "customer_type": random.choice(
                    ["individual", "business"]
                ),
                "country": random.choice(
                    ["ZA", "GB", "US", "KE", "NG"]
                ),
                "risk_category": "low" if benign else "unclassified",
                "account_age_days": random.randint(30, 2500),
                "synthetic": True
            })

            accounts.append({
                "account_id": aid,
                "customer_id": cid,
                "currency": "ZAR",
                "account_status": "active",
                "synthetic": True
            })

            devices.append({
                "device_id": did,
                "customer_id": cid,
                "device_type": random.choice(
                    ["mobile", "desktop", "tablet"]
                ),
                "synthetic": True
            })

            merchants.append({
                "merchant_id": mid,
                "category": random.choice(
                    ["retail", "travel", "groceries",
                     "electronics", "professional_services"]
                ),
                "synthetic": True
            })

            base = start + timedelta(days=number)
            sequence = SEQUENCES[code]

            scenario_events = []

            for j, event_type in enumerate(sequence):
                timestamp = base + timedelta(
                    hours=j * random.randint(2, 8)
                )

                amount = money()

                if benign:
                    amount = random.choice(
                        [450, 850, 1200, 2500, 7500, 12500]
                    )

                event = {
                    "event_id": f"EVT-{number:04d}-{j+1:02d}",
                    "scenario_id": sid,
                    "customer_id": cid,
                    "account_id": aid,
                    "event_type": event_type,
                    "amount": amount,
                    "currency": "ZAR",
                    "timestamp": timestamp.isoformat(),
                    "channel": random.choice(
                        ["mobile", "online", "branch", "pos"]
                    ),
                    "device_id": did,
                    "merchant_id": (
                        mid if "card" in event_type
                        or "merchant" in event_type
                        or event_type == "refund"
                        else None
                    ),
                    "beneficiary_id": (
                        bid if event_type in
                        ["eft_out", "beneficiary_add"]
                        else None
                    ),
                    "status": random.choice(
                        ["completed", "completed", "completed",
                         "declined"]
                    ),
                    "synthetic": True
                }

                scenario_events.append(event)
                events.append(event)

            suspicious = not benign

            scenario = {
                "scenario_id": sid,
                "family": code,
                "category": name,
                "description": (
                    f"{name}: synthetic scenario variation {i+1}"
                ),
                "difficulty": random.choice(
                    ["basic", "intermediate", "advanced",
                     "expert"]
                ),
                "expected_classification": (
                    "suspicious" if suspicious else "legitimate"
                ),
                "expected_severity": (
                    random.choice(["medium", "high", "critical"])
                    if suspicious else "none"
                ),
                "expected_alerts": ALERTS[code],
                "expected_indicators": [
                    indicators[i % len(indicators)]
                ],
                "human_review_expected": suspicious,
                "customer_id": cid,
                "account_id": aid,
                "beneficiary_id": bid,
                "event_count": len(scenario_events),
                "events": scenario_events,
                "synthetic": True
            }

            scenarios.append(scenario)

    return scenarios, events, customers, accounts, merchants, devices


scenarios, events, customers, accounts, merchants, devices = (
    create_dataset()
)

with open(OUT / "scenarios.json", "w") as f:
    json.dump(scenarios, f, indent=2)

with open(OUT / "full_dataset.json", "w") as f:
    json.dump({
        "scenarios": scenarios,
        "events": events,
        "customers": customers,
        "accounts": accounts,
        "merchants": merchants,
        "devices": devices
    }, f, indent=2)

tables = {
    "scenarios": scenarios,
    "events": events,
    "customers": customers,
    "accounts": accounts,
    "merchants": merchants,
    "devices": devices
}

for table_name, records in tables.items():
    rows = [
        {k: json.dumps(v) if isinstance(v, (list, dict))
         else v for k, v in row.items()
         if k != "events"}
        for row in records
    ]

    if rows:
        with open(OUT / f"{table_name}.csv", "w",
                  newline="") as f:
            writer = csv.DictWriter(
                f, fieldnames=list(rows[0].keys())
            )
            writer.writeheader()
            writer.writerows(rows)

db = sqlite3.connect(OUT / "fraud_benchmark.db")

for table_name, records in tables.items():
    db.execute(f"DROP TABLE IF EXISTS {table_name}")

    rows = [
        {k: json.dumps(v) if isinstance(v, (list, dict))
         else v for k, v in row.items()
         if k != "events"}
        for row in records
    ]

    if rows:
        columns = list(rows[0].keys())
        definitions = ", ".join(
            f'"{c}" TEXT' for c in columns
        )
        db.execute(
            f'CREATE TABLE "{table_name}" ({definitions})'
        )

        placeholders = ", ".join(["?"] * len(columns))
        names = ", ".join(f'"{c}"' for c in columns)

        db.executemany(
            f'INSERT INTO "{table_name}" ({names}) '
            f'VALUES ({placeholders})',
            [[str(row.get(c, "")) for c in columns]
             for row in rows]
        )

db.commit()
db.close()

manifest = {
    "dataset": "Universal Financial Fraud Benchmark",
    "version": "1.0",
    "seed": 20261214,
    "scenario_count": len(scenarios),
    "event_count": len(events),
    "suspicious_count": sum(
        s["expected_classification"] == "suspicious"
        for s in scenarios
    ),
    "legitimate_count": sum(
        s["expected_classification"] == "legitimate"
        for s in scenarios
    ),
    "currency": "ZAR",
    "synthetic_only": True,
    "formats": ["JSON", "CSV", "SQLite"],
    "note": "Synthetic benchmark, not verified fraud labels"
}

with open(OUT / "manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)

print(json.dumps(manifest, indent=2))
print(f"\nDataset created in: {OUT.resolve()}")
