package com.ticketflow.payment.domain;

public record ChargeResult(boolean approved, FailureReason failureReason) {

    public static ChargeResult approve() {
        return new ChargeResult(true, null);
    }

    public static ChargeResult decline(FailureReason reason) {
        return new ChargeResult(false, reason);
    }
}
