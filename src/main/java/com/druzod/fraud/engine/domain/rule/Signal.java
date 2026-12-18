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
    LAST_LOCATION,
    /** Auth/attempt events for this customer within the lookback window (Phase B1). */
    AUTH_EVENTS,
    /** This merchant's transactions across ALL customers within the lookback window (Phase B2). */
    MERCHANT_GLOBAL_STATS,
    /** (Customer, occurredAt) pairs for uses of the subject transaction's device (Phase B2). */
    DEVICE_NETWORK,
    /** Account flow events (credits/debits/refunds/chargebacks) in the lookback window (Phase D). */
    ACCOUNT_FLOWS,
    /** Senders (customer, occurredAt) who transacted with the subject merchant in the window (Phase D). */
    BENEFICIARY_NETWORK
}
