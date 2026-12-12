package com.druzod.fraud.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ValueTypesTest {

    @Test
    void moneyNormalisesScaleAndCurrency() {
        var m = new Money(new BigDecimal("10.5"), "zar");
        assertEquals("ZAR", m.currency());
        assertEquals(new BigDecimal("10.5000"), m.amount());
    }

    @Test
    void moneyRejectsNegativeAndBadCurrency() {
        assertThrows(IllegalArgumentException.class, () -> new Money(new BigDecimal("-1"), "ZAR"));
        assertThrows(IllegalArgumentException.class, () -> new Money(new BigDecimal("1"), "ZA"));
    }

    @Test
    void moneyGuardsCurrencyMismatch() {
        var zar = new Money(new BigDecimal("10"), "ZAR");
        var usd = new Money(new BigDecimal("10"), "USD");
        assertThrows(IllegalArgumentException.class, () -> zar.isGreaterThan(usd));
        assertThrows(IllegalArgumentException.class, () -> zar.plus(usd));
        assertTrue(zar.plus(new Money(new BigDecimal("5"), "ZAR")).amount().compareTo(new BigDecimal("15")) == 0);
    }

    @Test
    void countryCodeUppercasesAndValidates() {
        assertEquals("ZA", new CountryCode("za").value());
        assertThrows(IllegalArgumentException.class, () -> new CountryCode("ZAF"));
    }

    @Test
    void transactionValidatesMccAndRequiredFields() {
        assertThrows(IllegalArgumentException.class, () -> new Transaction(
                new TransactionId(UUID.randomUUID()), "X1", new CustomerId("C1"),
                new Money(new BigDecimal("1"), "ZAR"), new MerchantId("M1"), "58A2",
                new CountryCode("ZA"), Channel.ATM, null, TransactionCategory.OTHER,
                Instant.parse("2026-01-01T00:00:00Z")));
    }

    @Test
    void rulesetVersionIsStableAndOrderIndependent() {
        var t = Instant.parse("2026-01-01T00:00:00Z");
        var d1 = new com.druzod.fraud.engine.domain.rule.RuleDefinition(
                new com.druzod.fraud.engine.domain.rule.RuleId("b-rule"), 1, true,
                com.druzod.fraud.engine.domain.rule.RuleMode.ACTIVE, Map.of("x", 1), t, "s");
        var d2 = new com.druzod.fraud.engine.domain.rule.RuleDefinition(
                new com.druzod.fraud.engine.domain.rule.RuleId("a-rule"), 1, true,
                com.druzod.fraud.engine.domain.rule.RuleMode.ACTIVE, Map.of(), t, "s");
        assertEquals(RulesetVersion.from(List.of(d1, d2)), RulesetVersion.from(List.of(d2, d1)));
        assertEquals(16, RulesetVersion.from(List.of(d1, d2)).value().length());
        var d1changed = new com.druzod.fraud.engine.domain.rule.RuleDefinition(
                d1.ruleId(), 1, true, d1.mode(), Map.of("x", 2), t, "s");
        assertNotEquals(RulesetVersion.from(List.of(d1, d2)), RulesetVersion.from(List.of(d1changed, d2)));
    }
}
