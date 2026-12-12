package com.druzod.fraud.engine.domain.rule;

import com.druzod.fraud.engine.domain.model.Transaction;

import java.util.Objects;

/** Everything a rule is allowed to see (D1). No clock, no repository, no random source. */
public record RuleContext(
        Transaction transaction,
        RuleParameters parameters,
        CustomerHistory history
) {
    public RuleContext {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(history, "history");
    }
}
