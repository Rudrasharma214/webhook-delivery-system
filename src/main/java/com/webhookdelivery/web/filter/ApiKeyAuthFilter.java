package com.webhookdelivery.web.filter;

import com.webhookdelivery.service.TenantService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Authenticates every request by X-API-Key, except tenant registration and actuator.
 * The authenticated tenant id is exposed to controllers as a request attribute.
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String TENANT_ID_ATTRIBUTE = "authenticatedTenantId";
    private static final String API_KEY_HEADER = "X-API-Key";

    private final TenantService tenantService;

    public ApiKeyAuthFilter(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean isTenantRegistration = "POST".equals(request.getMethod()) && "/tenants".equals(path);
        return isTenantRegistration || path.startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String apiKey = request.getHeader(API_KEY_HEADER);
        Optional<UUID> tenantId = apiKey == null ? Optional.empty() : tenantService.authenticate(apiKey);
        if (tenantId.isEmpty()) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid " + API_KEY_HEADER);
            return;
        }
        request.setAttribute(TENANT_ID_ATTRIBUTE, tenantId.get());
        chain.doFilter(request, response);
    }
}
