package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.config.properties.FraudKafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import org.apache.kafka.common.TopicPartition;

/**
 * Kafka container wiring (Phase 3): exponential-backoff retries (fraud.kafka.retry.*) with a
 * dead-letter recoverer to {@code <inbound>.dlt} for records that exhaust retries.
 * Non-retryable payload errors never reach this handler — the listener routes them to the DLT
 * itself and acknowledges (see TransactionEventListener Javadoc).
 * Concurrency matches partition count (6); virtual threads do not change the partition model.
 */
@Configuration
@EnableConfigurationProperties(FraudKafkaProperties.class)
public class KafkaConfig {

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            KafkaTemplate<String, String> kafkaTemplate,
            FraudKafkaProperties properties) {

        var recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, exception) -> new TopicPartition(properties.dltTopic(), record.partition()));

        var backOff = new ExponentialBackOff();
        backOff.setInitialInterval(properties.retry().initialInterval().toMillis());
        backOff.setMultiplier(properties.retry().multiplier());
        backOff.setMaxInterval(properties.retry().initialInterval().toMillis() * 10);
        backOff.setMaxAttempts(properties.retry().attempts());

        var errorHandler = new DefaultErrorHandler(recoverer, backOff);

        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(errorHandler);
        factory.setConcurrency(properties.concurrency());
        // MANUAL (not MANUAL_IMMEDIATE): per-record synchronous commits capped throughput
        // well below target in load testing. MANUAL commits offsets asynchronously after
        // processing; a crash may redeliver the last batch, which DB idempotency (D4) absorbs.
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL);
        return factory;
    }
}
