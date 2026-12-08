package com.ticketflow.payment.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The payment of one booking and its provider attempts.
 * Rules: the amount is positive, at most 3 attempts, only a provider error is retried,
 * and only a SUCCEEDED payment can be refunded, once.
 */
public class Payment {

    public static final int MAX_ATTEMPTS = 3;

    private final UUID id;
    private final UUID bookingId;
    private final UUID userId;
    private final Money amount;
    private final List<PaymentAttempt> attempts;
    private final Instant createdAt;
    private PaymentStatus status;
    private FailureReason failureReason;
    private String refundReason;
    private Instant updatedAt;

    /** Rebuilds a stored payment. New payments start with {@link #create}. */
    public Payment(UUID id, UUID bookingId, UUID userId, Money amount, PaymentStatus status,
                   List<PaymentAttempt> attempts, FailureReason failureReason, String refundReason,
                   Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.bookingId = Objects.requireNonNull(bookingId, "bookingId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.status = Objects.requireNonNull(status, "status");
        this.attempts = new ArrayList<>(Objects.requireNonNull(attempts, "attempts"));
        this.failureReason = failureReason;
        this.refundReason = refundReason;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        if (!amount.isPositive()) {
            throw new PaymentRuleException("Payment amount must be positive");
        }
    }

    public static Payment create(UUID bookingId, UUID userId, Money amount, Instant now) {
        return new Payment(UUID.randomUUID(), bookingId, userId, amount, PaymentStatus.PENDING,
                List.of(), null, null, now, now);
    }

    /** Stores the provider's answer and moves the payment to SUCCEEDED or FAILED when it is final. */
    public void recordAttempt(boolean approved, FailureReason reason, Instant now) {
        if (status != PaymentStatus.PENDING) {
            throw new PaymentRuleException("Only a pending payment can be charged");
        }
        if (attempts.size() >= MAX_ATTEMPTS) {
            throw new PaymentRuleException("A payment allows at most " + MAX_ATTEMPTS + " attempts");
        }
        attempts.add(new PaymentAttempt(attempts.size() + 1, approved, approved ? null : reason, now));
        updatedAt = now;
        if (approved) {
            status = PaymentStatus.SUCCEEDED;
        } else if (!reason.isRetryable() || attempts.size() == MAX_ATTEMPTS) {
            status = PaymentStatus.FAILED;
            failureReason = reason;
        }
    }

    /** True while the provider should be called again. */
    public boolean needsAnotherAttempt() {
        return status == PaymentStatus.PENDING;
    }

    public void refund(String reason, Instant now) {
        if (status == PaymentStatus.REFUNDED) {
            throw new PaymentRuleException("Payment is already refunded");
        }
        if (status != PaymentStatus.SUCCEEDED) {
            throw new PaymentRuleException("Only a succeeded payment can be refunded");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A refund needs a reason");
        }
        status = PaymentStatus.REFUNDED;
        refundReason = reason.strip();
        updatedAt = now;
    }

    public boolean isOwnedBy(UUID user) {
        return userId.equals(user);
    }

    public UUID getId() {
        return id;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getUserId() {
        return userId;
    }

    public Money getAmount() {
        return amount;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public List<PaymentAttempt> getAttempts() {
        return List.copyOf(attempts);
    }

    public FailureReason getFailureReason() {
        return failureReason;
    }

    public String getRefundReason() {
        return refundReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
