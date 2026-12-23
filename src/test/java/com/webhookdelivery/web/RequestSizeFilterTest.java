package com.webhookdelivery.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.webhookdelivery.web.filter.RequestSizeFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestSizeFilterTest {

    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/events");

    @Test
    void bodyUpToTheLimitIsAccepted() throws Exception {
        request.setContent(new byte[10]);
        assertEquals(200, run());
    }

    @Test
    void largerBodyIsRefused() throws Exception {
        request.setContent(new byte[11]);
        assertEquals(413, run());
    }

    @Test
    void chunkedBodyIsRefusedBecauseItsSizeIsUnknown() throws Exception {
        request.addHeader("Transfer-Encoding", "chunked");
        assertEquals(411, run());
    }

    private int run() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new RequestSizeFilter(10).doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }
}
