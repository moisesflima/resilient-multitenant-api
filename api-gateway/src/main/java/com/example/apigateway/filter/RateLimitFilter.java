package com.example.apigateway.filter;

import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Filter for tenant-aware rate limiting using Resilience4j.
 * Limits: alpha=10 req/min, beta=30 req/min (configurable).
 */
@Component
public class RateLimitFilter extends AbstractGatewayFilterFactory<RateLimitFilter.Config> {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final Map<String, RateLimiter> rateLimiters = new ConcurrentHashMap<>();
    private final RateLimiterRegistry registry = RateLimiterRegistry.ofDefaults();

    public RateLimitFilter() {
        super(Config.class);
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            String tenantId = exchange.getRequest().getHeaders().getFirst("X-Tenant-ID");
            
            if (tenantId == null) {
                log.warn("Rate limit check skipped - no tenant ID");
                return chain.filter(exchange);
            }

            RateLimiter rateLimiter = rateLimiters.computeIfAbsent(tenantId, this::createRateLimiter);

            // Try to acquire permission
            if (rateLimiter.acquirePermission()) {
                // Add rate limit headers
                ServerWebExchange mutatedExchange = exchange.mutate()
                    .request(builder -> builder
                        .header("X-RateLimit-Limit", String.valueOf(rateLimiter.getRateLimiterConfig().getLimitForPeriod()))
                        .header("X-RateLimit-Remaining", String.valueOf(rateLimiter.getAvailablePermissions()))
                        .build())
                    .build();

                return chain.filter(mutatedExchange);
            } else {
                // Rate limit exceeded
                log.warn("Rate limit exceeded for tenant: {}", tenantId);
                
                ServerWebExchange responseExchange = exchange.mutate()
                    .request(builder -> builder
                        .header("X-RateLimit-Limit", String.valueOf(rateLimiter.getRateLimiterConfig().getLimitForPeriod()))
                        .header("X-RateLimit-Remaining", "0")
                        .header("Retry-After", String.valueOf(rateLimiter.getRateLimiterConfig().getLimitRefreshPeriod().getSeconds()))
                        .build())
                    .build();

                responseExchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                responseExchange.getResponse().getHeaders().setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
                
                String errorBody = String.format(
                    "{\"error\": \"Rate limit exceeded\", \"tenant\": \"%s\", \"limit\": %d, \"retryAfter\": %d}",
                    tenantId,
                    rateLimiter.getRateLimiterConfig().getLimitForPeriod(),
                    rateLimiter.getRateLimiterConfig().getLimitRefreshPeriod().getSeconds()
                );

                return responseExchange.getResponse().writeWith(
                    Mono.just(responseExchange.getResponse().bufferFactory().wrap(errorBody.getBytes()))
                );
            }
        };
    }

    private RateLimiter createRateLimiter(String tenantId) {
        // Default limits - in production, load from config
        int limitForPeriod = "alpha".equals(tenantId) ? 10 : 30;
        Duration limitRefreshPeriod = Duration.ofMinutes(1);

        RateLimiterConfig config = RateLimiterConfig.custom()
            .limitForPeriod(limitForPeriod)
            .limitRefreshPeriod(limitRefreshPeriod)
            .timeoutDuration(Duration.ZERO)
            .build();

        log.info("Created rate limiter for tenant '{}': {} req/{}", tenantId, limitForPeriod, limitRefreshPeriod);
        return registry.rateLimiter(tenantId, config);
    }

    public static class Config {
        // Configuration properties if needed
    }
}