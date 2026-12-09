package com.ticketflow.payment.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.PaymentFailed;
import com.ticketflow.common.event.PaymentSucceeded;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.SeatsHoldRejected;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.kafka.EventPublisher;
import com.ticketflow.payment.application.ChargeCommand;
import com.ticketflow.payment.application.PaymentService;
import com.ticketflow.payment.domain.FailureReason;
import com.ticketflow.payment.domain.Money;
import com.ticketflow.payment.domain.Payment;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentEventListenerTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Mock
    private PaymentService payments;
    @Mock
    private EventPublisher publisher;

    private PaymentEventListener listener() {
        return new PaymentEventListener(payments, publisher, new PaymentEventMapperImpl());
    }

    private static SeatsHeld seatsHeld(UUID bookingId, String token) {
        return new SeatsHeld(UUID.randomUUID(), NOW, bookingId, UUID.randomUUID(), UUID.randomUUID(),
                List.of(UUID.randomUUID()), 30_000, "KZT", token);
    }

    private static Payment payment(UUID bookingId, boolean approved) {
        Payment payment = Payment.create(bookingId, UUID.randomUUID(), new Money(30_000, "KZT"), NOW);
        payment.recordAttempt(approved, approved ? null : FailureReason.CARD_DECLINED, NOW);
        return payment;
    }

    private TicketFlowEvent published() {
        ArgumentCaptor<TicketFlowEvent> event = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(publisher).publish(event.capture());
        return event.getValue();
    }

    @Test
    void seatsHeldIsChargedAndPublishesPaymentSucceeded() throws Exception {
        UUID bookingId = UUID.randomUUID();
        Payment payment = payment(bookingId, true);
        when(payments.charge(any(), any())).thenReturn(payment);
        when(publisher.publish(any())).thenReturn(CompletableFuture.completedFuture(null));

        listener().onInventoryEvent(seatsHeld(bookingId, "tok_ok"));

        ArgumentCaptor<ChargeCommand> command = ArgumentCaptor.forClass(ChargeCommand.class);
        verify(payments).charge(any(), command.capture());
        assertThat(command.getValue().amount()).isEqualTo(new Money(30_000, "KZT"));
        assertThat(command.getValue().paymentToken()).isEqualTo("tok_ok");
        assertThat(published()).isInstanceOfSatisfying(PaymentSucceeded.class, event -> {
            assertThat(event.bookingId()).isEqualTo(bookingId);
            assertThat(event.paymentId()).isEqualTo(payment.getId());
            assertThat(event.totalMinor()).isEqualTo(30_000);
        });
    }

    @Test
    void declinedChargePublishesPaymentFailedWithTheReason() throws Exception {
        UUID bookingId = UUID.randomUUID();
        when(payments.charge(any(), any())).thenReturn(payment(bookingId, false));
        when(publisher.publish(any())).thenReturn(CompletableFuture.completedFuture(null));

        listener().onInventoryEvent(seatsHeld(bookingId, "tok_declined"));

        assertThat(published()).isInstanceOfSatisfying(PaymentFailed.class,
                event -> assertThat(event.reason()).isEqualTo(PaymentFailed.Reason.CARD_DECLINED));
    }

    @Test
    void theResultEventKeepsItsMessageIdWhenPublishedAgain() {
        Payment payment = payment(UUID.randomUUID(), true);
        var mapper = new PaymentEventMapperImpl();
        assertThat(mapper.toSucceeded(payment).messageId()).isEqualTo(mapper.toSucceeded(payment).messageId());
    }

    @Test
    void seatsHoldRejectedIsIgnored() throws Exception {
        listener().onInventoryEvent(new SeatsHoldRejected(UUID.randomUUID(), NOW, UUID.randomUUID(),
                UUID.randomUUID(), List.of(), SeatsHoldRejected.Reason.SEAT_UNAVAILABLE));

        verifyNoInteractions(payments, publisher);
    }

    @Test
    void bookingCancelledPassesTheRefundDecisionAndOtherBookingEventsAreIgnored() {
        BookingCancelled eligible = cancelled(UUID.randomUUID(), BookingCancelled.Reason.USER_REQUEST, true);
        BookingCancelled late = cancelled(UUID.randomUUID(), BookingCancelled.Reason.USER_REQUEST, false);
        listener().onBookingEvent(eligible);
        listener().onBookingEvent(late);

        verify(payments).refundCancelledBooking(eligible.messageId(), eligible.bookingId(),
                "Booking cancelled: USER_REQUEST", true);
        verify(payments).refundCancelledBooking(late.messageId(), late.bookingId(),
                "Booking cancelled: USER_REQUEST", false);

        listener().onBookingEvent(new BookingConfirmed(UUID.randomUUID(), NOW, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), List.of()));
        verify(payments, never()).charge(any(), any());
    }

    private static BookingCancelled cancelled(UUID bookingId, BookingCancelled.Reason reason, boolean refundEligible) {
        return new BookingCancelled(UUID.randomUUID(), NOW, bookingId, UUID.randomUUID(), UUID.randomUUID(),
                List.of(), reason, refundEligible);
    }
}
