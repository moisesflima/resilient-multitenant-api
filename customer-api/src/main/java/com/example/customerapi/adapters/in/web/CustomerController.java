package com.example.customerapi.adapters.in.web;

import com.example.customerapi.application.CustomerService;
import com.example.customerapi.domain.Customer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST controller for customer management.
 * All endpoints require valid JWT with tenant_id claim.
 */
@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private static final Logger log = LoggerFactory.getLogger(CustomerController.class);

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    /**
     * Creates a new customer.
     */
    @PostMapping
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    public ResponseEntity<CustomerResponse> createCustomer(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateCustomerRequest request) {

        String tenantId = jwt.getClaimAsString("tenant_id");
        log.info("Creating customer for tenant: {}", tenantId);

        Customer customer = customerService.createCustomer(
            tenantId,
            request.name(),
            request.email(),
            request.phone(),
            request.address()
        );

        return ResponseEntity.status(HttpStatus.CREATED)
            .body(toResponse(customer));
    }

    /**
     * Gets a customer by ID.
     */
    @GetMapping("/{customerId}")
    @PreAuthorize("hasAnyRole('TENANT_READER', 'TENANT_ADMIN')")
    public ResponseEntity<CustomerResponse> getCustomer(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID customerId) {

        String tenantId = jwt.getClaimAsString("tenant_id");
        log.debug("Getting customer {} for tenant {}", customerId, tenantId);

        Customer customer = customerService.getCustomer(tenantId, customerId);
        return ResponseEntity.ok(toResponse(customer));
    }

    /**
     * Lists all customers for the tenant.
     */
    @GetMapping
    @PreAuthorize("hasAnyRole('TENANT_READER', 'TENANT_ADMIN')")
    public ResponseEntity<List<CustomerResponse>> listCustomers(@AuthenticationPrincipal Jwt jwt) {
        String tenantId = jwt.getClaimAsString("tenant_id");
        log.debug("Listing customers for tenant: {}", tenantId);

        List<Customer> customers = customerService.listCustomers(tenantId);
        return ResponseEntity.ok(customers.stream().map(this::toResponse).toList());
    }

    /**
     * Updates a customer.
     */
    @PutMapping("/{customerId}")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    public ResponseEntity<CustomerResponse> updateCustomer(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID customerId,
            @Valid @RequestBody UpdateCustomerRequest request) {

        String tenantId = jwt.getClaimAsString("tenant_id");
        log.info("Updating customer {} for tenant {}", customerId, tenantId);

        Customer customer = customerService.updateCustomer(
            tenantId,
            customerId,
            request.name(),
            request.email(),
            request.phone(),
            request.address()
        );

        return ResponseEntity.ok(toResponse(customer));
    }

    /**
     * Deletes a customer.
     */
    @DeleteMapping("/{customerId}")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    public ResponseEntity<Void> deleteCustomer(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID customerId) {

        String tenantId = jwt.getClaimAsString("tenant_id");
        log.info("Deleting customer {} for tenant {}", customerId, tenantId);

        customerService.deleteCustomer(tenantId, customerId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Gets customer count for the tenant.
     */
    @GetMapping("/count")
    @PreAuthorize("hasAnyRole('TENANT_READER', 'TENANT_ADMIN')")
    public ResponseEntity<Map<String, Long>> getCustomerCount(@AuthenticationPrincipal Jwt jwt) {
        String tenantId = jwt.getClaimAsString("tenant_id");
        long count = customerService.countCustomers(tenantId);
        return ResponseEntity.ok(Map.of("count", count));
    }

    // Request/Response DTOs

    public record CreateCustomerRequest(
        @NotBlank String name,
        @Email @NotBlank String email,
        String phone,
        String address
    ) {}

    public record UpdateCustomerRequest(
        @NotBlank String name,
        @Email @NotBlank String email,
        String phone,
        String address
    ) {}

    public record CustomerResponse(
        UUID id,
        String tenantId,
        String name,
        String email,
        String phone,
        String address,
        String createdAt,
        String updatedAt
    ) {}

    private CustomerResponse toResponse(Customer customer) {
        return new CustomerResponse(
            customer.getId(),
            customer.getTenantId(),
            customer.getName(),
            customer.getEmail(),
            customer.getPhone(),
            customer.getAddress(),
            customer.getCreatedAt().toString(),
            customer.getUpdatedAt() != null ? customer.getUpdatedAt().toString() : null
        );
    }
}