package com.example.customerapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Customer API Application.
 */
@SpringBootApplication
@EntityScan(basePackages = "com.example.customerapi.domain")
@EnableJpaRepositories(basePackages = "com.example.customerapi.adapters.out.persistence")
public class CustomerApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(CustomerApiApplication.class, args);
    }
}