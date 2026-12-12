# ADR 0006 — PII-safe logging

## Context
Transactions carry customer ids, device ids and amounts. Logs must not become a second,
uncontrolled copy of customer data.

## Decision
- Never log a full transaction, a customer id in plain text at INFO, or a device id.
- Log a transaction id and, where a customer must be identifiable, a hash of the id.
- Rule outcomes are persisted (fraud_flag/rule_error), not logged. INFO = lifecycle,
  WARN = rule errors and DLT routing, ERROR = infrastructure failure.
- SLF4J parameterised messages only; no string concatenation.

## Consequences
Incident forensics use the persisted evaluation/flags (with evidence maps) rather than logs.
Analysts needing customer-level detail go through the API/audit tables, where access is scoped.
