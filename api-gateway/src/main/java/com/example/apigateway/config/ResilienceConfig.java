package com.example.apigateway.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Resilience4j configuration for circuit breakers, retries, and time limiters.
 */
@Configuration
public class ResilienceConfig {

    /**
     * Circuit breaker for customer-api.
     * Opens after 50% failure rate in 10 seconds, stays open for 30 seconds.
     */
    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry() {
        CircuitBreakerConfig customerApiConfig = CircuitBreakerConfig.custom()
            .failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofSeconds(30))
            .slidingWindowSize(10)
            .minimumNumberOfCalls(5)
            .permittedNumberOfCallsInHalfOpenState(3)
            .automaticTransitionFromOpenToHalfOpenEnabled(true)
            .recordExceptions(
                java.net.ConnectException.class,
                java.util.concurrent.TimeoutException.class,
                org.springframework.web.reactive.function.client.WebClientResponseException.class
            )
            .build();

        return CircuitBreakerRegistry.of(customerApiConfig);
    }

    /**
     * Retry configuration for idempotent operations.
     */
    @Bean
    public RetryRegistry retryRegistry() {
        RetryConfig retryConfig = RetryConfig.custom()
            .maxAttempts(3)
            .waitDuration(Duration.ofMillis(200))
            .retryExceptions(
                java.net.ConnectException.class,
                java.util.concurrent.TimeoutException.class
            )
            .build();

        return RetryRegistry.of(retryConfig);
    }

    /**
     * Time limiter for downstream calls.
     */
    @Bean
    public TimeLimiterRegistry timeLimiterRegistry() {
        TimeLimiterConfig timeLimiterConfig = TimeLimiterConfig.custom()
            .timeoutDuration(Duration.ofSeconds(5))
            .build();

        return TimeLimiterRegistry.of(timeLimiterConfig);
    }
}