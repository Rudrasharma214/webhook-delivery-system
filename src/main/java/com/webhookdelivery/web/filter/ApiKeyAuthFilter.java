package com.webhookdelivery.web.filter;

import com.webhookdelivery.service.TenantService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Authenticates every request by X-Tenant-ID (the tenant code) and X-API-Key, except tenant registration, actuator and /admin (which uses AdminKeyAuthFilter).
 * The authenticated tenant id is exposed to controllers as a request attribute.
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    // Request attribute the controllers read the authenticated tenant id from.
    public static final String TENANT_ID_ATTRIBUTE = "authenticatedTenantId";
    private static final String API_KEY_HEADER = "X-API-Key";
    private static final String TENANT_CODE_HEADER = "X-Tenant-ID";

    // One message for every failure, so it does not reveal whether a tenant code exists.
    private static final String UNAUTHORIZED_BODY = "{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,"
            + "\"detail\":\"Missing or invalid X-Tenant-ID / X-API-Key header\"}";

    private final TenantService tenantService;

    public ApiKeyAuthFilter(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    // No tenant key check for: signup (no key yet), health checks, and /admin (checked by its own filter).
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean isTenantRegistration = "POST".equals(request.getMethod()) && "/tenants".equals(path);
        return isTenantRegistration || path.startsWith("/actuator") || path.startsWith("/admin");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Both headers are required; the database is queried only when both are present.
        String tenantCode = request.getHeader(TENANT_CODE_HEADER);
        String apiKey = request.getHeader(API_KEY_HEADER);
        Optional<UUID> tenantId = tenantCode == null || apiKey == null
                ? Optional.empty()
                : tenantService.authenticate(tenantCode, apiKey);
        if (tenantId.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write(UNAUTHORIZED_BODY);
            return;
        }
        // Controllers take the tenant from here, never from the URL or body.
        request.setAttribute(TENANT_ID_ATTRIBUTE, tenantId.get());
        chain.doFilter(request, response);
    }
}
