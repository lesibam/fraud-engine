package com.druzod.fraud.engine.domain.rule;

import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable snapshot of a customer's history, built once per evaluation by HistoryLoader.
 * Every method is pure; nothing here performs I/O.
 * All windows are measured backwards from the subject transaction's occurredAt.
 * The subject transaction itself is NOT in the snapshot — window rules add {@code +1} (see §11).
 */
public interface CustomerHistory {
    List<Transaction> within(Duration window);

    long countWithin(Duration window);

    /** Sum of amounts within window in the snapshot currency only; other currencies are skipped (never converted, never an error — AUD-01). */
    Money sumWithin(Duration window);

    Optional<Transaction> previousTransaction();

    boolean hasTransactedWith(MerchantId merchantId);

    Optional<Money> medianAmount(Duration window);

    Set<CountryCode> countriesWithin(Duration window);

    /** 0–23 local hours in which this customer historically transacts. */
    Set<Integer> habitualHours();

    /** True when no history was loaded because no enabled rule asked for it. */
    boolean isEmpty();

    /** Auth/attempt events in the lookback window, ascending (Phase B1; empty unless AUTH_EVENTS requested). */
    default java.util.List<com.druzod.fraud.engine.domain.model.AuthAttempt> authAttempts() {
        return java.util.List.of();
    }

    /** Prior transactions for the subject merchant across all customers (Phase B2; empty unless MERCHANT_GLOBAL_STATS requested). */
    default java.util.List<Transaction> merchantPrior() {
        return java.util.List.of();
    }

    /** Uses of the subject device by any customer (Phase B2; empty unless DEVICE_NETWORK requested). */
    default java.util.List<com.druzod.fraud.engine.domain.model.DeviceCustomerRef> deviceUses() {
        return java.util.List.of();
    }

    /** Account flow events for this customer in the lookback window (Phase D; empty unless ACCOUNT_FLOWS requested). */
    default java.util.List<com.druzod.fraud.engine.domain.model.AccountFlow> flows() {
        return java.util.List.of();
    }

    /** Account flows tied to the subject merchant (refunds/chargebacks; Phase D; empty unless ACCOUNT_FLOWS requested). */
    default java.util.List<com.druzod.fraud.engine.domain.model.AccountFlow> merchantFlows() {
        return java.util.List.of();
    }

    /** Senders who transacted with the subject merchant (Phase D; empty unless BENEFICIARY_NETWORK requested). */
    default java.util.List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> beneficiarySenders() {
        return java.util.List.of();
    }
}
