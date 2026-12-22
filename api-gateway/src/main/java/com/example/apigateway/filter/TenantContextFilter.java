package com.example.apigateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Filter to extract and validate tenant context from JWT claims.
 * Adds tenant_id header to downstream requests.
 */
@Component
public class TenantContextFilter extends AbstractGatewayFilterFactory<TenantContextFilter.Config> {

    private static final Logger log = LoggerFactory.getLogger(TenantContextFilter.class);

    public TenantContextFilter() {
        super(Config.class);
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            // Extract tenant_id from JWT claims (set by JwtAuthenticationFilter)
            String tenantId = exchange.getRequest().getHeaders().getFirst("X-Tenant-ID");
            
            if (tenantId == null || tenantId.isBlank()) {
                log.warn("Missing tenant_id in request: {}", exchange.getRequest().getPath());
                return Mono.error(new TenantResolutionException("Tenant ID not found in token"));
            }

            // Validate tenant format
            if (!tenantId.matches("^[a-z0-9-]+$")) {
                log.warn("Invalid tenant_id format: {}", tenantId);
                return Mono.error(new TenantResolutionException("Invalid tenant ID format"));
            }

            // Add tenant_id to request headers for downstream services
            ServerWebExchange mutatedExchange = exchange.mutate()
                .request(builder -> builder
                    .header("X-Tenant-ID", tenantId)
                    .build())
                .build();

            log.debug("Tenant context set: {}", tenantId);
            return chain.filter(mutatedExchange);
        }
    }

    public static class Config {
        // Configuration properties if needed
    }

    /**
     * Exception for tenant resolution failures.
     */
    public static class TenantResolutionException extends RuntimeException {
        public TenantResolutionException(String message) {
            super(message);
        }
    }
}