package com.ticketflow.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void keepsTheIncomingIdInMdcRequestAndResponse() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationId.HEADER, "abc-123");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> inMdc = new AtomicReference<>();
        AtomicReference<String> seenByNextFilter = new AtomicReference<>();

        filter.doFilter(request, response, new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                inMdc.set(MDC.get(CorrelationId.MDC_KEY));
                seenByNextFilter.set(((HttpServletRequest) req).getHeader(CorrelationId.HEADER));
            }
        });

        assertThat(inMdc.get()).isEqualTo("abc-123");
        assertThat(seenByNextFilter.get()).isEqualTo("abc-123");
        assertThat(response.getHeader(CorrelationId.HEADER)).isEqualTo("abc-123");
        assertThat(MDC.get(CorrelationId.MDC_KEY)).as("cleared after the request").isNull();
    }

    @Test
    void createsAnIdWhenTheHeaderIsMissing() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenByNextFilter = new AtomicReference<>();

        filter.doFilter(new MockHttpServletRequest(), response, (req, res) -> seenByNextFilter.set(
                ((HttpServletRequest) req).getHeader("x-correlation-id")));

        assertThat(response.getHeader(CorrelationId.HEADER)).isNotBlank().isEqualTo(seenByNextFilter.get());
    }
}
