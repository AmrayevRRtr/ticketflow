package com.ticketflow.payment.application;

import com.ticketflow.payment.domain.ChargeRequest;
import com.ticketflow.payment.domain.ChargeResult;
import com.ticketflow.payment.domain.FailureReason;
import com.ticketflow.payment.domain.PaymentProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Sandbox provider: approves up to payments.sandbox.limit-minor, otherwise INSUFFICIENT_FUNDS. */
@Component
@ConditionalOnProperty(name = "payments.provider", havingValue = "sandbox")
public class SandboxPaymentProvider implements PaymentProvider {

    private final long limitMinor;

    public SandboxPaymentProvider(PaymentProperties properties) {
        this.limitMinor = properties.sandbox().limitMinor();
    }

    @Override
    public ChargeResult charge(ChargeRequest request) {
        return request.amount().amountMinor() <= limitMinor
                ? ChargeResult.approve() : ChargeResult.decline(FailureReason.INSUFFICIENT_FUNDS);
    }
}
