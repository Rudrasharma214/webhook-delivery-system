package com.webhookdelivery.web.controller;

import com.webhookdelivery.db.dto.response.TenantResponse;
import com.webhookdelivery.service.TenantService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Platform-admin operations, protected by AdminKeyAuthFilter (X-Admin-Key). */
@RestController
@RequestMapping("/admin/tenants")
public class AdminController {

    private final TenantService tenantService;

    public AdminController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    /** Issues a new API key (returned once) and invalidates the tenant's current one. */
    @PostMapping("/{tenantCode}/rotate-key")
    public TenantResponse rotateKey(@PathVariable String tenantCode) {
        return tenantService
                .rotateKey(tenantCode)
                .orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Tenant '" + tenantCode + "' not found"));
    }
}
