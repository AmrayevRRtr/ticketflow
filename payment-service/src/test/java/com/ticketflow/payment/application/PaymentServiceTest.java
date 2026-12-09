package com.ticketflow.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.security.CurrentUser;
import com.ticketflow.payment.domain.ChargeRequest;
import com.ticketflow.payment.domain.ChargeResult;
import com.ticketflow.payment.domain.FailureReason;
import com.ticketflow.payment.domain.Money;
import com.ticketflow.payment.domain.Payment;
import com.ticketflow.payment.domain.PaymentProvider;
import com.ticketflow.payment.domain.PaymentStatus;
import com.ticketflow.payment.persistence.PaymentStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final UUID OWNER = UUID.randomUUID();

    @Mock
    private PaymentStore store;
    @Mock
    private PaymentProvider provider;
    private SimpleMeterRegistry registry;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        service = new PaymentService(store, provider, new PaymentMetrics(registry), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static ChargeCommand command(String token) {
        return new ChargeCommand(UUID.randomUUID(), OWNER, new Money(10_000, "KZT"), token);
    }

    static CurrentUser user(UUID id, String role) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "HS256").subject(id.toString()).build();
        return CurrentUser.from(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static Payment succeeded() {
        Payment payment = Payment.create(UUID.randomUUID(), OWNER, new Money(10_000, "KZT"), NOW);
        payment.recordAttempt(true, null, NOW);
        return payment;
    }

    private double processed(String result) {
        var counter = registry.find("payments.processed").tag("result", result).counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void approvedChargeIsStoredAndCounted() {
        when(provider.charge(any())).thenReturn(ChargeResult.approve());

        Payment payment = service.charge(command("tok_ok"));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        verify(store).insert(payment);
        assertThat(processed("succeeded")).isEqualTo(1);
    }

    @Test
    void providerErrorsAreRetriedUpToThreeAttempts() {
        when(provider.charge(any()))
                .thenReturn(ChargeResult.decline(FailureReason.PROVIDER_ERROR))
                .thenReturn(ChargeResult.decline(FailureReason.PROVIDER_ERROR))
                .thenReturn(ChargeResult.approve());

        Payment payment = service.charge(command("tok_flaky"));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment.getAttempts()).hasSize(3);
        verify(provider).charge(argThat((ChargeRequest r) -> r.attemptNumber() == 3));
    }

    @Test
    void declinedCardFailsAfterOneAttempt() {
        when(provider.charge(any())).thenReturn(ChargeResult.decline(FailureReason.CARD_DECLINED));

        Payment payment = service.charge(command("tok_declined"));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        verify(provider, times(1)).charge(any());
        assertThat(processed("failed")).isEqualTo(1);
    }

    @Test
    void aBookingIsNeverChargedTwice() {
        Payment existing = succeeded();
        when(store.findByBookingId(existing.getBookingId())).thenReturn(Optional.of(existing));

        Payment result = service.charge(new ChargeCommand(existing.getBookingId(), OWNER, existing.getAmount(), "tok_ok"));

        assertThat(result).isSameAs(existing);
        verify(provider, never()).charge(any());
        verify(store, never()).insert(any());
    }

    @Test
    void ownerAndAdminCanReadOthersCannot() {
        Payment payment = succeeded();
        when(store.findById(payment.getId())).thenReturn(Optional.of(payment));

        assertThat(service.get(payment.getId(), user(OWNER, "ATTENDEE"))).isSameAs(payment);
        assertThat(service.get(payment.getId(), user(UUID.randomUUID(), "ADMIN"))).isSameAs(payment);
        assertThatThrownBy(() -> service.get(payment.getId(), user(UUID.randomUUID(), "ATTENDEE")))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void unknownPaymentIsNotFound() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID(), user(OWNER, "ADMIN")))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void searchIsScopedToTheOwnerUnlessAdmin() {
        var page = PageRequest.of(0, 20);
        when(store.search(any(), any(), any(), any(), any())).thenReturn(Page.empty());

        service.search(user(OWNER, "ATTENDEE"), PaymentStatus.SUCCEEDED, null, null, page);
        verify(store).search(OWNER, PaymentStatus.SUCCEEDED, PaymentService.SEARCH_START, PaymentService.SEARCH_END, page);

        service.search(user(UUID.randomUUID(), "ADMIN"), null, NOW, null, page);
        verify(store).search(isNull(), isNull(), eq(NOW), eq(PaymentService.SEARCH_END), eq(page));
    }

    @Test
    void refundUpdatesTheStoreAndASecondRefundIsAConflict() {
        Payment payment = succeeded();
        when(store.findById(payment.getId())).thenReturn(Optional.of(payment));

        assertThat(service.refund(payment.getId(), "customer request").getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        verify(store).update(payment);
        assertThat(processed("refunded")).isEqualTo(1);

        assertThatThrownBy(() -> service.refund(payment.getId(), "again")).isInstanceOf(ConflictException.class);
    }

    @Test
    void eligibleCancelRefundsASucceededPayment() {
        Payment payment = succeeded();
        when(store.findByBookingId(payment.getBookingId())).thenReturn(Optional.of(payment));

        assertThat(service.refundCancelledBooking(payment.getBookingId(), "Booking cancelled: USER_REQUEST", true))
                .hasValueSatisfying(refunded -> assertThat(refunded.getStatus()).isEqualTo(PaymentStatus.REFUNDED));
        verify(store).update(payment);
        assertThat(processed("refunded")).isEqualTo(1);
    }

    @Test
    void notEligibleCancelKeepsThePaymentSucceeded() {
        Payment payment = succeeded();

        assertThat(service.refundCancelledBooking(payment.getBookingId(), "Booking cancelled: USER_REQUEST", false))
                .isEmpty();

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        verify(store, never()).findByBookingId(any());
        verify(store, never()).update(any());
        assertThat(processed("refunded")).isZero();
    }

    @Test
    void paymentFailedCancelIsIgnored() {
        Payment failed = Payment.create(UUID.randomUUID(), OWNER, new Money(10_000, "KZT"), NOW);
        failed.recordAttempt(false, FailureReason.CARD_DECLINED, NOW);

        assertThat(service.refundCancelledBooking(failed.getBookingId(), "Booking cancelled: PAYMENT_FAILED", false))
                .isEmpty();
        // Even a wrongly flagged event cannot refund a FAILED payment.
        when(store.findByBookingId(failed.getBookingId())).thenReturn(Optional.of(failed));
        assertThat(service.refundCancelledBooking(failed.getBookingId(), "Booking cancelled: PAYMENT_FAILED", true))
                .isEmpty();
        assertThat(service.refundCancelledBooking(UUID.randomUUID(), "Booking cancelled: USER_REQUEST", true)).isEmpty();
        verify(store, never()).update(any());
    }

    @Test
    void aDuplicatedEligibleCancelRefundsOnce() {
        Payment payment = succeeded();
        when(store.findByBookingId(payment.getBookingId())).thenReturn(Optional.of(payment));

        service.refundCancelledBooking(payment.getBookingId(), "Booking cancelled: USER_REQUEST", true);
        assertThat(service.refundCancelledBooking(payment.getBookingId(), "Booking cancelled: USER_REQUEST", true))
                .isEmpty();

        verify(store, times(1)).update(payment);
        assertThat(processed("refunded")).isEqualTo(1);
    }
}
