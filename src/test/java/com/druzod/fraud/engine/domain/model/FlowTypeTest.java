package com.druzod.fraud.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class FlowTypeTest {

    @Test
    void values_containsAllFourTypes() {
        var values = FlowType.values();
        assertEquals(4, values.length);
        assertTrue(Arrays.asList(values).contains(FlowType.CREDIT));
        assertTrue(Arrays.asList(values).contains(FlowType.DEBIT));
        assertTrue(Arrays.asList(values).contains(FlowType.REFUND));
        assertTrue(Arrays.asList(values).contains(FlowType.CHARGEBACK));
    }

    @Test
    void valueOf_validName_returnsEnum() {
        assertEquals(FlowType.CREDIT, FlowType.valueOf("CREDIT"));
        assertEquals(FlowType.DEBIT, FlowType.valueOf("DEBIT"));
        assertEquals(FlowType.REFUND, FlowType.valueOf("REFUND"));
        assertEquals(FlowType.CHARGEBACK, FlowType.valueOf("CHARGEBACK"));
    }

    @Test
    void valueOf_invalidName_throws() {
        assertThrows(IllegalArgumentException.class, () -> FlowType.valueOf("INVALID"));
    }

    @Test
    void valueOf_null_throws() {
        assertThrows(NullPointerException.class, () -> FlowType.valueOf(null));
    }

    @Test
    void toString_returnsName() {
        assertEquals("CREDIT", FlowType.CREDIT.toString());
        assertEquals("DEBIT", FlowType.DEBIT.toString());
        assertEquals("REFUND", FlowType.REFUND.toString());
        assertEquals("CHARGEBACK", FlowType.CHARGEBACK.toString());
    }

    @Test
    void ordinal_returnsCorrectIndex() {
        assertEquals(0, FlowType.CREDIT.ordinal());
        assertEquals(1, FlowType.DEBIT.ordinal());
        assertEquals(2, FlowType.REFUND.ordinal());
        assertEquals(3, FlowType.CHARGEBACK.ordinal());
    }
}
