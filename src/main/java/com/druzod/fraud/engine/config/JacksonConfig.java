package com.druzod.fraud.engine.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Jackson 3 (tools.jackson). Boot 4 auto-configures an ObjectMapper; this JsonMapper bean is
 * what the Kafka adapters use for explicit deserialisation (§11: no JsonDeserializer/type headers).
 */
@Configuration
public class JacksonConfig {

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(JsonMapper.class)
    JsonMapper jsonMapper() {
        return JsonMapper.builder()
                .findAndAddModules()
                .build();
    }
}
