package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.rule.CustomerHistory;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.RuleParameters;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A {@link FraudRule} interpreted from a {@link DeclarativeRuleSpec} (YAML-authored).
 * Stateless and pure (D1): facts are computed only from the transaction + history
 * snapshot. A fact that is unavailable (e.g. no median without history, currency
 * mismatch on an amount condition) makes its leaf <em>not pass</em> — never a guess,
 * never a throw for missing data. Misconfiguration (a {@code param} of the wrong type)
 * throws {@link com.druzod.fraud.engine.domain.rule.RuleEvaluationException} via
 * parameter resolution, which the engine records as {@code Errored} (D3), exactly like
 * code rules.
 *
 * <p>Windowed facts count <em>prior</em> transactions only (the subject is not in the
 * snapshot — same convention as the code rules, which add +1 where inclusive counting
 * is wanted). E.g. velocity-count equivalence: {@code recentCount(PT10M) > 5}.</p>
 */
public final class DeclarativeRule implements FraudRule {

    private final DeclarativeRuleSpec spec;
    private final RuleId id;

    public DeclarativeRule(DeclarativeRuleSpec spec) {
        this.spec = java.util.Objects.requireNonNull(spec, "spec");
        this.id = new RuleId(spec.id());
    }

    public DeclarativeRuleSpec spec() {
        return spec;
    }

    @Override
    public RuleId id() {
        return id;
    }

    @Override
    public int version() {
        return spec.version();
    }

    @Override
    public Set<Signal> requiredSignals() {
        return spec.signals();
    }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var evidence = new LinkedHashMap<String, Object>();
        boolean fired = evalNode(spec.condition(), ctx, evidence);
        if (!fired) {
            return new RuleOutcome.NotFired(id, version());
        }
        return new RuleOutcome.Fired(id, version(), spec.severity(), spec.score(),
                spec.message(), evidence);
    }

    private boolean evalNode(DeclarativeRuleSpec.ConditionNode node, RuleContext ctx,
                             Map<String, Object> evidence) {
        if (node instanceof DeclarativeRuleSpec.All all) {
            var local = new LinkedHashMap<String, Object>();
            for (var child : all.children()) {
                if (!evalNode(child, ctx, local)) {
                    return false;
                }
            }
            evidence.putAll(local);
            return true;
        }
        if (node instanceof DeclarativeRuleSpec.Any any) {
            var local = new LinkedHashMap<String, Object>();
            boolean anyPassed = false;
            for (var child : any.children()) {
                var childEvidence = new LinkedHashMap<String, Object>();
                if (evalNode(child, ctx, childEvidence)) {
                    anyPassed = true;
                    local.putAll(childEvidence);
                }
            }
            if (anyPassed) {
                evidence.putAll(local);
            }
            return anyPassed;
        }
        return evalLeaf((DeclarativeRuleSpec.Leaf) node, ctx, evidence);
    }

    private boolean evalLeaf(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx,
                             Map<String, Object> evidence) {
        var fact = factValue(leaf, ctx);
        if (fact.isEmpty()) {
            return false;
        }
        var actual = fact.get();
        boolean pass = switch (actual) {
            case BigDecimal decimal -> compareDecimal(leaf, decimal, ctx.parameters());
            case Boolean bool -> switch (leaf.op()) {
                case "ISTRUE", "EQ" -> bool;
                case "ISFALSE", "NE" -> !bool;
                default -> false;
            };
            case String string -> compareString(leaf, string, ctx.parameters());
            default -> false;
        };
        if (pass) {
            evidence.put(leaf.fact(), actual instanceof BigDecimal d
                    ? d.stripTrailingZeros().toPlainString() : actual);
        }
        return pass;
    }

    /** Expected decimal for a leaf: param override (if configured+present) else YAML literal. */
    private BigDecimal expectedDecimal(DeclarativeRuleSpec.Leaf leaf, RuleParameters params) {
        if (leaf.param() != null) {
            Object raw = params.orElse(leaf.param(), null);
            if (raw != null) {
                try {
                    return new BigDecimal(String.valueOf(raw).trim());
                } catch (NumberFormatException e) {
                    throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                            "parameter '" + leaf.param() + "' is not a decimal: " + raw, e);
                }
            }
        }
        if (leaf.value() == null) {
            throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                    "leaf for fact '" + leaf.fact() + "' has neither value nor resolvable param '" + leaf.param() + "'");
        }
        return new BigDecimal(String.valueOf(leaf.value()).trim());
    }

    private java.util.Set<String> expectedStrings(DeclarativeRuleSpec.Leaf leaf, RuleParameters params) {
        if (leaf.param() != null) {
            Object raw = params.orElse(leaf.param(), null);
            if (raw != null) {
                var out = new java.util.LinkedHashSet<String>();
                if (raw instanceof Iterable<?> items) {
                    for (Object o : items) {
                        out.add(String.valueOf(o));
                    }
                } else {
                    out.add(String.valueOf(raw));
                }
                return out;
            }
        }
        return new java.util.LinkedHashSet<>(leaf.values());
    }

    private boolean compareDecimal(DeclarativeRuleSpec.Leaf leaf, BigDecimal actual, RuleParameters params) {
        if ("BETWEEN".equals(leaf.op())) {
            if (leaf.values().size() != 2) {
                throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                        "BETWEEN on fact '" + leaf.fact() + "' requires exactly 2 values");
            }
            var lo = new BigDecimal(leaf.values().get(0));
            var hi = new BigDecimal(leaf.values().get(1));
            return actual.compareTo(lo) >= 0 && actual.compareTo(hi) <= 0;
        }
        int cmp = actual.compareTo(expectedDecimal(leaf, params));
        return switch (leaf.op()) {
            case "EQ" -> cmp == 0;
            case "NE" -> cmp != 0;
            case "GT" -> cmp > 0;
            case "GTE" -> cmp >= 0;
            case "LT" -> cmp < 0;
            case "LTE" -> cmp <= 0;
            default -> false;
        };
    }

    private boolean compareString(DeclarativeRuleSpec.Leaf leaf, String actual, RuleParameters params) {
        return switch (leaf.op()) {
            case "EQ" -> actual.equalsIgnoreCase(expectedString(leaf, params));
            case "NE" -> !actual.equalsIgnoreCase(expectedString(leaf, params));
            case "IN" -> expectedStrings(leaf, params).stream().anyMatch(actual::equalsIgnoreCase);
            case "NOTIN" -> expectedStrings(leaf, params).stream().noneMatch(actual::equalsIgnoreCase);
            default -> false;
        };
    }

    private String expectedString(DeclarativeRuleSpec.Leaf leaf, RuleParameters params) {
        if (leaf.param() != null) {
            Object raw = params.orElse(leaf.param(), null);
            if (raw != null) {
                return String.valueOf(raw);
            }
        }
        if (leaf.value() == null) {
            throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                    "leaf for fact '" + leaf.fact() + "' has neither value nor resolvable param '" + leaf.param() + "'");
        }
        return String.valueOf(leaf.value());
    }

    /** Computes a fact, or empty when unavailable with this snapshot (leaf then does not pass). */
    private Optional<Object> factValue(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var txn = ctx.transaction();
        var history = ctx.history();
        return switch (leaf.fact()) {
            case "amount" -> currencyMatches(leaf, txn.amount().currency())
                    ? Optional.of(txn.amount().amount()) : Optional.empty();
            case "currency" -> Optional.of(txn.amount().currency());
            case "country" -> Optional.of(txn.country().value());
            case "previousCountry" -> history.previousTransaction()
                    .map(p -> (Object) p.country().value());
            case "merchantId" -> Optional.of(txn.merchantId().value());
            case "merchantCategoryCode" -> Optional.of(txn.merchantCategoryCode());
            case "channel" -> Optional.of(txn.channel().name());
            case "category" -> Optional.of(txn.category().name());
            case "customerId" -> Optional.of(txn.customerId().value());
            case "hourUtc" -> Optional.of(BigDecimal.valueOf(txn.occurredAt().atOffset(ZoneOffset.UTC).getHour()));
            case "merchantKnown" -> Optional.of(history.hasTransactedWith(txn.merchantId()));
            case "hasHistory" -> Optional.of(history.previousTransaction().isPresent());
            case "habitualHour" -> Optional.of(
                    history.habitualHours().contains(txn.occurredAt().atOffset(ZoneOffset.UTC).getHour()));
            case "recentCount", "historyCount" ->
                    Optional.of(BigDecimal.valueOf(history.countWithin(leaf.window())));
            case "recentSum" -> Optional.of(sumWithin(history, leaf, txn.amount().currency()));
            case "distinctCountries" ->
                    Optional.of(BigDecimal.valueOf(history.countriesWithin(leaf.window()).size()));
            case "amountVsMedian" -> amountVsMedian(leaf, ctx);
            case "minutesSincePrevious" -> history.previousTransaction()
                    .map(p -> (Object) BigDecimal.valueOf(
                            Duration.between(p.occurredAt(), txn.occurredAt()).toMinutes()));
            case "countryChangedWithin" -> Optional.of(countryChangedWithin(leaf, ctx));
            case "structuringCount" -> Optional.of(BigDecimal.valueOf(structuringCount(leaf, ctx)));
            case "amountModulo" -> Optional.of(txn.amount().amount().remainder(optionDecimal(leaf, "modulo")));
            case "channelChanged" -> Optional.of(history.previousTransaction()
                    .map(prev -> !prev.channel().equals(txn.channel())).orElse(false));
            case "duplicateAmountMerchantCount" -> Optional.of(BigDecimal.valueOf(
                    duplicateAmountMerchantCount(leaf, ctx)));
            case "failedAttemptCount" -> Optional.of(BigDecimal.valueOf(authCount(leaf, ctx)));
            case "authEventWithin" -> Optional.of(authWithin(leaf, ctx));
            case "minutesSinceAuthEvent" -> minutesSinceAuthEvent(leaf, ctx);
            case "merchantRecentCount" -> Optional.of(BigDecimal.valueOf(
                    ctx.history().merchantPrior().stream()
                            .filter(t -> !t.occurredAt().isBefore(ctx.transaction().occurredAt().minus(leaf.window())))
                            .count()));
            case "merchantRecentSum" -> Optional.of(merchantRecentSum(leaf, ctx));
            case "sharedDeviceCustomerCount" -> Optional.of(BigDecimal.valueOf(sharedDeviceCustomers(leaf, ctx)));
            case "countryShare" -> countryShare(leaf, ctx);
            case "merchantConcentration" -> merchantConcentration(leaf, ctx);
            case "inflowSum" -> Optional.of(flowSum(leaf, ctx, com.druzod.fraud.engine.domain.model.FlowType.CREDIT));
            case "outflowSum" -> Optional.of(flowSum(leaf, ctx, com.druzod.fraud.engine.domain.model.FlowType.DEBIT));
            case "balanceDepletionRatio" -> balanceDepletionRatio(leaf, ctx);
            case "minutesSinceLastFlow" -> minutesSinceLastFlow(leaf, ctx);
            case "beneficiarySenderCount" -> Optional.of(BigDecimal.valueOf(beneficiarySenderCount(leaf, ctx)));
            case "merchantRefundRatio" -> merchantRefundRatio(leaf, ctx);
            case "merchantChargebackCount" -> Optional.of(BigDecimal.valueOf(merchantChargebackCount(leaf, ctx)));
            default -> Optional.empty();
        };
    }

    private boolean currencyMatches(DeclarativeRuleSpec.Leaf leaf, String actualCurrency) {
        return leaf.currency() == null || leaf.currency().equalsIgnoreCase(actualCurrency);
    }

    private BigDecimal sumWithin(CustomerHistory history, DeclarativeRuleSpec.Leaf leaf, String fallbackCurrency) {
        var currency = leaf.currency() != null ? leaf.currency() : fallbackCurrency;
        var sum = BigDecimal.ZERO;
        for (var t : history.within(leaf.window())) {
            if (t.amount().currency().equalsIgnoreCase(currency)) {
                sum = sum.add(t.amount().amount());
            }
        }
        return sum;
    }

    private Optional<Object> amountVsMedian(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var window = leaf.window() != null ? leaf.window() : Duration.ofDays(30);
        var median = ctx.history().medianAmount(window);
        if (median.isEmpty() || median.get().amount().signum() == 0
                || !currencyMatches(leaf, ctx.transaction().amount().currency())) {
            return Optional.empty();
        }
        var ratio = ctx.transaction().amount().amount()
                .divide(median.get().amount(), MathContext.DECIMAL64);
        return Optional.of(ratio);
    }

    private boolean countryChangedWithin(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var window = leaf.window();
        if (window == null) {
            throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                    "fact 'countryChangedWithin' requires a window");
        }
        var prev = ctx.history().previousTransaction();
        if (prev.isEmpty() || prev.get().country().equals(ctx.transaction().country())) {
            return false;
        }
        return Duration.between(prev.get().occurredAt(), ctx.transaction().occurredAt()).compareTo(window) < 0;
    }

    private long structuringCount(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var threshold = optionDecimal(leaf, "threshold");
        var bandPercent = leaf.options().containsKey("bandPercent")
                ? optionDecimal(leaf, "bandPercent") : BigDecimal.TEN;
        var currency = leaf.currency() != null ? leaf.currency() : ctx.transaction().amount().currency();
        var lowerBound = threshold.multiply(BigDecimal.ONE.subtract(
                bandPercent.divide(BigDecimal.valueOf(100), MathContext.DECIMAL64)));
        long count = 0;
        for (var t : ctx.history().within(leaf.window())) {
            var amt = t.amount();
            if (amt.currency().equalsIgnoreCase(currency)
                    && amt.amount().compareTo(lowerBound) >= 0
                    && amt.amount().compareTo(threshold) < 0) {
                count++;
            }
        }
        return count;
    }

    private BigDecimal optionDecimal(DeclarativeRuleSpec.Leaf leaf, String key) {
        var raw = leaf.options().get(key);
        if (raw == null) {
            throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                    "fact '" + leaf.fact() + "' requires option '" + key + "'");
        }
        return new BigDecimal(String.valueOf(raw).trim());
    }

    // --- Phase B1 auth facts ---

    private java.util.Set<com.druzod.fraud.engine.domain.model.AuthEventType> authTypeFilter(
            DeclarativeRuleSpec.Leaf leaf, boolean failedOnly) {
        var raw = leaf.options().get("type");
        if (raw == null || String.valueOf(raw).isBlank()) {
            throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                    "fact '" + leaf.fact() + "' requires option 'type'");
        }
        String type = String.valueOf(raw).trim().toUpperCase(java.util.Locale.ROOT);
        if ("ALL".equals(type)) {
            // failedAttemptCount ALL = both failure kinds combined (not every event type).
            return failedOnly
                    ? java.util.Set.of(com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED,
                            com.druzod.fraud.engine.domain.model.AuthEventType.PAYMENT_FAILED)
                    : java.util.EnumSet.allOf(com.druzod.fraud.engine.domain.model.AuthEventType.class);
        }
        try {
            var parsed = com.druzod.fraud.engine.domain.model.AuthEventType.valueOf(type);
            if (failedOnly && parsed != com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED
                    && parsed != com.druzod.fraud.engine.domain.model.AuthEventType.PAYMENT_FAILED) {
                throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                        "fact 'failedAttemptCount' type must be LOGIN_FAILED, PAYMENT_FAILED or ALL, got: " + type);
            }
            return java.util.Set.of(parsed);
        } catch (IllegalArgumentException e) {
            throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                    "fact '" + leaf.fact() + "' has unknown auth type: " + type, e);
        }
    }

    private java.time.Duration requiredWindow(DeclarativeRuleSpec.Leaf leaf) {
        if (leaf.window() == null) {
            throw new com.druzod.fraud.engine.domain.rule.RuleEvaluationException(
                    "fact '" + leaf.fact() + "' requires a window");
        }
        return leaf.window();
    }

    private long authCount(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var window = requiredWindow(leaf);
        var types = authTypeFilter(leaf, true);
        var from = ctx.transaction().occurredAt().minus(window);
        long count = 0;
        for (var attempt : ctx.history().authAttempts()) {
            if (types.contains(attempt.type()) && !attempt.occurredAt().isBefore(from)) {
                count++;
            }
        }
        return count;
    }

    private boolean authWithin(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var window = requiredWindow(leaf);
        var types = authTypeFilter(leaf, false);
        var from = ctx.transaction().occurredAt().minus(window);
        for (var attempt : ctx.history().authAttempts()) {
            if (types.contains(attempt.type()) && !attempt.occurredAt().isBefore(from)) {
                return true;
            }
        }
        return false;
    }

    private Optional<Object> minutesSinceAuthEvent(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var types = authTypeFilter(leaf, false);
        java.time.Instant latest = null;
        for (var attempt : ctx.history().authAttempts()) {
            if (types.contains(attempt.type())
                    && (latest == null || attempt.occurredAt().isAfter(latest))) {
                latest = attempt.occurredAt();
            }
        }
        if (latest == null) {
            return Optional.empty();
        }
        return Optional.of((Object) BigDecimal.valueOf(
                Duration.between(latest, ctx.transaction().occurredAt()).toMinutes()));
    }

    // --- Phase B2/C cross-customer + profile facts ---

    private BigDecimal merchantRecentSum(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var currency = leaf.currency() != null ? leaf.currency() : ctx.transaction().amount().currency();
        var from = ctx.transaction().occurredAt().minus(leaf.window());
        var sum = BigDecimal.ZERO;
        for (var t : ctx.history().merchantPrior()) {
            if (!t.occurredAt().isBefore(from) && t.amount().currency().equalsIgnoreCase(currency)) {
                sum = sum.add(t.amount().amount());
            }
        }
        return sum;
    }

    private long sharedDeviceCustomers(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var from = ctx.transaction().occurredAt().minus(leaf.window());
        var subjectCustomer = ctx.transaction().customerId().value();
        return ctx.history().deviceUses().stream()
                .filter(d -> !d.occurredAt().isBefore(from))
                .map(d -> d.customerId().value())
                .filter(id -> !id.equals(subjectCustomer))
                .distinct()
                .count();
    }

    private Optional<Object> countryShare(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var window = leaf.window() != null ? leaf.window() : Duration.ofDays(30);
        var priors = ctx.history().within(window);
        if (priors.isEmpty()) {
            return Optional.empty();
        }
        var subjectCountry = ctx.transaction().country();
        long same = priors.stream().filter(t -> t.country().equals(subjectCountry)).count();
        var share = BigDecimal.valueOf(same).divide(BigDecimal.valueOf(priors.size()), 6, java.math.RoundingMode.HALF_UP);
        return Optional.of(share);
    }

    private Optional<Object> merchantConcentration(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var currency = leaf.currency() != null ? leaf.currency() : ctx.transaction().amount().currency();
        var from = ctx.transaction().occurredAt().minus(leaf.window());
        var total = BigDecimal.ZERO;
        var toSubjectMerchant = BigDecimal.ZERO;
        for (var t : ctx.history().within(leaf.window())) {
            if (t.amount().currency().equalsIgnoreCase(currency)) {
                total = total.add(t.amount().amount());
                if (t.merchantId().equals(ctx.transaction().merchantId())) {
                    toSubjectMerchant = toSubjectMerchant.add(t.amount().amount());
                }
            }
        }
        if (total.signum() == 0) {
            return Optional.empty();
        }
        return Optional.of((Object) toSubjectMerchant.divide(total, 6, java.math.RoundingMode.HALF_UP));
    }

    // --- Phase D flow/graph/merchant-outcome facts ---

    private BigDecimal flowSum(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx,
                               com.druzod.fraud.engine.domain.model.FlowType type) {
        var currency = leaf.currency() != null ? leaf.currency() : ctx.transaction().amount().currency();
        var from = ctx.transaction().occurredAt().minus(leaf.window());
        var sum = BigDecimal.ZERO;
        for (var f : ctx.history().flows()) {
            if (f.flowType() == type && !f.occurredAt().isBefore(from)
                    && f.amount().currency().equalsIgnoreCase(currency)) {
                sum = sum.add(f.amount().amount());
            }
        }
        return sum;
    }

    private Optional<Object> balanceDepletionRatio(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var currency = leaf.currency() != null ? leaf.currency() : ctx.transaction().amount().currency();
        com.druzod.fraud.engine.domain.model.AccountFlow latest = null;
        for (var f : ctx.history().flows()) {
            if (f.balanceAfter() != null && f.amount().currency().equalsIgnoreCase(currency)
                    && (latest == null || f.occurredAt().isAfter(latest.occurredAt()))) {
                latest = f;
            }
        }
        if (latest == null || latest.balanceAfter().signum() == 0) {
            return Optional.empty();
        }
        var ratio = ctx.transaction().amount().amount()
                .divide(latest.balanceAfter(), 6, java.math.RoundingMode.HALF_UP);
        return Optional.of(ratio);
    }

    private Optional<Object> minutesSinceLastFlow(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        java.time.Instant latest = null;
        for (var f : ctx.history().flows()) {
            if (latest == null || f.occurredAt().isAfter(latest)) {
                latest = f.occurredAt();
            }
        }
        if (latest == null) {
            return Optional.empty();
        }
        return Optional.of((Object) BigDecimal.valueOf(
                Duration.between(latest, ctx.transaction().occurredAt()).toMinutes()));
    }

    private long beneficiarySenderCount(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var from = ctx.transaction().occurredAt().minus(leaf.window());
        var subjectCustomer = ctx.transaction().customerId().value();
        return ctx.history().beneficiarySenders().stream()
                .filter(s -> !s.occurredAt().isBefore(from))
                .map(s -> s.customerId().value())
                .filter(id -> !id.equals(subjectCustomer))
                .distinct()
                .count();
    }

    private Optional<Object> merchantRefundRatio(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var currency = leaf.currency() != null ? leaf.currency() : ctx.transaction().amount().currency();
        var from = ctx.transaction().occurredAt().minus(leaf.window());
        var payments = BigDecimal.ZERO;
        for (var t : ctx.history().merchantPrior()) {
            if (!t.occurredAt().isBefore(from) && t.amount().currency().equalsIgnoreCase(currency)) {
                payments = payments.add(t.amount().amount());
            }
        }
        if (payments.signum() == 0) {
            return Optional.empty(); // zero denominator → leaf does not pass (never throws)
        }
        var refunds = BigDecimal.ZERO;
        for (var f : ctx.history().merchantFlows()) {
            if (f.flowType() == com.druzod.fraud.engine.domain.model.FlowType.REFUND
                    && !f.occurredAt().isBefore(from)
                    && f.amount().currency().equalsIgnoreCase(currency)) {
                refunds = refunds.add(f.amount().amount());
            }
        }
        return Optional.of((Object) refunds.divide(payments, 6, java.math.RoundingMode.HALF_UP));
    }

    private long merchantChargebackCount(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var from = ctx.transaction().occurredAt().minus(leaf.window());
        long count = 0;
        for (var f : ctx.history().merchantFlows()) {
            if (f.flowType() == com.druzod.fraud.engine.domain.model.FlowType.CHARGEBACK
                    && !f.occurredAt().isBefore(from)) {
                count++;
            }
        }
        return count;
    }

    /** Prior txns in window with same merchant, amount and currency as the subject (TXN013 proxy). */
    private long duplicateAmountMerchantCount(DeclarativeRuleSpec.Leaf leaf, RuleContext ctx) {
        var txn = ctx.transaction();
        long count = 0;
        for (var t : ctx.history().within(leaf.window())) {
            if (t.merchantId().equals(txn.merchantId())
                    && t.amount().amount().compareTo(txn.amount().amount()) == 0
                    && t.amount().currency().equalsIgnoreCase(txn.amount().currency())) {
                count++;
            }
        }
        return count;
    }
}
