package com.ticketflow.payment.application;

import com.ticketflow.payment.domain.ChargeRequest;
import com.ticketflow.payment.domain.ChargeResult;
import com.ticketflow.payment.domain.FailureReason;
import com.ticketflow.payment.domain.PaymentProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Demo provider (contract section 4): tok_ok approves, tok_declined is declined,
 * tok_flaky fails twice with a provider error and then approves, any other token is unknown.
 */
@Component
@ConditionalOnProperty(name = "payments.provider", havingValue = "stub", matchIfMissing = true)
public class StubPaymentProvider implements PaymentProvider {

    static final int FLAKY_FAILURES = 2;

    @Override
    public ChargeResult charge(ChargeRequest request) {
        String token = request.paymentToken() == null ? "" : request.paymentToken();
        return switch (token) {
            case "tok_ok" -> ChargeResult.approve();
            case "tok_declined" -> ChargeResult.decline(FailureReason.CARD_DECLINED);
            case "tok_flaky" -> request.attemptNumber() <= FLAKY_FAILURES
                    ? ChargeResult.decline(FailureReason.PROVIDER_ERROR) : ChargeResult.approve();
            default -> ChargeResult.decline(FailureReason.UNKNOWN_TOKEN);
        };
    }
}
