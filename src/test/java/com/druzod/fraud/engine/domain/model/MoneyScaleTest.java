package com.druzod.fraud.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** QA-D1: amounts with scale >4dp must fail as IllegalArgumentException (→ REST 400 / Kafka DLT),
 *  never as ArithmeticException (→ REST 500). */
class MoneyScaleTest {

    @Test
    void scaleNineAndFiveAreRejectedAsIllegalArgument() {
        assertThatThrownBy(() -> new Money(new BigDecimal("10.123456789"), "ZAR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 4 decimal places");
        assertThatThrownBy(() -> new Money(new BigDecimal("10.12345"), "ZAR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 4 decimal places");
        assertThatThrownBy(() -> new Money(new BigDecimal("0.00001"), "ZAR"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** AUD-11: length-only validation accepted phantom codes; now ISO-checked. */
    @Test
    void nonIsoCurrencyRejected() {
        assertThatThrownBy(() -> new Money(new BigDecimal("10"), "ZZZ"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a valid ISO-4217 code");
        assertThatThrownBy(() -> new Money(new BigDecimal("10"), "ABC"))
                .isInstanceOf(IllegalArgumentException.class);
        // Real codes (incl. XXX "no currency") still accepted, case-insensitively.
        org.assertj.core.api.Assertions.assertThatCode(() -> new Money(new BigDecimal("10"), "XXX"))
                .doesNotThrowAnyException();
        org.assertj.core.api.Assertions.assertThatCode(() -> assertEquals("ZAR",
                new Money(new BigDecimal("10"), "zar").currency())).doesNotThrowAnyException();
    }

    @Test
    void exactScaleAndTrailingZerosAccepted() {
        assertEquals(new BigDecimal("10.1234"), new Money(new BigDecimal("10.1234"), "zar").amount());
        // Trailing zeros beyond 4dp carry no value and normalise exactly.
        assertEquals(new BigDecimal("10.1200"), new Money(new BigDecimal("10.12000"), "ZAR").amount());
        assertEquals(new BigDecimal("10.0000"), new Money(new BigDecimal("10"), "ZAR").amount());
    }
}
