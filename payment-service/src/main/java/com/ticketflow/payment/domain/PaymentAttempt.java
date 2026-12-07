package com.ticketflow.payment.domain;

import java.time.Instant;
import java.util.Objects;

/** One call to the payment provider. failureReason is null when the attempt was approved. */
public record PaymentAttempt(int number, boolean approved, FailureReason failureReason, Instant attemptedAt) {

    public PaymentAttempt {
        Objects.requireNonNull(attemptedAt, "attemptedAt");
        if (number < 1) {
            throw new IllegalArgumentException("Attempt numbers start at 1");
        }
        if (approved == (failureReason != null)) {
            throw new IllegalArgumentException("An attempt is either approved or has a failure reason");
        }
    }
}
