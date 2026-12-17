# Declarative (YAML) rules — extending the engine without code

There are two supported ways to add a fraud rule:

| | Code rule (original) | Declarative YAML rule |
|---|---|---|
| Authoring | Java class implementing `FraudRule` in `domain/rules` | Entry in `src/main/resources/declarative-rules.yaml` |
| Logic | Arbitrary Java (signals, history math) | Condition tree over named facts (below) |
| Registration | `@Bean` in `RuleEngineConfig` | Auto-registered at startup (`DeclarativeRulesConfig`) |
| Threshold tuning | `rule_definition.params` via admin API | Same — leaf `param:` references params; YAML literal is the fallback |
| Enable/mode | Admin API, no redeploy | Identical |
| Review gate | Code review + tests | PR review of YAML + shadow measurement |
| When to use | New signals/logic that facts can't express | Threshold/list/window conditions over existing facts |

**Governance (both paths):** ship disabled or `SHADOW`, measure fire rate via
`GET /api/v1/stats/rule-hits`, then enable. YAML changes require a redeploy of the
*rules file* (it's in the jar) but **not** of logic; threshold-only changes after that
are param overrides via `PUT /api/v1/rules/{id}`.

## File format (`declarative-rules.yaml`)

```yaml
rules:
  - id: night-time-high-value        # unique, must not collide with code rule ids
    version: 1
    severity: HIGH                   # LOW | MEDIUM | HIGH | CRITICAL
    score: 25                        # 0..100 contribution
    message: "Human-readable reason shown in UI/audit."
    signals: []                      # RECENT_TRANSACTIONS | MERCHANT_HISTORY | BASELINE_STATS | LAST_LOCATION | AUTH_EVENTS | MERCHANT_GLOBAL_STATS | DEVICE_NETWORK
    all:                             # or: any: [...]  (nestable)
      - fact: hourUtc
        op: between                  # EQ NE GT GTE LT LTE IN NOT_IN BETWEEN IS_TRUE IS_FALSE
        values: [0, 3]
      - fact: amount
        op: gte
        value: 10000                 # literal fallback…
        param: minAmount             # …overridden by rule_definition.params.minAmount when present
        currency: ZAR                # amount/sum facts only match this currency
```

## Facts

| Fact | Type | Meaning (windowed facts count *prior* transactions — subject excluded, like code rules) |
|---|---|---|
| `amount` | decimal | Transaction amount (optionally currency-gated) |
| `currency`, `country`, `previousCountry`, `merchantId`, `merchantCategoryCode`, `channel`, `category`, `customerId` | string | Transaction fields (`previousCountry` unavailable without history) |
| `hourUtc` | int 0–23 | Hour of `occurredAt` in UTC |
| `merchantKnown` | bool | Customer has transacted with this merchant before |
| `hasHistory` | bool | Any prior transaction exists |
| `habitualHour` | bool | Current hour is among the customer's habitual hours |
| `recentCount` / `historyCount` | int | Prior transactions within `window` (ISO-8601, required) |
| `recentSum` | decimal | Sum of prior amounts in `window` (filtered to `currency` or the transaction currency) |
| `amountVsMedian` | decimal | Amount ÷ median amount in `window` (default P30D); unavailable without history |
| `minutesSincePrevious` | decimal | Minutes since previous transaction |
| `countryChangedWithin` | bool | Previous country differs and the change was within `window` |
| `distinctCountries` | int | Distinct countries in `window` |
| `structuringCount` | int | Prior txns in `window` with amount in `[threshold×(1−bandPercent/100), threshold)` (options: `threshold`, `bandPercent`) |
| `amountModulo` | decimal | Amount remainder modulo option `modulo` (e.g. round-amount detection) |
| `channelChanged` | bool | Channel differs from the previous transaction's channel |
| `duplicateAmountMerchantCount` | int | Prior txns in `window` with same merchant + amount + currency as the subject |
| `failedAttemptCount` | int | Auth attempts in `window` (required) of `type` (LOGIN_FAILED/PAYMENT_FAILED/ALL; signals: AUTH_EVENTS) |
| `authEventWithin` | bool | An auth event of `type` exists within `window` before the subject (signals: AUTH_EVENTS) |
| `minutesSinceAuthEvent` | decimal | Minutes since the latest auth event of `type` (unavailable when none; signals: AUTH_EVENTS) |
| `merchantRecentCount` | int | Transactions at the subject merchant (all customers) within `window` (signals: MERCHANT_GLOBAL_STATS) |
| `merchantRecentSum` | decimal | Sum of those merchant transactions in `window`, currency-filtered (signals: MERCHANT_GLOBAL_STATS) |
| `sharedDeviceCustomerCount` | int | Distinct *other* customers using the subject device within `window` (signals: DEVICE_NETWORK) |
| `countryShare` | decimal 0–1 | Share of priors in `window` (default P30D) in the subject's country; unavailable with no priors |
| `merchantConcentration` | decimal 0–1 | Share of same-currency spend in `window` going to the subject merchant; unavailable when the total is 0 |

Unavailable facts (no history, currency mismatch, missing window value) make the leaf
**not pass** — the declarative equivalent of a code rule's `NotFired` on insufficient
data. A `param` of the wrong type raises `RuleEvaluationException` → the engine records
the rule `Errored` and fails open, exactly like code rules.

## Worked examples (shipped in `declarative-rules.yaml`, seeded disabled/SHADOW by V9)

- `night-time-high-value` — `hourUtc ∈ [0,3]` AND `amount ≥ 10000 ZAR` (no signals needed)
- `high-value-new-merchant` — the declarative twin of the code rule:
  `hasHistory ∧ ¬merchantKnown ∧ amount ≥ param:minAmount (default 5000) ZAR`

## Adding a code rule instead (the original path)

1. `final class …Rule implements FraudRule` in `domain/rules` — pure, params-only thresholds.
2. Register the bean in `config/RuleEngineConfig`.
3. Seed a `rule_definition` row (Flyway migration) — ship disabled/`SHADOW`.
4. Unit tests (fires / not-fires / boundary / insufficient history).
5. Enable via admin API after shadow measurement — no restart (30 s registry poll).
