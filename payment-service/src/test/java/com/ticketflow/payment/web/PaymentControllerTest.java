package com.ticketflow.payment.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.ProblemDetailAdvice;
import com.ticketflow.common.security.ServletSecurityAutoConfiguration;
import com.ticketflow.payment.application.PaymentService;
import com.ticketflow.payment.domain.Money;
import com.ticketflow.payment.domain.Payment;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(value = PaymentController.class, properties = {
        "ticketflow.security.jwt.secret=web-test-secret-with-at-least-32-chars",
        "ticketflow.security.jwt.issuer=payment-web-test",
        "ticketflow.security.jwt.ttl-minutes=15"
})
@Import({ServletSecurityAutoConfiguration.class, ProblemDetailAdvice.class, PaymentWebMapperImpl.class})
class PaymentControllerTest {

    private static final UUID OWNER = UUID.randomUUID();

    @MockitoBean
    private PaymentService payments;
    private final MockMvc mvc;

    @Autowired
    PaymentControllerTest(MockMvc mvc) {
        this.mvc = mvc;
    }

    private static RequestPostProcessor as(UUID userId, String role) {
        return jwt().jwt(token -> token.subject(userId.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static Payment payment() {
        Payment payment = Payment.create(UUID.randomUUID(), OWNER, new Money(25_000, "KZT"), Instant.now());
        payment.recordAttempt(true, null, Instant.now());
        return payment;
    }

    @Test
    void withoutATokenEveryEndpointIs401() throws Exception {
        mvc.perform(get("/api/v1/payments"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/payments/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void refundAndStatsAreAdminOnly() throws Exception {
        mvc.perform(post("/api/v1/payments/" + UUID.randomUUID() + "/refund").with(as(OWNER, "ATTENDEE"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"please\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/payments/stats").with(as(OWNER, "ATTENDEE")))
                .andExpect(status().isForbidden());
    }

    @Test
    void someoneElsesPaymentIs403() throws Exception {
        UUID id = UUID.randomUUID();
        when(payments.get(eq(id), any())).thenThrow(new ForbiddenException("This payment belongs to another user"));

        mvc.perform(get("/api/v1/payments/" + id).with(as(UUID.randomUUID(), "ATTENDEE")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void ownerGetsThePayment() throws Exception {
        Payment payment = payment();
        when(payments.get(eq(payment.getId()), any())).thenReturn(payment);

        mvc.perform(get("/api/v1/payments/" + payment.getId()).with(as(OWNER, "ATTENDEE"))
                        .header("X-Correlation-Id", "web-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amountMinor").value(25_000))
                .andExpect(jsonPath("$.attemptCount").value(1));
    }

    @Test
    void refundOfANonSucceededPaymentIs409ProblemDetail() throws Exception {
        UUID id = UUID.randomUUID();
        when(payments.refund(eq(id), any())).thenThrow(new ConflictException("Only a succeeded payment can be refunded"));

        mvc.perform(post("/api/v1/payments/" + id + "/refund").with(as(OWNER, "ADMIN"))
                        .header("X-Correlation-Id", "refund-409")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"duplicate\"}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PROBLEM_JSON_VALUE))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.correlationId").value("refund-409"));
    }

    @Test
    void refundNeedsAReason() throws Exception {
        mvc.perform(post("/api/v1/payments/" + UUID.randomUUID() + "/refund").with(as(OWNER, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }

    @Test
    void searchRejectsAnInvertedTimeRange() throws Exception {
        mvc.perform(get("/api/v1/payments?from=2026-12-02T00:00:00Z&to=2026-12-01T00:00:00Z").with(as(OWNER, "ADMIN")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adminSeesStats() throws Exception {
        when(payments.stats()).thenReturn(List.of());
        mvc.perform(get("/api/v1/payments/stats").with(as(OWNER, "ADMIN"))).andExpect(status().isOk());
    }
}
