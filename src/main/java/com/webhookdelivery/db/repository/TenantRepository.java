package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.Tenant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Database access for tenants. */
public interface TenantRepository extends JpaRepository<Tenant, UUID> {

    // Used to authenticate requests and to find the tenant for key rotation.
    Optional<Tenant> findByCode(String code);
}
