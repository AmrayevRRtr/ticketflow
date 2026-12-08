package com.ticketflow.payment.domain;

/** The provider's answer: approved, or declined with a reason. */
public record ChargeResult(boolean approved, FailureReason failureReason) {

    public static ChargeResult approve() {
        return new ChargeResult(true, null);
    }

    public static ChargeResult decline(FailureReason reason) {
        return new ChargeResult(false, reason);
    }
}
