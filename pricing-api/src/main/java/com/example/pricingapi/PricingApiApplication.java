package com.example.pricingapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Pricing API Application.
 * Simulates an unstable downstream service for resilience testing.
 */
@SpringBootApplication
public class PricingApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(PricingApiApplication.class, args);
    }
}