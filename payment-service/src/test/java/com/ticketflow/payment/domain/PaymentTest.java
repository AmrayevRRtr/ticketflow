package com.ticketflow.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private static Payment newPayment() {
        return Payment.create(UUID.randomUUID(), UUID.randomUUID(), new Money(50_000, "KZT"), NOW);
    }

    @Test
    void startsPendingWithoutAttempts() {
        Payment payment = newPayment();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getAttempts()).isEmpty();
        assertThat(payment.needsAnotherAttempt()).isTrue();
    }

    @Test
    void amountMustBePositive() {
        assertThatThrownBy(() -> Payment.create(UUID.randomUUID(), UUID.randomUUID(), new Money(0, "KZT"), NOW))
                .isInstanceOf(PaymentRuleException.class);
    }

    @Test
    void approvedAttemptSucceeds() {
        Payment payment = newPayment();
        payment.recordAttempt(true, null, NOW);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment.getAttempts()).singleElement().satisfies(attempt -> {
            assertThat(attempt.number()).isEqualTo(1);
            assertThat(attempt.approved()).isTrue();
        });
        assertThat(payment.needsAnotherAttempt()).isFalse();
    }

    @Test
    void cardDeclinedFailsAtOnceWithoutRetry() {
        Payment payment = newPayment();
        payment.recordAttempt(false, FailureReason.CARD_DECLINED, NOW);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo(FailureReason.CARD_DECLINED);
        assertThat(payment.getAttempts()).hasSize(1);
    }

    @Test
    void providerErrorIsRetriedAndCanSucceedOnTheThirdAttempt() {
        Payment payment = newPayment();
        payment.recordAttempt(false, FailureReason.PROVIDER_ERROR, NOW);
        payment.recordAttempt(false, FailureReason.PROVIDER_ERROR, NOW);
        assertThat(payment.needsAnotherAttempt()).isTrue();

        payment.recordAttempt(true, null, NOW);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment.getAttempts()).extracting(PaymentAttempt::number).containsExactly(1, 2, 3);
    }

    @Test
    void atMostThreeAttempts() {
        Payment payment = newPayment();
        for (int i = 0; i < Payment.MAX_ATTEMPTS; i++) {
            payment.recordAttempt(false, FailureReason.PROVIDER_ERROR, NOW);
        }

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo(FailureReason.PROVIDER_ERROR);
        assertThatThrownBy(() -> payment.recordAttempt(true, null, NOW)).isInstanceOf(PaymentRuleException.class);
        assertThat(payment.getAttempts()).hasSize(3);
    }

    @Test
    void refundOnlySucceededPayments() {
        Payment failed = newPayment();
        failed.recordAttempt(false, FailureReason.CARD_DECLINED, NOW);
        assertThatThrownBy(() -> failed.refund("customer request", NOW)).isInstanceOf(PaymentRuleException.class);

        Payment pending = newPayment();
        assertThatThrownBy(() -> pending.refund("customer request", NOW)).isInstanceOf(PaymentRuleException.class);
    }

    @Test
    void refundOnlyOnce() {
        Payment payment = newPayment();
        payment.recordAttempt(true, null, NOW);

        payment.refund(" show cancelled ", NOW.plusSeconds(60));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(payment.getRefundReason()).isEqualTo("show cancelled");
        assertThat(payment.getUpdatedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThatThrownBy(() -> payment.refund("again", NOW))
                .isInstanceOf(PaymentRuleException.class).hasMessageContaining("already refunded");
    }

    @Test
    void ownershipIsByUserId() {
        UUID owner = UUID.randomUUID();
        Payment payment = Payment.create(UUID.randomUUID(), owner, new Money(1, "KZT"), NOW);
        assertThat(payment.isOwnedBy(owner)).isTrue();
        assertThat(payment.isOwnedBy(UUID.randomUUID())).isFalse();
    }
}
