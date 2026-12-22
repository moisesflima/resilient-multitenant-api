package com.example.pricingapi.adapters.in.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Pricing API with configurable failure modes for demonstrating resilience patterns.
 * Modes: normal, slow, error, unavailable
 */
@RestController
@RequestMapping("/api/quotes")
public class PricingController {

    private static final Logger log = LoggerFactory.getLogger(PricingController.class);

    private final AtomicReference<FailureMode> failureMode = new AtomicReference<>(FailureMode.NORMAL);
    private final Random random = new Random();

    @Value("${pricing.base-price:100.00}")
    private BigDecimal basePrice;

    @Value("${pricing.variance-percent:10}")
    private int variancePercent;

    @GetMapping("/{sku}")
    public ResponseEntity<QuoteResponse> getQuote(@PathVariable String sku) {
        FailureMode mode = failureMode.get();

        log.info("Quote request for SKU: {} (mode: {})", sku, mode);

        switch (mode) {
            case SLOW -> {
                // Simulate slow response (10-30 seconds)
                int delay = 10000 + random.nextInt(20000);
                log.warn("Slow mode: delaying {}ms for SKU {}", delay, sku);
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
                }
            }
            case ERROR -> {
                // Return 5xx error
                log.warn("Error mode: returning 500 for SKU {}", sku);
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new QuoteResponse(sku, null, "PRICING_ERROR", "Internal pricing service error"));
            }
            case UNAVAILABLE -> {
                // Return 503
                log.warn("Unavailable mode: returning 503 for SKU {}", sku);
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new QuoteResponse(sku, null, "SERVICE_UNAVAILABLE", "Pricing service temporarily unavailable"));
            }
            case NORMAL -> {
                // Normal operation with some variance
            }
        }

        // Generate price with variance
        BigDecimal variance = basePrice.multiply(BigDecimal.valueOf(variancePercent / 100.0));
        BigDecimal minPrice = basePrice.subtract(variance);
        BigDecimal maxPrice = basePrice.add(variance);
        BigDecimal price = minPrice.add(BigDecimal.valueOf(random.nextDouble())
            .multiply(maxPrice.subtract(minPrice)))
            .setScale(2, BigDecimal.ROUND_HALF_UP);

        QuoteResponse response = new QuoteResponse(sku, price, "USD", "OK");
        log.debug("Returning quote for {}: {}", sku, price);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of(
            "status", "UP",
            "mode", failureMode.get().name(),
            "basePrice", basePrice,
            "variancePercent", variancePercent
        ));
    }

    @GetMapping("/mode")
    public ResponseEntity<Map<String, String>> getMode() {
        return ResponseEntity.ok(Map.of("mode", failureMode.get().name()));
    }

    @GetMapping("/mode/{mode}")
    public ResponseEntity<Map<String, String>> setMode(@PathVariable String mode) {
        try {
            FailureMode newMode = FailureMode.valueOf(mode.toUpperCase());
            failureMode.set(newMode);
            log.info("Pricing API mode changed to: {}", newMode);
            return ResponseEntity.ok(Map.of("mode", newMode.name(), "previous", mode));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                .body(Map.of("error", "Invalid mode. Valid modes: NORMAL, SLOW, ERROR, UNAVAILABLE"));
        }
    }

    public enum FailureMode {
        NORMAL, SLOW, ERROR, UNAVAILABLE
    }

    public record QuoteResponse(
        String sku,
        BigDecimal price,
        String currency,
        String status
    ) {}
}