package com.ticketflow.common.logging;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CorrelationIdRestClientInterceptorTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void forwardsTheIdOfTheCurrentThread() {
        RestClient.Builder builder = RestClient.builder().requestInterceptor(new CorrelationIdRestClientInterceptor());
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://catalog/quote"))
                .andExpect(header(CorrelationId.HEADER, "from-mdc"))
                .andRespond(withSuccess());

        MDC.put(CorrelationId.MDC_KEY, "from-mdc");
        builder.build().get().uri("http://catalog/quote").retrieve().toBodilessEntity();

        server.verify();
    }
}
