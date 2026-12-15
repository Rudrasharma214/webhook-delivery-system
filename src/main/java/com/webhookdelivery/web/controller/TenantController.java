package com.webhookdelivery.web.controller;

import com.webhookdelivery.db.dto.request.CreateTenantRequest;
import com.webhookdelivery.db.dto.response.TenantInfoResponse;
import com.webhookdelivery.db.dto.response.TenantResponse;
import com.webhookdelivery.service.TenantService;
import com.webhookdelivery.web.filter.ApiKeyAuthFilter;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Tenant signup (open) and reading the authenticated tenant. */
@RestController
@RequestMapping("/tenants")
public class TenantController {

    private final TenantService tenantService;

    public TenantController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    /** The authenticated tenant (identified by X-Tenant-ID + X-API-Key); the API key is never returned again. */
    @GetMapping
    public TenantInfoResponse me(@RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId) {
        return tenantService
                .get(tenantId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tenant not found"));
    }

    /** Open endpoint; the plain API key appears only in this response. 409 if the code is taken. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TenantResponse create(@Valid @RequestBody CreateTenantRequest request) {
        return tenantService
                .create(request)
                .orElseThrow(() -> new ErrorResponseException(
                        HttpStatus.CONFLICT,
                        ProblemDetail.forStatusAndDetail(
                                HttpStatus.CONFLICT, "Tenant code '" + request.code() + "' is already taken"),
                        null));
    }
}
