package com.druzod.fraud.engine.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registers the per-IP API rate limiter (P0 hardening). Tunable via fraud.security.rate-limit.requests-per-second. */
@Configuration
public class RateLimitConfig {

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(
            @Value("${fraud.security.rate-limit.requests-per-second:200}") long requestsPerSecond) {
        var registration = new FilterRegistrationBean<>(new RateLimitFilter(requestsPerSecond));
        registration.addUrlPatterns("/api/v1/*");
        registration.setOrder(Integer.MIN_VALUE + 10);
        return registration;
    }
}
