package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.AccountFlow;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.MerchantId;

import java.time.Instant;
import java.util.List;

/** Persistence port for account flow events (Phase D). Implementations live in adapter.out.persistence. */
public interface AccountFlowPort {

    /**
     * Records a flow atomically on {@code eventId} (INSERT … ON CONFLICT DO NOTHING).
     *
     * @return true if inserted, false if this eventId was already recorded
     */
    boolean record(AccountFlow flow);

    /** Flows for a customer in {@code [fromInclusive, toInclusive]}, ascending, newest {@code limit} kept. */
    List<AccountFlow> findByCustomerBetween(CustomerId customerId, Instant fromInclusive,
                                            Instant toInclusive, int limit);

    /**
     * Flows tied to a merchant (REFUND/CHARGEBACK rows carry merchant_id) in the window,
     * ascending, newest {@code limit} kept. Backs the merchant refund/chargeback ratio
     * facts (aggregates are derived in the evaluator from these rows).
     */
    List<AccountFlow> findByMerchantBetween(MerchantId merchantId, Instant fromInclusive,
                                            Instant toInclusive, int limit);
}
