package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.request.CreateTenantRequest;
import com.webhookdelivery.db.dto.response.TenantResponse;
import com.webhookdelivery.db.entity.Tenant;
import com.webhookdelivery.db.repository.TenantRepository;
import com.webhookdelivery.util.ApiKeyGenerator;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

@Service
public class TenantService {

    private final TenantRepository tenantRepository;

    public TenantService(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    public TenantResponse create(CreateTenantRequest request) {
        String apiKey = ApiKeyGenerator.newApiKey();
        Tenant tenant = tenantRepository.save(new Tenant(request.name(), ApiKeyGenerator.hash(apiKey)));
        return new TenantResponse(tenant.getId(), tenant.getName(), apiKey, tenant.getCreatedAt());
    }

    public Optional<UUID> authenticate(String apiKey) {
        return tenantRepository.findByApiKeyHash(ApiKeyGenerator.hash(apiKey)).map(Tenant::getId);
    }
}
