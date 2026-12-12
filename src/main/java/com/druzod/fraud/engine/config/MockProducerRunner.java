package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.config.properties.FraudKafkaProperties;
import com.druzod.fraud.engine.config.properties.MockProducerProperties;
import com.github.f4b6a3.uuid.UuidCreator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Dev/demo event generator, active ONLY under the `mock-producer` profile
 * (e.g. `--spring.profiles.active=local,mock-producer`). This makes the guide's
 * §9.4 boot command produce traffic; the standalone equivalent lives in
 * tools/mock-producer. Never active in local/secure defaults.
 *
 * Events are keyed by customerId (load-bearing for ordering-sensitive rules) and
 * rotate through injected patterns: benign, a velocity burst, large amounts,
 * a blocklisted country, an impossible-travel pair (ZA then US minutes later),
 * and a structuring sequence just under the 25,000 ZAR threshold.
 */
@Component
@Profile("mock-producer")
public class MockProducerRunner {

    private static final Logger log = LoggerFactory.getLogger(MockProducerRunner.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final MockProducerProperties properties;
    private final String topic;
    private final AtomicLong seq = new AtomicLong();
    private volatile String pendingTravelCustomer;

    public MockProducerRunner(KafkaTemplate<String, String> kafkaTemplate,
                              MockProducerProperties properties,
                              FraudKafkaProperties kafkaProperties) {
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.topic = kafkaProperties.inboundTopic();
    }

    @Scheduled(initialDelay = 2_000, fixedDelay = 1_000)
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        for (String[] keyed : buildEvents(properties.ratePerSecond())) {
            try {
                kafkaTemplate.send(topic, keyed[0], keyed[1]);
            } catch (RuntimeException e) {
                log.warn("mock producer send failed (key={}): {}", keyed[0], e.toString());
            }
        }
    }

    /** Builds the next {@code count} events as [customerKey, json] pairs (also used by tests). */
    List<String[]> buildEvents(int count) {
        var events = new ArrayList<String[]>(count);
        for (int i = 0; i < count; i++) {
            events.add(nextEvent());
        }
        return events;
    }

    private String[] nextEvent() {
        Instant now = Instant.now();
        // Second leg of an impossible-travel pair takes priority on the next slot.
        String pending = pendingTravelCustomer;
        if (pending != null) {
            pendingTravelCustomer = null;
            return event(pending, "500.0000", "US", now);
        }
        long slot = Math.floorMod(seq.getAndIncrement(), 20);
        if (slot < 10) {
            String customer = "CUST-MOCK-%03d".formatted(1 + (int) (seq.get() % properties.customers()));
            return event(customer, "120.0000", "ZA", now);
        }
        if (slot < 14) {
            return event("CUST-MOCK-BURST", "100.0000", "ZA", now);
        }
        if (slot < 16) {
            String customer = "CUST-MOCK-%03d".formatted(1 + (int) (seq.get() % properties.customers()));
            return event(customer, "30000.0000", "ZA", now);
        }
        if (slot == 16) {
            String customer = "CUST-MOCK-%03d".formatted(1 + (int) (seq.get() % properties.customers()));
            return event(customer, "100.0000", "KP", now);
        }
        if (slot == 17) {
            String customer = "CUST-MOCK-TRAVEL";
            pendingTravelCustomer = customer;
            return event(customer, "500.0000", "ZA", now.minus(20, ChronoUnit.MINUTES));
        }
        // slots 18-19: structuring — just under the 25,000 reporting threshold
        return event("CUST-MOCK-STRUCT", "24000.0000", "ZA", now);
    }

    private String[] event(String customerId, String amount, String country, Instant occurredAt) {
        var eventId = UuidCreator.getTimeOrderedEpoch();
        var transactionId = UuidCreator.getTimeOrderedEpoch();
        String json = """
                {"eventId":"%s","schemaVersion":1,"transactionId":"%s","externalId":"MOCK-%s","customerId":"%s","amount":"%s","currency":"ZAR","merchantId":"MER-MOCK","merchantCategoryCode":"5812","country":"%s","channel":"CARD_NOT_PRESENT","category":"ENTERTAINMENT","occurredAt":"%s"}"""
                .formatted(eventId, transactionId, eventId, customerId, amount, country, occurredAt);
        return new String[]{customerId, json};
    }
}
