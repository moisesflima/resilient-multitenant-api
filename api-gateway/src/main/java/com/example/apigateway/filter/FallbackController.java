package com.example.apigateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Fallback controller for circuit breaker failures.
 * Returns typed fallback responses instead of silent failures.
 */
@RestController
@RequestMapping("/api/fallback")
public class FallbackController {

    private static final Logger log = LoggerFactory.getLogger(FallbackController.class);

    @GetMapping("/customer")
    public ResponseEntity<Map<String, Object>> customerFallback() {
        log.warn("Circuit breaker fallback: customer-api unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of(
                "error", "Service temporarily unavailable",
                "service", "customer-api",
                "message", "Customer service is currently unavailable. Please try again later.",
                "retryAfter", 30
            ));
    }

    @GetMapping("/pricing")
    public ResponseEntity<Map<String, Object>> pricingFallback() {
        log.warn("Circuit breaker fallback: pricing-api unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of(
                "error", "Service temporarily unavailable",
                "service", "pricing-api",
                "message", "Pricing service is currently unavailable. Using cached data may be stale.",
                "retryAfter", 30
            ));
    }
}