package com.example.customerapi.application;

import com.example.customerapi.adapters.out.persistence.CustomerRepository;
import com.example.customerapi.domain.Customer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Application service for customer management.
 * All operations are scoped to the authenticated tenant.
 */
@Service
@Transactional
public class CustomerService {

    private static final Logger log = LoggerFactory.getLogger(CustomerService.class);

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    /**
     * Creates a new customer for the tenant.
     */
    public Customer createCustomer(String tenantId, String name, String email, String phone, String address) {
        if (customerRepository.existsByTenantIdAndEmail(tenantId, email)) {
            throw new IllegalArgumentException("Customer with email already exists for tenant: " + email);
        }

        Customer customer = new Customer(tenantId, name, email);
        customer.setPhone(phone);
        customer.setAddress(address);

        Customer saved = customerRepository.save(customer);
        log.info("Created customer {} for tenant {}", saved.getId(), tenantId);
        return saved;
    }

    /**
     * Gets a customer by ID, ensuring tenant isolation.
     */
    @Transactional(readOnly = true)
    public Customer getCustomer(String tenantId, UUID customerId) {
        return customerRepository.findById(customerId)
            .filter(c -> c.getTenantId().equals(tenantId))
            .orElseThrow(() -> new NoSuchElementException("Customer not found: " + customerId));
    }

    /**
     * Lists all customers for a tenant.
     */
    @Transactional(readOnly = true)
    public List<Customer> listCustomers(String tenantId) {
        return customerRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    /**
     * Updates a customer.
     */
    public Customer updateCustomer(String tenantId, UUID customerId, String name, String email, String phone, String address) {
        Customer customer = getCustomer(tenantId, customerId);

        if (!customer.getEmail().equals(email) && customerRepository.existsByTenantIdAndEmail(tenantId, email)) {
            throw new IllegalArgumentException("Customer with email already exists for tenant: " + email);
        }

        customer.setName(name);
        customer.setEmail(email);
        customer.setPhone(phone);
        customer.setAddress(address);

        return customerRepository.save(customer);
    }

    /**
     * Deletes a customer.
     */
    public void deleteCustomer(String tenantId, UUID customerId) {
        Customer customer = getCustomer(tenantId, customerId);
        customerRepository.delete(customer);
        log.info("Deleted customer {} for tenant {}", customerId, tenantId);
    }

    /**
     * Gets customer count for a tenant.
     */
    @Transactional(readOnly = true)
    public long countCustomers(String tenantId) {
        return customerRepository.countByTenantId(tenantId);
    }
}