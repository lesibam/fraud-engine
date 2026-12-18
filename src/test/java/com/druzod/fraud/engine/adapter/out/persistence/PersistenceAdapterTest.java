package com.druzod.fraud.engine.adapter.out.persistence;

import com.druzod.fraud.engine.adapter.out.persistence.adapter.EvaluationPersistenceAdapter;
import com.druzod.fraud.engine.adapter.out.persistence.adapter.ProcessedEventPersistenceAdapter;
import com.druzod.fraud.engine.adapter.out.persistence.adapter.RuleDefinitionPersistenceAdapter;
import com.druzod.fraud.engine.adapter.out.persistence.adapter.AiConfigPersistenceAdapter;
import com.druzod.fraud.engine.adapter.out.persistence.adapter.MlScorePersistenceAdapter;
import com.druzod.fraud.engine.adapter.out.persistence.adapter.OutcomePersistenceAdapter;
import com.druzod.fraud.engine.adapter.out.persistence.adapter.TransactionPersistenceAdapter;
import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.EventId;
import com.druzod.fraud.engine.domain.model.FraudFlag;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.CustomerRiskSummary;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.FlagPage;
import com.druzod.fraud.engine.domain.port.FlagQuery;
import com.druzod.fraud.engine.domain.port.ProcessedEventPort;
import com.druzod.fraud.engine.domain.port.RuleDefinitionPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Slice tests for the persistence adapters against real Postgres (Testcontainers + Flyway
 * migrations V1+V2, {@code ddl-auto=validate}). Never H2: ON CONFLICT / jsonb / timestamptz
 * behaviour differs there.
 */
@Testcontainers
@DataJpaTest(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.hibernate.ddl-auto=validate",
        // AUD-06: this class pins raw persistence/aggregate semantics; suppression is
        // covered by SuppressionPersistenceTest with the PT60M default.
        "fraud.engine.suppression.cooldown=PT0S"
})
@TestPropertySource(properties = "spring.sql.init.mode=never")
class PersistenceAdapterTest {

    @Container
    // Log wait (Postgres ready, twice: initdb temp server + real server) followed by a host-port
    // wait: under Rancher Desktop the mapped port can lag the in-container ready signal.
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .waitingFor(new org.testcontainers.containers.wait.strategy.WaitAllStrategy()
                    .withStrategy(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2))
                    .withStrategy(Wait.forListeningPort())
                    .withStartupTimeout(java.time.Duration.ofSeconds(120)));

    /**
     * Minimal slice application. The real {@code FraudEngineApplication} carries an explicit
     * {@code @ComponentScan} over the whole engine, which would drag Phase-3/Kafka/REST beans
     * into this JPA slice; this nested configuration lets Boot use it instead, scanning only
     * persistence entities/repositories and importing the four adapters under test.
     */
    @org.springframework.boot.SpringBootConfiguration
    @org.springframework.boot.autoconfigure.EnableAutoConfiguration
    @org.springframework.boot.persistence.autoconfigure.EntityScan(
            basePackages = "com.druzod.fraud.engine.adapter.out.persistence.entity")
    @org.springframework.data.jpa.repository.config.EnableJpaRepositories(
            basePackages = "com.druzod.fraud.engine.adapter.out.persistence.repository")
    @Import({TransactionPersistenceAdapter.class, EvaluationPersistenceAdapter.class,
            com.druzod.fraud.engine.adapter.out.persistence.adapter.EvaluationHitStatsCalculator.class,
            RuleDefinitionPersistenceAdapter.class, ProcessedEventPersistenceAdapter.class,
            OutcomePersistenceAdapter.class, AiConfigPersistenceAdapter.class, MlScorePersistenceAdapter.class})
    static class PersistenceTestApplication {
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    TransactionRepositoryPort transactionRepository;
    @Autowired
    EvaluationRepositoryPort evaluationRepository;
    @Autowired
    RuleDefinitionPort ruleDefinitionPort;
    @Autowired
    ProcessedEventPort processedEventPort;
    @Autowired
    com.druzod.fraud.engine.domain.port.OutcomeRepositoryPort outcomeRepository;
    @Autowired
    com.druzod.fraud.engine.domain.port.AiConfigPort aiConfigPort;
    @Autowired
    com.druzod.fraud.engine.domain.port.MlScorePort mlScorePort;
    @Autowired
    DataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
    }

    // ---------- fixtures ----------

    private static Instant nowMillis() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private static Transaction txn(UUID id, String externalId, String customerId, Instant occurredAt) {
        return new Transaction(new TransactionId(id), externalId, new CustomerId(customerId),
                new Money(new BigDecimal("100.0000"), "ZAR"), new MerchantId("MER-1"), "5812",
                new CountryCode("ZA"), Channel.ONLINE_TRANSFER, "dev-1", TransactionCategory.OTHER, occurredAt);
    }

    private static Evaluation evaluation(TransactionId txId, String customerId, String ruleset,
                                         Decision decision, int score, List<FraudFlag> flags,
                                         List<RuleOutcome.Errored> errors, Instant evaluatedAt) {
        return new Evaluation(new EvaluationId(UUID.randomUUID()), txId, new CustomerId(customerId),
                new RulesetVersion(ruleset), decision, score, flags, errors, evaluatedAt, 5L);
    }

    private static FraudFlag flag(String ruleId, Severity severity, boolean shadow) {
        return new FraudFlag(new RuleId(ruleId), 1, severity, 30, "flagged by " + ruleId,
                Map.of("count", 7), shadow);
    }

    private FlagQuery query(boolean includeShadow) {
        return new FlagQuery(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), includeShadow, Optional.empty(), 50);
    }

    private FlagQuery query(boolean includeShadow, Optional<String> cursor, int limit) {
        return new FlagQuery(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), includeShadow, cursor, limit);
    }

    /** Direct JDBC insert of transaction+evaluation(+optional flag) with explicit flag created_at. */
    private void insertFlagRow(UUID flagId, Instant flagCreatedAt, String customerId, String ruleId,
                               String severity, boolean shadow, String decision, Instant occurredAt) {
        UUID txId = UUID.randomUUID();
        UUID evalId = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO "transaction" (id, external_id, customer_id, amount, currency, merchant_id,
                            merchant_category_code, country, channel, device_id, category, occurred_at)
                        VALUES (?, ?, ?, 100, 'ZAR', 'MER-1', '5812', 'ZA', 'ONLINE_TRANSFER', 'dev-1', 'OTHER', ?)
                        """, txId, "EXT-" + txId, customerId, Timestamp.from(occurredAt));
        jdbc.update("""
                        INSERT INTO evaluation (id, transaction_id, customer_id, ruleset_version, decision,
                            total_score, duration_millis, evaluated_at)
                        VALUES (?, ?, ?, 'rs1', ?, 50, 5, ?)
                        """, evalId, txId, customerId, decision, Timestamp.from(flagCreatedAt));
        jdbc.update("""
                        INSERT INTO fraud_flag (id, evaluation_id, transaction_id, customer_id, rule_id,
                            rule_version, severity, score, reason, evidence, shadow, created_at)
                        VALUES (?, ?, ?, ?, ?, 1, ?, 30, 'flagged', '{"count": 7}'::jsonb, ?, ?)
                        """, flagId, evalId, txId, customerId, ruleId, severity, shadow, Timestamp.from(flagCreatedAt));
    }

    // ---------- transaction port ----------

    @Test
    void saveIfAbsentReturnsTrueThenFalseOnSameExternalId() {
        var occurred = nowMillis().minus(Duration.ofMinutes(5));
        var first = txn(UUID.randomUUID(), "EXT-DUP-1", "CUST-A", occurred);
        var sameExternal = txn(UUID.randomUUID(), "EXT-DUP-1", "CUST-A", occurred);

        assertThat(transactionRepository.saveIfAbsent(first)).isTrue();
        assertThat(transactionRepository.saveIfAbsent(sameExternal)).isFalse();
        assertThat(transactionRepository.findById(first.id())).contains(first);

        var other = txn(UUID.randomUUID(), "EXT-DUP-2", "CUST-A", occurred.plusSeconds(10));
        assertThat(transactionRepository.saveIfAbsent(other)).isTrue();

        var between = transactionRepository.findForCustomerBetween(new CustomerId("CUST-A"),
                occurred.minusSeconds(1), occurred.plusSeconds(60));
        assertThat(between).containsExactly(first, other);
    }

    /** QA-D7: findHistoryBefore returns the newest N (subject excluded, <= to) ascending. */
    @Test
    void findHistoryBeforeReturnsNewestNAscendingExcludingSubject() {
        var base = nowMillis().minus(Duration.ofHours(2));
        var rows = new ArrayList<Transaction>();
        for (int i = 0; i < 5; i++) {
            var t = txn(UUID.randomUUID(), "EXT-HIST-" + i, "CUST-HIST", base.plusSeconds(i * 10L));
            assertThat(transactionRepository.saveIfAbsent(t)).isTrue();
            rows.add(t);
        }
        var subject = rows.get(4); // newest — acts as the excluded subject transaction
        var found = transactionRepository.findHistoryBefore(new CustomerId("CUST-HIST"),
                base.minusSeconds(60), subject.occurredAt(), subject.id(), 3);
        assertThat(found).containsExactly(rows.get(1), rows.get(2), rows.get(3));

        // Null exclusion + limit larger than the window returns everything in range, ascending.
        var all = transactionRepository.findHistoryBefore(new CustomerId("CUST-HIST"),
                base.minusSeconds(60), subject.occurredAt(), null, 100);
        assertThat(all).containsExactlyElementsOf(rows);
        assertThat(transactionRepository.findHistoryBefore(new CustomerId("CUST-HIST"),
                base.minusSeconds(60), subject.occurredAt(), null, 0)).isEmpty();
    }

    @Test
    void findIdsOccurredBetweenPagesById() {
        var base = nowMillis().minus(Duration.ofDays(1));
        var ids = new ArrayList<UUID>();
        for (int i = 0; i < 5; i++) {
            var id = UUID.randomUUID();
            ids.add(id);
            assertThat(transactionRepository.saveIfAbsent(
                    txn(id, "EXT-ID-" + i, "CUST-ID", base.plusSeconds(i)))).isTrue();
        }
        // Postgres uuid ordering differs from java.util.UUID.compareTo; ask the DB for its order.
        var sorted = jdbc.queryForList("SELECT id::text FROM \"transaction\" ORDER BY id ASC", String.class)
                .stream().map(UUID::fromString).toList();
        assertThat(sorted).containsExactlyInAnyOrderElementsOf(ids);
        var page1 = transactionRepository.findIdsOccurredBetween(
                base.minusSeconds(1), base.plusSeconds(60), 2, null);
        assertThat(page1).extracting(TransactionId::value).containsExactlyElementsOf(sorted.subList(0, 2));
        var page2 = transactionRepository.findIdsOccurredBetween(
                base.minusSeconds(1), base.plusSeconds(60), 2, page1.get(1));
        assertThat(page2).extracting(TransactionId::value).containsExactlyElementsOf(sorted.subList(2, 4));
        var page3 = transactionRepository.findIdsOccurredBetween(
                base.minusSeconds(1), base.plusSeconds(60), 2, page2.get(1));
        assertThat(page3).extracting(TransactionId::value).containsExactly(sorted.get(4));
    }

    // ---------- processed event port ----------

    @Test
    void claimReturnsTrueThenFalse() {
        var eventId = new EventId(UUID.randomUUID());
        assertThat(processedEventPort.claim(eventId, "topic", 0, 42L)).isTrue();
        assertThat(processedEventPort.claim(eventId, "topic", 0, 42L)).isFalse();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentClaimLetsExactlyOneCallerWin() throws Exception {
        jdbc.update("DELETE FROM processed_event");
        try {
            var eventId = new EventId(UUID.randomUUID());
            int threads = 8;
            var pool = Executors.newFixedThreadPool(threads);
            var start = new CountDownLatch(1);
            var wins = new AtomicInteger();
            var done = new CountDownLatch(threads);
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        if (processedEventPort.claim(eventId, "fraud.transactions.categorized.v1", 3, 100L)) {
                            wins.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            start.countDown();
            assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
            pool.shutdownNow();
            assertThat(wins.get()).isEqualTo(1);
            assertThat(processedEventPort.claim(eventId, "t", 0, 1L)).isFalse();
        } finally {
            jdbc.update("DELETE FROM processed_event");
        }
    }

    // ---------- evaluation port: save idempotency ----------

    @Test
    void evaluationSaveIsIdempotentOnTransactionAndRuleset() {
        var now = nowMillis();
        var tx = txn(UUID.randomUUID(), "EXT-EVAL-1", "CUST-E", now.minusSeconds(30));
        assertThat(transactionRepository.saveIfAbsent(tx)).isTrue();

        var eval = evaluation(tx.id(), "CUST-E", "rs-A", Decision.BLOCK, 80,
                List.of(flag("velocity-count", Severity.MEDIUM, false),
                        flag("amount-threshold", Severity.HIGH, true)),
                List.of(new RuleOutcome.Errored(new RuleId("structuring"), 1, "boom")), now);
        evaluationRepository.save(eval);

        // Same (transactionId, rulesetVersion), different evaluation id: must be a no-op.
        var duplicate = evaluation(tx.id(), "CUST-E", "rs-A", Decision.ALLOW, 1,
                List.of(flag("blocklist", Severity.CRITICAL, false)), List.of(), now.plusSeconds(1));
        evaluationRepository.save(duplicate);

        var found = evaluationRepository.findByTransactionId(tx.id()).orElseThrow();
        assertThat(found.id()).isEqualTo(eval.id());
        assertThat(found.flags()).hasSize(2);
        assertThat(found.errors()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fraud_flag", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evaluation", Integer.class)).isEqualTo(1);
        // Transactional outbox: flagged evaluation wrote exactly one unpublished row (in same tx);
        // the duplicate save above must not add another.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flag_outbox WHERE evaluation_id = ?",
                Integer.class, eval.id().value())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flag_outbox WHERE published_at IS NULL",
                Integer.class)).isEqualTo(1);
        // findById backs the outbox relay.
        assertThat(evaluationRepository.findById(eval.id())).isPresent();
        assertThat(evaluationRepository.findById(eval.id()).get().flags()).hasSize(2);
    }

    @Test
    void unflaggedEvaluationWritesNoOutboxRow() {
        var now = nowMillis();
        var tx = txn(UUID.randomUUID(), "EXT-EVAL-CLEAN", "CUST-E", now.minusSeconds(30));
        transactionRepository.saveIfAbsent(tx);
        evaluationRepository.save(evaluation(tx.id(), "CUST-E", "rs-clean", Decision.ALLOW, 0,
                List.of(), List.of(), now));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flag_outbox", Integer.class)).isEqualTo(0);
    }

    @Test
    void evaluationSaveUnderNewRulesetInsertsSecondRow() {
        var now = nowMillis();
        var tx = txn(UUID.randomUUID(), "EXT-EVAL-2", "CUST-E", now.minusSeconds(30));
        transactionRepository.saveIfAbsent(tx);
        evaluationRepository.save(evaluation(tx.id(), "CUST-E", "rs-A", Decision.REVIEW, 40,
                List.of(flag("velocity-count", Severity.MEDIUM, false)), List.of(), now));
        evaluationRepository.save(evaluation(tx.id(), "CUST-E", "rs-B", Decision.BLOCK, 90,
                List.of(flag("velocity-count", Severity.MEDIUM, false)), List.of(), now.plusSeconds(5)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evaluation", Integer.class)).isEqualTo(2);
        // findByTransactionId returns the latest by evaluated_at
        assertThat(evaluationRepository.findByTransactionId(tx.id()).orElseThrow().totalScore()).isEqualTo(90);
    }

    // ---------- keyset pagination ----------

    @Test
    void keysetPaginationTraverses550FlagsExactlyOnceInOrder() {
        var base = nowMillis().minus(Duration.ofDays(2));
        int total = 550;
        for (int i = 0; i < total; i++) {
            insertFlagRow(UUID.randomUUID(), base.plusMillis(i), "CUST-P", "velocity-count",
                    "MEDIUM", false, "REVIEW", base.minusSeconds(60));
        }
        var expectedOrder = jdbc.queryForList(
                "SELECT id::text FROM fraud_flag ORDER BY created_at DESC, id DESC", String.class);
        assertThat(expectedOrder).hasSize(total);

        var seen = new ArrayList<String>();
        Optional<String> cursor = Optional.empty();
        FlagPage page;
        int guard = 0;
        do {
            page = evaluationRepository.search(query(true, cursor, 50));
            page.items().forEach(f -> seen.add(f.flagId().toString()));
            cursor = page.nextCursor();
            guard++;
            assertThat(guard).isLessThan(100);
        } while (page.hasMore());

        assertThat(page.hasMore()).isFalse();
        assertThat(page.nextCursor()).isEmpty();
        assertThat(seen).hasSize(total);
        assertThat(seen).doesNotHaveDuplicates();
        assertThat(seen).containsExactlyElementsOf(expectedOrder);
    }

    // ---------- search filters ----------

    @Test
    void searchFiltersAndFlagViewFields() {
        var base = nowMillis().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.MILLIS);
        UUID shadowFlag = UUID.randomUUID();
        insertFlagRow(UUID.randomUUID(), base.plusMillis(1000), "CUST-1", "velocity-count",
                "MEDIUM", false, "REVIEW", base.minusSeconds(120));
        insertFlagRow(UUID.randomUUID(), base.plusMillis(2000), "CUST-1", "amount-threshold",
                "HIGH", false, "BLOCK", base.minusSeconds(60));
        insertFlagRow(shadowFlag, base.plusMillis(3000), "CUST-2", "blocklist",
                "CRITICAL", true, "ALLOW", base.minusSeconds(30));
        insertFlagRow(UUID.randomUUID(), base.plusMillis(4000), "CUST-2", "velocity-count",
                "LOW", false, "ALLOW", base.minusSeconds(10));

        // default excludes shadow
        var all = evaluationRepository.search(query(false));
        assertThat(all.items()).hasSize(3);
        var withShadow = evaluationRepository.search(query(true));
        assertThat(withShadow.items()).hasSize(4);
        var shadowView = withShadow.items().stream().filter(f -> f.flagId().equals(shadowFlag)).findFirst().orElseThrow();
        assertThat(withShadow.items().get(0).ruleId().value()).isEqualTo("velocity-count"); // latest created_at first
        assertThat(shadowView.shadow()).isTrue();
        assertThat(shadowView.transactionDecision()).isEqualTo(Decision.ALLOW);
        assertThat(shadowView.occurredAt()).isEqualTo(base.minusSeconds(30));
        assertThat(shadowView.evidence()).containsEntry("count", 7);

        // findFlagById (contract amendment): direct lookup incl. shadow flags, empty when absent
        var found = evaluationRepository.findFlagById(shadowFlag);
        assertThat(found).isPresent();
        assertThat(found.get().ruleId().value()).isEqualTo("blocklist");
        assertThat(found.get().shadow()).isTrue();
        assertThat(evaluationRepository.findFlagById(UUID.randomUUID())).isEmpty();

        // customer filter
        var byCustomer = evaluationRepository.search(new FlagQuery(Optional.of(new CustomerId("CUST-1")),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                true, Optional.empty(), 50));
        assertThat(byCustomer.items()).extracting(f -> f.ruleId().value())
                .containsExactly("amount-threshold", "velocity-count");

        // rule filter
        var byRule = evaluationRepository.search(new FlagQuery(Optional.empty(),
                Optional.of(new RuleId("velocity-count")), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), true, Optional.empty(), 50));
        assertThat(byRule.items()).hasSize(2);

        // minSeverity HIGH -> HIGH and CRITICAL only
        var bySeverity = evaluationRepository.search(new FlagQuery(Optional.empty(), Optional.empty(),
                Optional.of(Severity.HIGH), Optional.empty(), Optional.empty(), Optional.empty(),
                true, Optional.empty(), 50));
        assertThat(bySeverity.items()).extracting(f -> f.severity())
                .containsExactly(Severity.CRITICAL, Severity.HIGH);

        // decision filter (joined through evaluation)
        var byDecision = evaluationRepository.search(new FlagQuery(Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(Decision.BLOCK), Optional.empty(), Optional.empty(),
                true, Optional.empty(), 50));
        assertThat(byDecision.items()).hasSize(1);
        assertThat(byDecision.items().get(0).ruleId().value()).isEqualTo("amount-threshold");

        // from inclusive / to exclusive on fraud_flag.created_at
        var byWindow = evaluationRepository.search(new FlagQuery(Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(base.plusMillis(2000)),
                Optional.of(base.plusMillis(4000)), true, Optional.empty(), 50));
        assertThat(byWindow.items()).extracting(f -> f.ruleId().value())
                .containsExactly("blocklist", "amount-threshold");

        // malformed cursors rejected
        assertThatThrownBy(() -> evaluationRepository.search(query(true, Optional.of("not!a!cursor"), 10)))
                .isInstanceOf(IllegalArgumentException.class);
        var badPayload = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("garbage".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> evaluationRepository.search(query(true, Optional.of(badPayload), 10)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------- aggregates ----------

    private void seedAggregateFixture() {
        var now = nowMillis();
        var t1 = txn(UUID.randomUUID(), "EXT-A1", "CUST-S", now.minusSeconds(90));
        var t2 = txn(UUID.randomUUID(), "EXT-A2", "CUST-S", now.minusSeconds(60));
        var t3 = txn(UUID.randomUUID(), "EXT-A3", "CUST-S", now.minusSeconds(30));
        List.of(t1, t2, t3).forEach(transactionRepository::saveIfAbsent);
        evaluationRepository.save(evaluation(t1.id(), "CUST-S", "rs-A", Decision.ALLOW, 10,
                List.of(), List.of(), now));
        evaluationRepository.save(evaluation(t2.id(), "CUST-S", "rs-A", Decision.REVIEW, 50,
                List.of(flag("velocity-count", Severity.MEDIUM, false),
                        flag("amount-threshold", Severity.HIGH, false)), List.of(), now));
        evaluationRepository.save(evaluation(t3.id(), "CUST-S", "rs-A", Decision.BLOCK, 90,
                List.of(flag("velocity-count", Severity.MEDIUM, false)),
                List.of(new RuleOutcome.Errored(new RuleId("structuring"), 1, "bad params")), now));
    }

    @Test
    void summariseAggregatesCustomerWindow() {
        seedAggregateFixture();
        CustomerRiskSummary s = evaluationRepository.summarise(new CustomerId("CUST-S"), Duration.ofDays(1));
        assertThat(s.customerId().value()).isEqualTo("CUST-S");
        assertThat(s.transactionCount()).isEqualTo(3);
        assertThat(s.flaggedCount()).isEqualTo(2);
        assertThat(s.maxScore()).isEqualTo(90);
        assertThat(s.averageScore()).isEqualTo(50.0);
        assertThat(s.decisionCounts()).containsEntry(Decision.ALLOW, 1L)
                .containsEntry(Decision.REVIEW, 1L).containsEntry(Decision.BLOCK, 1L);
        assertThat(s.topRules())
                .containsEntry(new RuleId("velocity-count"), 2L)
                .containsEntry(new RuleId("amount-threshold"), 1L);

        var empty = evaluationRepository.summarise(new CustomerId("CUST-NONE"), Duration.ofDays(1));
        assertThat(empty.transactionCount()).isZero();
        assertThat(empty.flaggedCount()).isZero();
        assertThat(empty.maxScore()).isZero();
        assertThat(empty.averageScore()).isEqualTo(0.0);
    }

    @Test
    void hitStatsCountsFiredErroredAndRateOverEvaluations() {
        seedAggregateFixture();
        var stats = evaluationRepository.hitStats(Duration.ofDays(1));
        // all seeded rules present: 8 code + 10 catalogue (V9/V10) + 5 Phase B1 auth (V11) + 4 cross-customer (V12) + 5 Phase D (V13)
        assertThat(stats).hasSize(32);
        assertThat(stats.get(new RuleId("night-time-high-value")).fired()).isZero();
        assertThat(stats.get(new RuleId("high-value-new-merchant")).fired()).isZero();
        var velocity = stats.get(new RuleId("velocity-count"));
        assertThat(velocity.evaluated()).isEqualTo(3); // post-hoc definition: evaluations in window
        assertThat(velocity.fired()).isEqualTo(2);
        assertThat(velocity.errored()).isZero();
        assertThat(velocity.fireRate()).isEqualTo(2.0 / 3.0);
        assertThat(stats.get(new RuleId("amount-threshold")).fired()).isEqualTo(1);
        assertThat(stats.get(new RuleId("structuring")).errored()).isEqualTo(1);
        assertThat(stats.get(new RuleId("structuring")).fired()).isZero();
        assertThat(stats.get(new RuleId("blocklist")).fired()).isZero();
        assertThat(stats.get(new RuleId("blocklist")).fireRate()).isZero();

        // AUD-04: repeat call within TTL serves the cached snapshot (same instance);
        // clearing the cache forces recomputation with equal values.
        var cachedAgain = evaluationRepository.hitStats(Duration.ofDays(1));
        assertThat(cachedAgain).isSameAs(stats);
        var adapter = (com.druzod.fraud.engine.adapter.out.persistence.adapter.EvaluationPersistenceAdapter) evaluationRepository;
        var calculator = org.springframework.test.util.ReflectionTestUtils.getField(adapter, "hitStatsCalculator");
        ((java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(calculator, "cache")).clear();
        var recomputed = evaluationRepository.hitStats(Duration.ofDays(1));
        assertThat(recomputed).isNotSameAs(stats).isEqualTo(stats);
    }

    // ---------- rule definitions ----------

    @Test
    void seedContainsAllEightRulesWithSection6Defaults() {
        var all = ruleDefinitionPort.loadAll();
        assertThat(all).extracting(d -> d.ruleId().value()).containsExactlyInAnyOrder(
                "amount-threshold", "velocity-count", "velocity-amount", "impossible-travel",
                "spending-spike", "new-merchant-high-value", "blocklist", "structuring",
                "night-time-high-value", "high-value-new-merchant",
                "unusual-transaction-time", "dormant-account-activity", "geographic-velocity",
                "card-testing-indicator", "unusual-channel", "duplicate-transaction-indicator",
                "card-not-present-anomaly", "round-amount-high-value",
                // Phase B1 auth rules (V11): disabled SHADOW like the other declarative seeds
                "multiple-failed-logins", "failed-payment-burst", "password-reset-then-payment",
                "new-device-then-payment", "beneficiary-added-then-payment",
                // Phase B2/C cross-customer rules (V12)
                "merchant-velocity-anomaly", "shared-device-indicator", "unusual-country-share",
                "beneficiary-concentration",
                // Phase D (V13): account flows, beneficiary network, merchant outcomes
                "pass-through-activity", "balance-depletion", "beneficiary-sender-surge",
                "merchant-refund-anomaly", "merchant-chargeback-anomaly");
        // code rules: enabled ACTIVE; declarative YAML rules (V9/V10/V11/V12/V13): disabled SHADOW until enabled
        var declarativeIds = java.util.Set.of("night-time-high-value", "high-value-new-merchant",
                "unusual-transaction-time", "dormant-account-activity", "geographic-velocity",
                "card-testing-indicator", "unusual-channel", "duplicate-transaction-indicator",
                "card-not-present-anomaly", "round-amount-high-value",
                // Phase B1 auth rules (V11): disabled SHADOW like the other declarative seeds
                "multiple-failed-logins", "failed-payment-burst", "password-reset-then-payment",
                "new-device-then-payment", "beneficiary-added-then-payment",
                // Phase B2/C cross-customer rules (V12)
                "merchant-velocity-anomaly", "shared-device-indicator", "unusual-country-share",
                "beneficiary-concentration",
                // Phase D (V13): account flows, beneficiary network, merchant outcomes
                "pass-through-activity", "balance-depletion", "beneficiary-sender-surge",
                "merchant-refund-anomaly", "merchant-chargeback-anomaly");
        assertThat(all).filteredOn(d -> !declarativeIds.contains(d.ruleId().value()))
                .allMatch(d -> d.version() == 1 && d.enabled() && d.mode() == RuleMode.ACTIVE);
        assertThat(all).filteredOn(d -> declarativeIds.contains(d.ruleId().value()))
                .allMatch(d -> d.version() == 1 && !d.enabled() && d.mode() == RuleMode.SHADOW);

        var amount = all.stream().filter(d -> d.ruleId().value().equals("amount-threshold")).findFirst().orElseThrow();
        @SuppressWarnings("unchecked")
        var thresholds = (Map<String, Object>) amount.params().get("thresholds");
        assertThat(thresholds).containsEntry("ZAR", 25000).containsEntry("USD", 1500).containsEntry("EUR", 1400);
        assertThat(amount.params()).containsEntry("default", 1500);

        var velocity = all.stream().filter(d -> d.ruleId().value().equals("velocity-count")).findFirst().orElseThrow();
        assertThat(velocity.params()).containsEntry("window", "PT10M").containsEntry("maxCount", 5);

        var blocklist = all.stream().filter(d -> d.ruleId().value().equals("blocklist")).findFirst().orElseThrow();
        assertThat(blocklist.params()).containsEntry("countries", List.of("KP", "IR"))
                .containsEntry("mccs", List.of("7995"));
    }

    @Test
    void ruleUpdateChangesRowAndWritesAudit() {
        var updated = ruleDefinitionPort.update(new RuleId("velocity-count"), false, RuleMode.SHADOW,
                Map.of("window", "PT15M", "maxCount", 9), "tester-1");
        assertThat(updated.enabled()).isFalse();
        assertThat(updated.mode()).isEqualTo(RuleMode.SHADOW);
        assertThat(updated.params()).containsEntry("maxCount", 9);
        assertThat(updated.updatedBy()).isEqualTo("tester-1");

        var reloaded = ruleDefinitionPort.loadAll().stream()
                .filter(d -> d.ruleId().value().equals("velocity-count")).findFirst().orElseThrow();
        assertThat(reloaded.enabled()).isFalse();
        assertThat(reloaded.mode()).isEqualTo(RuleMode.SHADOW);
        assertThat(reloaded.params()).containsEntry("window", "PT15M");

        var audit = jdbc.queryForList("""
                        SELECT CAST(old_value AS text) AS old_value, CAST(new_value AS text) AS new_value, changed_by
                        FROM rule_definition_audit WHERE rule_id = 'velocity-count' ORDER BY id ASC
                        """);
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).get("old_value").toString().replace(" ", "")).contains("\"maxCount\":5");
        assertThat(audit.get(0).get("new_value").toString().replace(" ", "")).contains("\"maxCount\":9");
        assertThat(audit.get(0).get("changed_by")).isEqualTo("tester-1");
    }

    @Test
    void ruleUpdateOfMissingRuleThrowsAndWritesNoAudit() {
        assertThatThrownBy(() -> ruleDefinitionPort.update(new RuleId("no-such-rule"), true,
                RuleMode.ACTIVE, Map.of(), "tester"))
                .isInstanceOf(NoSuchElementException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rule_definition_audit", Integer.class)).isZero();
    }

    // ---------- outcomes / AI config / ML score (Stages 1+4) ----------

    @Test
    void outcomeAppendVersionsCorrectionsAndRulePerformance() {
        var now = nowMillis();
        var tx = txn(UUID.randomUUID(), "EXT-OUT-1", "CUST-O", now.minusSeconds(30));
        transactionRepository.saveIfAbsent(tx);
        var eval = evaluation(tx.id(), "CUST-O", "rs-A", Decision.BLOCK, 80,
                List.of(flag("velocity-count", Severity.MEDIUM, false)), List.of(), now);
        evaluationRepository.save(eval);

        var v1 = outcomeRepository.append(new com.druzod.fraud.engine.domain.model.EvaluationOutcome(
                UUID.randomUUID(), eval.id().value(), tx.id(),
                com.druzod.fraud.engine.domain.model.FraudOutcome.INCONCLUSIVE, null, "analyst-1", now, "MANUAL", 1));
        assertThat(v1.version()).isEqualTo(1);
        var v2 = outcomeRepository.append(new com.druzod.fraud.engine.domain.model.EvaluationOutcome(
                UUID.randomUUID(), eval.id().value(), tx.id(),
                com.druzod.fraud.engine.domain.model.FraudOutcome.CONFIRMED_FRAUD, "chargeback CB-1", "analyst-1", now.plusSeconds(10), "CHARGEBACK", 1));
        assertThat(v2.version()).isEqualTo(2);

        assertThat(outcomeRepository.latestByEvaluationId(eval.id().value()).orElseThrow().outcome())
                .isEqualTo(com.druzod.fraud.engine.domain.model.FraudOutcome.CONFIRMED_FRAUD);
        assertThat(outcomeRepository.historyByEvaluationId(eval.id().value())).hasSize(2);

        var perf = outcomeRepository.rulePerformance(now.minusSeconds(60), now.plusSeconds(60));
        assertThat(perf).extracting(p -> p.ruleId().value()).contains("velocity-count");
        var vp = perf.stream().filter(p -> p.ruleId().value().equals("velocity-count")).findFirst().orElseThrow();
        assertThat(vp.fired()).isGreaterThanOrEqualTo(1);
        assertThat(vp.confirmedFraud()).isGreaterThanOrEqualTo(1);
        assertThat(vp.precision()).isEqualTo(1.0);
    }

    @Test
    void aiConfigDefaultsOffThenPersistsVersionedSnapshots() {
        assertThat(aiConfigPort.loadLatest().mlMode())
                .isEqualTo(com.druzod.fraud.engine.domain.model.MlMode.OFF);
        assertThat(aiConfigPort.loadLatest().modelVersion()).isEqualTo("none");

        var next = new com.druzod.fraud.engine.domain.model.AiConfigSnapshot(
                true, com.druzod.fraud.engine.domain.model.MlMode.SHADOW, false, false,
                "gbm-v1", "fraud-features-v1", 1, 0.70, true, true);
        aiConfigPort.save(next, "tester");
        var loaded = aiConfigPort.loadLatest();
        assertThat(loaded.mlMode()).isEqualTo(com.druzod.fraud.engine.domain.model.MlMode.SHADOW);
        assertThat(loaded.modelVersion()).isEqualTo("gbm-v1");
        assertThat(loaded.scoringConfigurationVersion()).isEqualTo(1);
    }

    @Test
    void mlScorePersistsWithFeatures() {
        var now = nowMillis();
        var tx = txn(UUID.randomUUID(), "EXT-ML-1", "CUST-M", now.minusSeconds(30));
        transactionRepository.saveIfAbsent(tx);
        var eval = evaluation(tx.id(), "CUST-M", "rs-A", Decision.REVIEW, 40,
                List.of(flag("velocity-count", Severity.MEDIUM, false)), List.of(), now);
        evaluationRepository.save(eval);

        var features = new com.druzod.fraud.engine.domain.model.FraudFeatureVector(
                "fraud-features-v1", tx.occurredAt(), Map.of("amount_vs_median", 12.5, "velocity_count_1h", 7.0));
        var score = new com.druzod.fraud.engine.domain.model.ModelScore(0.83, "gbm-v1", "fraud-features-v1", Map.of("amount_vs_median", 0.4));
        var snapshot = new com.druzod.fraud.engine.domain.model.AiConfigSnapshot(
                true, com.druzod.fraud.engine.domain.model.MlMode.SHADOW, false, false,
                "gbm-v1", "fraud-features-v1", 3, 0.70, true, true);
        mlScorePort.persist(eval.id().value(), score, features, snapshot);
        mlScorePort.persist(eval.id().value(), score, features, snapshot); // idempotent per evaluation

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ml_score WHERE evaluation_id = ?",
                Integer.class, eval.id().value())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT fraud_probability FROM ml_score WHERE evaluation_id = ?",
                Double.class, eval.id().value())).isEqualTo(0.83);
    }
}
