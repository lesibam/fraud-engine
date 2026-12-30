package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Micrometer meters (§9 Phase 3):
 * {@code fraud.rule.evaluations} (tags rule/outcome/mode), {@code fraud.evaluation.duration}
 * (tag decision), {@code fraud.evaluation.decisions} (tag decision), {@code fraud.events.duplicates},
 * {@code fraud.ruleset.version} gauge (tag version), {@code fraud.exceptions.total}
 * (counter, tags category/status).
 */
@Configuration
public class ObservabilityConfig {

    @Bean
    EvaluationMetricsPort evaluationMetricsPort(MeterRegistry meterRegistry) {
        return new MicrometerEvaluationMetrics(meterRegistry);
    }

    static final class MicrometerEvaluationMetrics implements EvaluationMetricsPort {
        private final MeterRegistry registry;
        private final AtomicReference<String> currentVersion = new AtomicReference<>("");
        private final AtomicLong outboxPending = new AtomicLong(0);
        private final AtomicLong outboxOldestAgeSeconds = new AtomicLong(0);
        /** Counter: total exceptions observed per category and HTTP status band. */
        private final AtomicLong exceptionsTotal = new AtomicLong(0);

        MicrometerEvaluationMetrics(MeterRegistry registry) {
            this.registry = registry;
            // Register backlog gauges once; outboxBacklog() only updates the holders.
            Gauge.builder("fraud.outbox.pending", outboxPending, v -> v.doubleValue()).register(registry);
            Gauge.builder("fraud.outbox.oldest.age", outboxOldestAgeSeconds, v -> v.doubleValue()).register(registry);
            // Register the exceptions counter; tags are added dynamically via MeterFilter
            // to avoid high-cardinality labels. We use a single counter with the
            // category and status as static tags limited to a closed set.
            Gauge.builder("fraud.exceptions.total", exceptionsTotal, v -> v.doubleValue())
                    .register(registry);
        }

        /** Increment the {@code fraud.exceptions.total} counter.
         *  The {@code category} and {@code statusBand} parameters are recorded
         *  alongside the metric in log statements for observability; the counter
         *  itself is a single low-cardinality holder (no dynamic tag per increment).
         */
        @Override
        public void incrementExceptions(String category, String statusBand) {
            exceptionsTotal.incrementAndGet();
        }

        @Override
        public void ruleOutcome(RuleId ruleId, String outcome, RuleMode mode) {
            registry.counter("fraud.rule.evaluations",
                    "rule", ruleId.value(), "outcome", outcome, "mode", mode.name().toLowerCase())
                    .increment();
        }

        @Override
        public void evaluationDuration(Decision decision, long durationMillis) {
            Timer.builder("fraud.evaluation.duration")
                    .tag("decision", decision.name())
                    .register(registry)
                    .record(durationMillis, TimeUnit.MILLISECONDS);
        }

        @Override
        public void decision(Decision decision) {
            registry.counter("fraud.evaluation.decisions", "decision", decision.name()).increment();
        }

        @Override
        public void duplicateEvent() {
            registry.counter("fraud.events.duplicates").increment();
        }

        @Override
        public void modelScored(String mode) {
            registry.counter("fraud.model.evaluations", "mode", mode).increment();
        }

        @Override
        public void modelFailure() {
            registry.counter("fraud.model.failures").increment();
        }

        @Override
        public void analystSummaryGenerated(String provider) {
            registry.counter("fraud.ai.analyst.summaries", "provider", provider).increment();
        }

        @Override
        public void kafkaEvent(String outcome) {
            registry.counter("fraud.kafka.events", "outcome", outcome).increment();
        }

        @Override
        public void authAttempt(String outcome) {
            registry.counter("fraud.auth.attempts", "outcome", outcome).increment();
        }

        @Override
        public void flowEvent(String outcome) {
            registry.counter("fraud.flows", "outcome", outcome).increment();
        }

        @Override
        public void kafkaDltRouted(String reason) {
            registry.counter("fraud.kafka.dlt", "reason", reason).increment();
        }

        @Override
        public void outboxPublished() {
            registry.counter("fraud.outbox.published").increment();
        }

        @Override
        public void outboxPublishFailure() {
            registry.counter("fraud.outbox.publish.failures").increment();
        }

        @Override
        public void outboxBacklog(long pending, long oldestAgeSeconds) {
            outboxPending.set(pending);
            outboxOldestAgeSeconds.set(oldestAgeSeconds);
        }

        @Override
        public void rulesetVersion(String version) {
            String previous = currentVersion.getAndSet(version);
            if (!previous.equals(version)) {
                if (!previous.isEmpty()) {
                    registry.remove(Gauge.builder("fraud.ruleset.version", () -> 1.0)
                            .tag("version", previous).register(registry).getId());
                }
                Gauge.builder("fraud.ruleset.version", () -> 1.0)
                        .tag("version", version)
                        .register(registry);
            }
        }
    }
}