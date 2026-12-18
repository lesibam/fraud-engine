package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.domain.model.AccountFlow;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.EventId;
import com.druzod.fraud.engine.domain.model.FlowType;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.port.AccountFlowPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** {@link AccountFlowPort} backed by Postgres (Phase D). Idempotent on event_id. */
@Repository
public class AccountFlowPersistenceAdapter implements AccountFlowPort {

    private final JdbcTemplate jdbc;

    public AccountFlowPersistenceAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public boolean record(AccountFlow flow) {
        int inserted = jdbc.update("""
                        INSERT INTO account_flow
                            (event_id, customer_id, flow_type, amount, currency, merchant_id, balance_after, occurred_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (event_id) DO NOTHING
                        """,
                flow.eventId().value(), flow.customerId().value(), flow.flowType().name(),
                flow.amount().amount(), flow.amount().currency(),
                flow.merchantId() == null ? null : flow.merchantId().value(),
                flow.balanceAfter(), Timestamp.from(flow.occurredAt()));
        return inserted == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountFlow> findByCustomerBetween(CustomerId customerId, Instant fromInclusive,
                                                   Instant toInclusive, int limit) {
        if (limit < 1) {
            return List.of();
        }
        var newestFirst = jdbc.query("""
                        SELECT event_id, customer_id, flow_type, amount, currency, merchant_id, balance_after, occurred_at
                        FROM account_flow
                        WHERE customer_id = ? AND occurred_at >= ? AND occurred_at <= ?
                        ORDER BY occurred_at DESC
                        LIMIT ?
                        """, FLOW_MAPPER, customerId.value(),
                Timestamp.from(fromInclusive), Timestamp.from(toInclusive), limit);
        var ascending = new ArrayList<>(newestFirst);
        java.util.Collections.reverse(ascending);
        return ascending;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountFlow> findByMerchantBetween(MerchantId merchantId, Instant fromInclusive,
                                                   Instant toInclusive, int limit) {
        if (limit < 1 || merchantId == null) {
            return List.of();
        }
        var newestFirst = jdbc.query("""
                        SELECT event_id, customer_id, flow_type, amount, currency, merchant_id, balance_after, occurred_at
                        FROM account_flow
                        WHERE merchant_id = ? AND occurred_at >= ? AND occurred_at <= ?
                        ORDER BY occurred_at DESC
                        LIMIT ?
                        """, FLOW_MAPPER, merchantId.value(),
                Timestamp.from(fromInclusive), Timestamp.from(toInclusive), limit);
        var ascending = new ArrayList<>(newestFirst);
        java.util.Collections.reverse(ascending);
        return ascending;
    }

    private static final RowMapper<AccountFlow> FLOW_MAPPER = (rs, rowNum) -> {
        String merchant = rs.getString("merchant_id");
        BigDecimal balance = rs.getBigDecimal("balance_after");
        return new AccountFlow(
                new EventId(rs.getObject("event_id", UUID.class)),
                new CustomerId(rs.getString("customer_id")),
                FlowType.valueOf(rs.getString("flow_type")),
                new Money(rs.getBigDecimal("amount"), rs.getString("currency")),
                merchant == null ? null : new MerchantId(merchant),
                balance,
                rs.getTimestamp("occurred_at").toInstant());
    };
}
