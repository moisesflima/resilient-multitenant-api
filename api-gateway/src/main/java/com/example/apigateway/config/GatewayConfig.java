package com.example.apigateway.config;

import com.example.apigateway.filter.TenantContextFilter;
import com.example.apigateway.filter.RateLimitFilter;
import com.example.apigateway.filter.CorrelationIdFilter;
import com.example.apigateway.security.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;

/**
 * Gateway configuration including routes, filters, and CORS.
 */
@Configuration
public class GatewayConfig {

    @Value("${gateway.cors.allowed-origins:http://localhost:3000}")
    private String allowedOrigins;

    @Value("${gateway.routes.customer-api:http://customer-api:8081}")
    private String customerApiUri;

    @Value("${gateway.routes.pricing-api:http://pricing-api:8082}")
    private String pricingApiUri;

    /**
     * Defines API routes with filters for tenancy, rate limiting, and resilience.
     */
    @Bean
    public RouteLocator gatewayRoutes(RouteLocatorBuilder builder,
                                      TenantContextFilter tenantContextFilter,
                                      RateLimitFilter rateLimitFilter,
                                      CorrelationIdFilter correlationIdFilter) {
        return builder.routes()
            // Customer API routes
            .route("customer-api", r -> r
                .path("/api/customers/**")
                .filters(f -> f
                    .filter(tenantContextFilter)
                    .filter(rateLimitFilter)
                    .filter(correlationIdFilter)
                    .circuitBreaker(c -> c
                        .setName("customer-api-cb")
                        .setFallbackUri("forward:/fallback/customer-api"))
                    .retry(retry -> retry
                        .setRetries(2)
                        .setMethods(HttpMethod.GET)
                        .setStatuses(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)
                        .setBackoff(100, 2, true))
                )
                .uri(customerApiUri)
            )

            // Pricing API routes
            .route("pricing-api", r -> r
                .path("/api/quotes/**")
                .filters(f -> f
                    .filter(tenantContextFilter)
                    .filter(rateLimitFilter)
                    .filter(correlationIdFilter)
                    .circuitBreaker(c -> c
                        .setName("pricing-api-cb")
                        .setFallbackUri("forward:/fallback/pricing-api"))
                    .timeout(5000)
                )
                .uri(pricingApiUri)
            )

            // Fallback routes
            .route("fallback-customer", r -> r
                .path("/fallback/customer-api")
                .uri("forward:/api/fallback/customer")
            )
            .route("fallback-pricing", r -> r
                .path("/fallback/pricing-api")
                .uri("forward:/api/fallback/pricing")
            )
            .build();
    }

    /**
     * WebClient for downstream service calls with load balancing.
     */
    @Bean
    @LoadBalanced
    public WebClient.Builder webClientBuilder() {
        return WebClient.builder();
    }

    /**
     * CORS configuration for demo origins.
     */
    @Bean
    public CorsWebFilter corsWebFilter() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(allowedOrigins.split(",")));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsWebFilter(source);
    }

    /**
     * Security filter chain is configured in SecurityConfig.
     * This bean ensures JwtAuthenticationFilter is registered.
     */
    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(
            @Value("${jwt.secret:demo-secret}") String secret) {
        return new JwtAuthenticationFilter(secret);
    }
}