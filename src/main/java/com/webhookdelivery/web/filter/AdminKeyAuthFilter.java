package com.webhookdelivery.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Protects /admin/** with the platform admin key (X-Admin-Key, set by ADMIN_API_KEY).
 * With no key configured the admin API is disabled and every /admin request is refused.
 */
@Component
public class AdminKeyAuthFilter extends OncePerRequestFilter {

    private static final String ADMIN_KEY_HEADER = "X-Admin-Key";

    private final byte[] adminKey;

    public AdminKeyAuthFilter(@Value("${webhook.admin.api-key}") String adminKey) {
        this.adminKey = adminKey.getBytes(StandardCharsets.UTF_8);
    }

    // Uses the decoded path: the raw URI would let /%61dmin skip this check and still reach the controller.
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getServletPath().startsWith("/admin");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // No configured key means the admin API is off (403).
        if (adminKey.length == 0) {
            reject(
                    response,
                    HttpServletResponse.SC_FORBIDDEN,
                    "Forbidden",
                    "The admin API is not enabled (ADMIN_API_KEY is not set)");
            return;
        }
        String presented = request.getHeader(ADMIN_KEY_HEADER);
        // Constant-time comparison, so response timing does not leak the key.
        if (presented == null || !MessageDigest.isEqual(adminKey, presented.getBytes(StandardCharsets.UTF_8))) {
            reject(
                    response,
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "Unauthorized",
                    "Missing or invalid " + ADMIN_KEY_HEADER + " header");
            return;
        }
        chain.doFilter(request, response);
    }

    /** Only constant text goes into the body, so no escaping is needed. */
    private static void reject(HttpServletResponse response, int status, String title, String detail)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter()
                .write("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status + ",\"detail\":\""
                        + detail + "\"}");
    }
}
