package com.druzod.fraud.engine.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeclarativeRulesConfigTest {

    @Test
    void shippedYamlLoadsTwoValidSpecs() {
        var specs = DeclarativeRulesConfig.loadSpecs(new ClassPathResource("declarative-rules.yaml"));
        assertEquals(19, specs.size()); // 10 catalogue + 5 Phase B1 auth + 4 Phase B2/C cross-customer
        assertEquals(List.of("night-time-high-value", "high-value-new-merchant",
                        "unusual-transaction-time", "dormant-account-activity", "geographic-velocity",
                        "card-testing-indicator", "unusual-channel", "duplicate-transaction-indicator",
                        "card-not-present-anomaly", "round-amount-high-value",
                        "multiple-failed-logins", "failed-payment-burst", "password-reset-then-payment",
                        "new-device-then-payment", "beneficiary-added-then-payment",
                        "merchant-velocity-anomaly", "shared-device-indicator", "unusual-country-share",
                        "beneficiary-concentration"),
                specs.stream().map(s -> s.id()).toList());
        var night = specs.get(0);
        assertTrue(night.signals().isEmpty(), "night-time rule needs no history signals");
        assertEquals(25, night.score());
        var newMerchant = specs.get(1);
        assertTrue(newMerchant.signals().contains(com.druzod.fraud.engine.domain.rule.Signal.MERCHANT_HISTORY));
    }

    @Test
    void missingFileLoadsAsEmpty() {
        var specs = DeclarativeRulesConfig.loadSpecs(new ClassPathResource("does-not-exist.yaml"));
        assertTrue(specs.isEmpty());
    }

    @Test
    void yamlIdCollidingWithCodeRuleFailsFast() {
        var yaml = """
                rules:
                  - id: blocklist
                    severity: LOW
                    score: 1
                    message: shadow attempt
                    all:
                      - fact: amount
                        op: gt
                        value: 1
                """;
        var resource = new org.springframework.core.io.ByteArrayResource(
                yaml.getBytes(StandardCharsets.UTF_8));
        var ex = assertThrows(IllegalStateException.class, () -> DeclarativeRulesConfig.loadSpecs(resource));
        assertTrue(ex.getMessage().contains("collides"));
    }

    @Test
    void duplicateYamlIdsFailFast() {
        var rule = """
                  - id: dup
                    severity: LOW
                    score: 1
                    message: m
                    all:
                      - fact: amount
                        op: gt
                        value: 1
                """;
        var resource = new org.springframework.core.io.ByteArrayResource(
                ("rules:\n" + rule + rule).getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalStateException.class, () -> DeclarativeRulesConfig.loadSpecs(resource));
    }
}
