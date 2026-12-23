package com.webhookdelivery.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.webhookdelivery.service.RateLimitService;
import com.webhookdelivery.service.RateLimitService.Scope;
import com.webhookdelivery.web.filter.RateLimitFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@ExtendWith(MockitoExtension.class)
class RateLimitFilterTest {

    private static final String IP = "10.0.0.1";

    @Mock
    private RateLimitService service;

    private MockHttpServletResponse run(MockHttpServletRequest request, int downstreamStatus) throws Exception {
        request.setRemoteAddr(IP);
        request.setServletPath(request.getRequestURI());
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                ((MockHttpServletResponse) res).setStatus(downstreamStatus);
            }
        };
        new RateLimitFilter(service).doFilter(request, response, chain);
        return response;
    }

    @Test
    void blockedIpGetsTooManyRequestsWithRetryAfter() throws Exception {
        when(service.blockedSeconds(Scope.LOGIN, IP)).thenReturn(3000L);

        MockHttpServletResponse response = run(new MockHttpServletRequest("GET", "/webhooks"), 200);

        assertEquals(429, response.getStatus());
        assertEquals("3000", response.getHeader("Retry-After"));
        verify(service, never()).hit(any(), anyString());
    }

    @Test
    void ipOverTheWallGetsTooManyRequests() throws Exception {
        when(service.ipWallExceeded(IP)).thenReturn(true);

        MockHttpServletResponse response = run(new MockHttpServletRequest("GET", "/webhooks"), 200);

        assertEquals(429, response.getStatus());
        assertEquals("1", response.getHeader("Retry-After"));
    }

    @Test
    void failedAuthenticationIsCountedAgainstTheLoginScope() throws Exception {
        MockHttpServletResponse response = run(new MockHttpServletRequest("GET", "/webhooks"), 401);

        assertEquals(401, response.getStatus());
        verify(service).hit(Scope.LOGIN, IP);
    }

    @Test
    void failedAdminAuthenticationIsCountedAgainstTheAdminScope() throws Exception {
        run(new MockHttpServletRequest("POST", "/admin/tenants/ACME/rotate-key"), 401);

        verify(service).hit(Scope.ADMIN, IP);
    }

    @Test
    void successfulRequestIsNotCountedAsAFailure() throws Exception {
        MockHttpServletResponse response = run(new MockHttpServletRequest("GET", "/webhooks"), 200);

        assertEquals(200, response.getStatus());
        verify(service, never()).hit(any(), anyString());
    }

    @Test
    void tenantRegistrationOverTheLimitIsBlocked() throws Exception {
        when(service.hit(Scope.REGISTER, IP)).thenReturn(true);
        when(service.blockedSeconds(Scope.REGISTER, IP)).thenReturn(0L, 3600L);

        MockHttpServletResponse response = run(new MockHttpServletRequest("POST", "/tenants"), 201);

        assertEquals(429, response.getStatus());
        assertEquals("3600", response.getHeader("Retry-After"));
    }

    @Test
    void actuatorIsNeverLimited() throws Exception {
        MockHttpServletResponse response = run(new MockHttpServletRequest("GET", "/actuator/health"), 200);

        assertEquals(200, response.getStatus());
        assertNull(response.getHeader("Retry-After"));
        verify(service, never()).ipWallExceeded(anyString());
    }
}
