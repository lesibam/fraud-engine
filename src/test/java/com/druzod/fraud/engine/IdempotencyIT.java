package com.druzod.fraud.engine;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Full-boot IT (Phase 5 gate #8/#9-adjacent): a valid Kafka event produces exactly one
 * evaluation even when the SAME eventId is delivered twice; a malformed payload lands in
 * the DLT without stalling the partition (a following valid event is still processed).
 * Requires Docker (Testcontainers). Skipped shapes are not used — failure here is a failure.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "fraud.engine.registry.poll-interval=PT5M"
})
class IdempotencyIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.0.0"))
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "true");

    static {
        POSTGRES.start();
        KAFKA.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;

    private int evaluationCount(String transactionId) {
        Integer n = jdbc.queryForObject("select count(*) from evaluation where transaction_id = ?",
                Integer.class, UUID.fromString(transactionId));
        return n == null ? 0 : n;
    }

    private void await(String what, java.util.function.BooleanSupplier cond) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (System.nanoTime() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(250);
        }
        fail("timed out waiting for: " + what);
    }

    private String eventJson(String eventId, String txId, String ext, String customer) {
        return """
                {"eventId":"%s","schemaVersion":1,"transactionId":"%s","externalId":"%s","customerId":"%s","amount":"99999","currency":"ZAR","merchantId":"MER-9","merchantCategoryCode":"7995","country":"ZA","channel":"CARD_NOT_PRESENT","category":"GAMBLING","occurredAt":"2026-12-11T18:22:01Z"}
                """.formatted(eventId, txId, ext, customer).strip();
    }

    @Test
    void duplicateEventIdProducesExactlyOneEvaluationAndMalformedLandsInDlt() throws Exception {
        String eventId = UUID.randomUUID().toString();
        String txId = UUID.randomUUID().toString();
        String json = eventJson(eventId, txId, "IT-1", "CUST-IT");

        kafka.send("fraud.transactions.categorized.v1", "CUST-IT", json).get();
        await("first evaluation", () -> evaluationCount(txId) == 1);

        // Duplicate delivery of the SAME eventId (at-least-once redelivery).
        kafka.send("fraud.transactions.categorized.v1", "CUST-IT", json).get();
        Thread.sleep(3000);
        assertEquals(1, evaluationCount(txId), "duplicate eventId must yield exactly one evaluation");

        // Malformed payload -> DLT, partition not stalled.
        kafka.send("fraud.transactions.categorized.v1", "CUST-IT", "not-json{{").get();

        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-dlt-reader-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        boolean sawDlt = false;
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(java.util.List.of("fraud.transactions.categorized.v1.dlt"));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (System.nanoTime() < deadline && !sawDlt) {
                var records = consumer.poll(Duration.ofSeconds(2));
                for (var r : records) {
                    if ("not-json{{".equals(r.value())) sawDlt = true;
                }
            }
        }
        assertTrue(sawDlt, "malformed payload must land in the DLT");

        // Partition still processing after the poison record.
        String tx2 = UUID.randomUUID().toString();
        kafka.send("fraud.transactions.categorized.v1", "CUST-IT",
                eventJson(UUID.randomUUID().toString(), tx2, "IT-2", "CUST-IT")).get();
        await("post-DLT evaluation", () -> evaluationCount(tx2) == 1);
    }
}
