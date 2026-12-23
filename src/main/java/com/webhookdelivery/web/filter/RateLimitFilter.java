package com.webhookdelivery.web.filter;

import com.webhookdelivery.service.RateLimitService;
import com.webhookdelivery.service.RateLimitService.Scope;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-IP rate limiting, before authentication and after CORS, so 429 responses carry CORS headers.
 * The IP is the direct peer, or the X-Forwarded-For client when FORWARD_HEADERS_STRATEGY=native.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitFilter extends OncePerRequestFilter {

    // Written by hand: a filter runs outside the controller exception handler.
    private static final String TOO_MANY_REQUESTS_BODY =
            "{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
                    + "\"detail\":\"Rate limit exceeded, retry after the time given in the Retry-After header\"}";

    private final RateLimitService rateLimitService;

    public RateLimitFilter(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    // Health checks are never limited.
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getServletPath().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String ip = request.getRemoteAddr();
        Scope scope = scopeOf(request);

        // 1. Already blocked for this kind of endpoint.
        long blockedSeconds = rateLimitService.blockedSeconds(scope, ip);
        if (blockedSeconds > 0) {
            reject(response, blockedSeconds);
            return;
        }
        // 2. Too many requests from this IP in the current second.
        if (rateLimitService.ipWallExceeded(ip)) {
            reject(response, 1);
            return;
        }
        // 3. Every tenant registration counts, whether it succeeds or not.
        if (scope == Scope.REGISTER && rateLimitService.hit(scope, ip)) {
            reject(response, rateLimitService.blockedSeconds(scope, ip));
            return;
        }

        chain.doFilter(request, response);

        // Elsewhere only failures count, so this runs after authentication has answered.
        if (scope != Scope.REGISTER && response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            rateLimitService.hit(scope, ip);
        }
    }

    // Picks which block and limit apply to the request.
    private static Scope scopeOf(HttpServletRequest request) {
        String path = request.getServletPath();
        if (path.startsWith("/admin")) {
            return Scope.ADMIN;
        }
        if ("POST".equals(request.getMethod()) && "/tenants".equals(path)) {
            return Scope.REGISTER;
        }
        return Scope.LOGIN;
    }

    // 429 with Retry-After, never less than 1 second.
    private static void reject(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(Math.max(retryAfterSeconds, 1)));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(TOO_MANY_REQUESTS_BODY);
    }
}
