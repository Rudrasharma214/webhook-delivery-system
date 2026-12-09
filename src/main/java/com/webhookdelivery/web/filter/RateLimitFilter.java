package com.webhookdelivery.web.filter;

import com.webhookdelivery.service.RateLimitService;
import com.webhookdelivery.service.RateLimitService.Scope;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Per-IP rate limiting, ahead of authentication and behind CORS (so 429 responses carry CORS headers).
 * Applies the IP wall to every request, blocks IPs that fail authentication too often or spam POST /tenants.
 * The IP is the direct peer address; behind a reverse proxy it would be the proxy's address.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String TOO_MANY_REQUESTS_BODY = "{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
            + "\"detail\":\"Rate limit exceeded, retry after the time given in the Retry-After header\"}";

    private final RateLimitService rateLimitService;

    public RateLimitFilter(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String ip = request.getRemoteAddr();
        Scope scope = scopeOf(request);

        long blockedSeconds = rateLimitService.blockedSeconds(scope, ip);
        if (blockedSeconds > 0) {
            reject(response, blockedSeconds);
            return;
        }
        if (rateLimitService.ipWallExceeded(ip)) {
            reject(response, 1);
            return;
        }
        if (scope == Scope.REGISTER && rateLimitService.hit(scope, ip)) {
            reject(response, rateLimitService.blockedSeconds(scope, ip));
            return;
        }

        chain.doFilter(request, response);

        if (scope != Scope.REGISTER && response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            rateLimitService.hit(scope, ip);
        }
    }

    private static Scope scopeOf(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.startsWith("/admin")) {
            return Scope.ADMIN;
        }
        if ("POST".equals(request.getMethod()) && "/tenants".equals(path)) {
            return Scope.REGISTER;
        }
        return Scope.LOGIN;
    }

    private static void reject(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(Math.max(retryAfterSeconds, 1)));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(TOO_MANY_REQUESTS_BODY);
    }
}
