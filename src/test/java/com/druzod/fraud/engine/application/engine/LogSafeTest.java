package com.druzod.fraud.engine.application.engine;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogSafeTest {

    @Test
    void shortHashIsEightHexStableAndNotTheRawValue() {
        String hash = LogSafe.shortHash("CUST-00042");
        assertThat(hash).matches("[0-9a-f]{8}");
        assertThat(hash).isEqualTo(LogSafe.shortHash("CUST-00042"));
        assertThat(hash).isNotEqualTo(LogSafe.shortHash("CUST-00043"));
        assertThat(hash).doesNotContain("CUST");
    }

    @Test
    void nullIsRenderedLiterally() {
        assertThat(LogSafe.shortHash((String) null)).isEqualTo("null");
    }
}
