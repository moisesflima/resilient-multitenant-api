package com.example.customerapi.adapters.out.persistence;

import com.example.customerapi.domain.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository for customers with tenant scoping.
 */
@Repository
public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByTenantIdAndEmail(String tenantId, String email);

    List<Customer> findByTenantId(String tenantId);

    @Query("SELECT c FROM Customer c WHERE c.tenantId = :tenantId ORDER BY c.createdAt DESC")
    List<Customer> findByTenantIdOrderByCreatedAtDesc(@Param("tenantId") String tenantId);

    boolean existsByTenantIdAndEmail(String tenantId, String email);

    long countByTenantId(String tenantId);
}