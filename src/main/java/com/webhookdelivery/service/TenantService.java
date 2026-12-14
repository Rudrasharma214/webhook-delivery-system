package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.request.CreateTenantRequest;
import com.webhookdelivery.db.dto.response.TenantInfoResponse;
import com.webhookdelivery.db.dto.response.TenantResponse;
import com.webhookdelivery.db.entity.Tenant;
import com.webhookdelivery.db.repository.TenantRepository;
import com.webhookdelivery.util.ApiKeyGenerator;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class TenantService {

    private final TenantRepository tenantRepository;

    public TenantService(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    /** Empty if the code is already taken (enforced by the unique constraint, so it is safe under concurrency). */
    public Optional<TenantResponse> create(CreateTenantRequest request) {
        String apiKey = ApiKeyGenerator.newApiKey();
        try {
            Tenant tenant =
                    tenantRepository.save(new Tenant(request.name(), request.code(), ApiKeyGenerator.hash(apiKey)));
            return Optional.of(new TenantResponse(
                    tenant.getId(), tenant.getName(), tenant.getCode(), apiKey, tenant.getCreatedAt()));
        } catch (DataIntegrityViolationException e) {
            return Optional.empty();
        }
    }

    public Optional<TenantInfoResponse> get(UUID tenantId) {
        return tenantRepository
                .findById(tenantId)
                .map(tenant -> new TenantInfoResponse(
                        tenant.getId(), tenant.getName(), tenant.getCode(), tenant.getCreatedAt()));
    }

    /** Replaces the tenant's API key; the old key stops working immediately. Empty if no tenant has this code. */
    public Optional<TenantResponse> rotateKey(String tenantCode) {
        return tenantRepository.findByCode(tenantCode).map(tenant -> {
            String apiKey = ApiKeyGenerator.newApiKey();
            tenant.rotateApiKey(ApiKeyGenerator.hash(apiKey));
            Tenant saved = tenantRepository.save(tenant);
            return new TenantResponse(saved.getId(), saved.getName(), saved.getCode(), apiKey, saved.getCreatedAt());
        });
    }

    /** The tenant id if the API key belongs to the tenant with this code; unknown code and wrong key look the same. */
    public Optional<UUID> authenticate(String tenantCode, String apiKey) {
        return tenantRepository
                .findByCode(tenantCode)
                .filter(tenant -> ApiKeyGenerator.matches(apiKey, tenant.getApiKeyHash()))
                .map(Tenant::getId);
    }
}
