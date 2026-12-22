package com.example.apigateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Filter to add correlation ID to requests for distributed tracing.
 * Generates new ID if not present, propagates existing one.
 */
@Component
public class CorrelationIdFilter extends AbstractGatewayFilterFactory<CorrelationIdFilter.Config> {

    private static final Logger log = LoggerFactory.getLogger(CorrelationIdFilter.class);
    private static final String CORRELATION_ID_HEADER = "X-Correlation-ID";

    public CorrelationIdFilter() {
        super(Config.class);
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            String correlationId = exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER);
            
            if (correlationId == null || correlationId.isBlank()) {
                correlationId = UUID.randomUUID().toString();
                log.debug("Generated new correlation ID: {}", correlationId);
            } else {
                log.debug("Using existing correlation ID: {}", correlationId);
            }

            // Add correlation ID to request headers for downstream
            ServerWebExchange mutatedExchange = exchange.mutate()
                .request(builder -> builder
                    .header(CORRELATION_ID_HEADER, correlationId)
                    .build())
                .build();

            // Add correlation ID to response headers
            return chain.filter(mutatedExchange)
                .then(Mono.fromRunnable(() -> {
                    mutatedExchange.getResponse().getHeaders().add(CORRELATION_ID_HEADER, correlationId);
                }));
        }
    }

    public static class Config {
        // Configuration properties if needed
    }
}