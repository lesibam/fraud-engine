package com.druzod.fraud.engine.domain.rule;

/** What a rule needs beyond the transaction itself. The engine loads the union across enabled rules, once (D2). */
public enum Signal {
    /** Transactions for this customer within the configured lookback window. */
    RECENT_TRANSACTIONS,
    /** Whether this customer has transacted with a given merchant before. */
    MERCHANT_HISTORY,
    /** Aggregate baseline stats (median/mean amount, typical hours). */
    BASELINE_STATS,
    /** The customer's previous transaction location and time. */
    LAST_LOCATION
}
