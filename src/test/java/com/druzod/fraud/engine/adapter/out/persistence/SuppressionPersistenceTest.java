package com.druzod.fraud.engine.adapter.out.persistence;

import com.druzod.fraud.engine.adapter.out.persistence.adapter.EvaluationPersistenceAdapter;
import com.druzod.fraud.engine.adapter.out.persistence.adapter.TransactionPersistenceAdapter;
import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.FraudFlag;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import com.druzod.fraud.engine.domain.rule.RuleId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AUD-06: per-(customer, rule) flag suppression at persistence. Default cooldown
 * PT60M (the adapter's {@code @Value} default; the slice does not load the app yaml).
 */
@Testcontainers
@DataJpaTest(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@TestPropertySource(properties = "spring.sql.init.mode=never")
class SuppressionPersistenceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .waitingFor(new org.testcontainers.containers.wait.strategy.WaitAllStrategy()
                    .withStrategy(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2))
                    .withStrategy(Wait.forListeningPort())
                    .withStartupTimeout(java.time.Duration.ofSeconds(120)));

    @org.springframework.boot.SpringBootConfiguration
    @org.springframework.boot.autoconfigure.EnableAutoConfiguration
    @org.springframework.boot.persistence.autoconfigure.EntityScan(
            basePackages = "com.druzod.fraud.engine.adapter.out.persistence.entity")
    @org.springframework.data.jpa.repository.config.EnableJpaRepositories(
            basePackages = "com.druzod.fraud.engine.adapter.out.persistence.repository")
    @Import({TransactionPersistenceAdapter.class, EvaluationPersistenceAdapter.class})
    static class SuppressionTestApplication {
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    TransactionRepositoryPort transactions;

    @Autowired
    EvaluationRepositoryPort evaluations;

    @Autowired
    EvaluationPersistenceAdapter evaluationAdapter;

    @Autowired
    DataSource dataSource;

    private Transaction txn(String customerId) {
        return new Transaction(new TransactionId(UUID.randomUUID()), "EXT-SUP-" + UUID.randomUUID(),
                new CustomerId(customerId), new Money(new BigDecimal("100.0000"), "ZAR"),
                new MerchantId("MER-1"), "5812", new CountryCode("ZA"), Channel.ONLINE_TRANSFER,
                "dev-1", TransactionCategory.OTHER, Instant.now().truncatedTo(ChronoUnit.MILLIS));
    }

    private Evaluation evaluationWithFlag(Transaction tx, String ruleId) {
        var flag = new FraudFlag(new RuleId(ruleId), 1, Severity.HIGH, 35, "flagged",
                Map.of("k", 1), false);
        return new Evaluation(new EvaluationId(UUID.randomUUID()), tx.id(), tx.customerId(),
                new RulesetVersion("rs-sup"), Decision.REVIEW, 35, List.of(flag), List.of(),
                Instant.now().truncatedTo(ChronoUnit.MILLIS), 5L);
    }

    private long flagCount(String customerId, String ruleId) {
        return new JdbcTemplate(dataSource).queryForObject(
                "SELECT count(*) FROM fraud_flag WHERE customer_id = ? AND rule_id = ?",
                Long.class, customerId, ruleId);
    }

    private long evaluationCount(String customerId) {
        return new JdbcTemplate(dataSource).queryForObject(
                "SELECT count(*) FROM evaluation WHERE customer_id = ?", Long.class, customerId);
    }

    private void saveWithFlag(Transaction tx, String ruleId) {
        assertThat(transactions.saveIfAbsent(tx)).isTrue();
        evaluations.save(evaluationWithFlag(tx, ruleId));
    }

    @Test
    void repeatFlagWithinCooldownIsSuppressedButEvaluationPersisted() {
        String cust = "SUP-CUST-" + UUID.randomUUID();
        saveWithFlag(txn(cust), "velocity-count");
        saveWithFlag(txn(cust), "velocity-count"); // repeat within PT60M → suppressed

        assertThat(flagCount(cust, "velocity-count")).isEqualTo(1);
        assertThat(evaluationCount(cust)).isEqualTo(2); // both evaluations recorded
    }

    @Test
    void differentRuleWithinCooldownStillPersists() {
        String cust = "SUP-CUST-" + UUID.randomUUID();
        saveWithFlag(txn(cust), "velocity-count");
        saveWithFlag(txn(cust), "amount-threshold");

        assertThat(flagCount(cust, "velocity-count")).isEqualTo(1);
        assertThat(flagCount(cust, "amount-threshold")).isEqualTo(1);
    }

    @Test
    void zeroCooldownDisablesSuppression() {
        ReflectionTestUtils.setField(evaluationAdapter, "suppressionCooldown", Duration.ZERO);
        String cust = "SUP-CUST-" + UUID.randomUUID();
        saveWithFlag(txn(cust), "velocity-count");
        saveWithFlag(txn(cust), "velocity-count");

        assertThat(flagCount(cust, "velocity-count")).isEqualTo(2);
    }
}
