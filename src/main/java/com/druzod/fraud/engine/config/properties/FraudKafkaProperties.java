package com.druzod.fraud.engine.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "fraud.kafka")
public record FraudKafkaProperties(
        String inboundTopic,
        String outboundTopic,
        String dltSuffix,
        int concurrency,
        Retry retry
) {
    public FraudKafkaProperties {
        if (inboundTopic == null) inboundTopic = "fraud.transactions.categorized.v1";
        if (outboundTopic == null) outboundTopic = "fraud.flags.raised.v1";
        if (dltSuffix == null) dltSuffix = ".dlt";
        if (concurrency < 1) concurrency = 6;
        if (retry == null) retry = new Retry(3, Duration.ofSeconds(1), 2.0);
    }

    public String dltTopic() {
        return inboundTopic + dltSuffix;
    }

    public record Retry(int attempts, Duration initialInterval, double multiplier) {
    }
}
