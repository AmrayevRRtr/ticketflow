package com.ticketflow.booking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingItem;
import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.Money;
import com.ticketflow.booking.domain.StatusCount;
import com.ticketflow.booking.persistence.BookingStore;
import com.ticketflow.booking.persistence.OutboxStore;
import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.kafka.IdempotentHandler;
import com.ticketflow.common.security.CurrentUser;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class BookingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");
    private static final BookingProperties.Outbox OUTBOX = new BookingProperties.Outbox(Duration.ofMillis(500), 100);
    private static final Instant SHOW_STARTS = NOW.plus(Duration.ofDays(5));

    private final BookingStore store = mock(BookingStore.class);
    private final CatalogGateway catalog = mock(CatalogGateway.class);
    private final OutboxStore outbox = mock(OutboxStore.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    /** Behaves like a first delivery: runs the handler. The duplicate case is tested on its own. */
    private final IdempotentHandler idempotency = firstDelivery();
    private final BookingService service = new BookingService(store, catalog, outbox,
            Clock.fixed(NOW, ZoneOffset.UTC), new BookingProperties(24, OUTBOX), idempotency, meters);

    private final UUID attendeeId = UUID.randomUUID();
    private final CurrentUser attendee = user(attendeeId, "ATTENDEE");
    private final UUID showId = UUID.randomUUID();
    private final UUID seat1 = UUID.randomUUID();
    private final UUID seat2 = UUID.randomUUID();

    @Test
    void createStoresAPendingBookingRaisesBookingCreatedAndCountsIt() {
        when(catalog.quote(showId, List.of(seat1, seat2))).thenReturn(quote("PUBLISHED", "AVAILABLE"));

        Booking booking = service.create(new CreateBookingCommand(showId, List.of(seat1, seat2), "tok_ok"), attendee);

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(booking.getUserId()).isEqualTo(attendeeId);
        assertThat(booking.getTotal()).isEqualTo(new Money(9_000, "KZT"));
        assertThat(booking.getShowStartsAt()).isEqualTo(SHOW_STARTS);
        verify(store).insert(booking);

        ArgumentCaptor<TicketFlowEvent> event = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(outbox).add(event.capture());
        assertThat(event.getValue()).isInstanceOfSatisfying(BookingCreated.class, created -> {
            assertThat(created.bookingId()).isEqualTo(booking.getId());
            assertThat(created.seatIds()).containsExactly(seat1, seat2);
            assertThat(created.totalMinor()).isEqualTo(9_000);
            assertThat(created.paymentToken()).isEqualTo("tok_ok");
            assertThat(created.occurredAt()).isEqualTo(NOW);
        });
        assertThat(meters.get("bookings.created").counter().count()).isEqualTo(1.0);
    }

    @Test
    void createIsRejectedWith409WhenTheShowIsNotPublished() {
        when(catalog.quote(any(), any())).thenReturn(quote("DRAFT", "AVAILABLE"));

        assertThatThrownBy(() -> service.create(command(), attendee)).isInstanceOf(ConflictException.class);
        verify(store, never()).insert(any());
        verify(outbox, never()).add(any());
    }

    @Test
    void createIsRejectedWith409WhenASeatIsNotAvailable() {
        when(catalog.quote(any(), any())).thenReturn(quote("PUBLISHED", "HELD"));

        assertThatThrownBy(() -> service.create(command(), attendee))
                .isInstanceOf(ConflictException.class).hasMessageContaining("AVAILABLE");
        verify(store, never()).insert(any());
    }

    @Test
    void aBrokenDomainRuleBecomes409() {
        ShowQuote started = new ShowQuote(showId, "PUBLISHED", NOW.minusSeconds(1), "KZT", 9_000,
                quote("PUBLISHED", "AVAILABLE").seats());
        when(catalog.quote(any(), any())).thenReturn(started);

        assertThatThrownBy(() -> service.create(command(), attendee))
                .isInstanceOf(ConflictException.class).hasMessageContaining("started");
    }

    @Test
    void theOwnerAndAnAdminSeeABookingButNobodyElse() {
        Booking booking = stored(BookingStatus.PENDING);

        assertThat(service.get(booking.getId(), attendee)).isSameAs(booking);
        assertThat(service.get(booking.getId(), user(UUID.randomUUID(), "ADMIN"))).isSameAs(booking);
        assertThatThrownBy(() -> service.get(booking.getId(), user(UUID.randomUUID(), "ATTENDEE")))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.items(booking.getId(), user(UUID.randomUUID(), "ATTENDEE")))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void anUnknownBookingIs404() {
        when(store.findById(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(UUID.randomUUID(), attendee)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void cancelLongBeforeTheShowRaisesBookingCancelledWithARefund() {
        Booking booking = stored(BookingStatus.CONFIRMED);

        service.cancel(booking.getId(), attendee);

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(booking.isRefundEligible()).isTrue();
        verify(store).update(booking);
        ArgumentCaptor<TicketFlowEvent> event = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(outbox).add(event.capture());
        assertThat(event.getValue()).isInstanceOfSatisfying(BookingCancelled.class, cancelled -> {
            assertThat(cancelled.reason()).isEqualTo(BookingCancelled.Reason.USER_REQUEST);
            assertThat(cancelled.refundEligible()).isTrue();
        });
    }

    @Test
    void cancelInsideTheConfiguredWindowRaisesBookingCancelledWithoutARefund() {
        // The show starts in 5 days; a 6-day window makes the cancellation non-refundable.
        BookingService strict = new BookingService(store, catalog, outbox, Clock.fixed(NOW, ZoneOffset.UTC),
                new BookingProperties(6 * 24, OUTBOX), idempotency, meters);
        Booking booking = stored(BookingStatus.CONFIRMED);

        assertThat(strict.cancel(booking.getId(), attendee).isRefundEligible()).isFalse();
        ArgumentCaptor<TicketFlowEvent> event = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(outbox).add(event.capture());
        assertThat(event.getValue()).isInstanceOfSatisfying(BookingCancelled.class, cancelled ->
                assertThat(cancelled.refundEligible()).isFalse());
    }

    @Test
    void cancelOfAPendingBookingIs409AndChangesNothing() {
        Booking booking = stored(BookingStatus.PENDING);

        assertThatThrownBy(() -> service.cancel(booking.getId(), attendee)).isInstanceOf(ConflictException.class);
        verify(store, never()).update(any());
        verify(outbox, never()).add(any());
    }

    @Test
    void cancelOfSomeoneElsesBookingIs403() {
        Booking booking = stored(BookingStatus.CONFIRMED);

        assertThatThrownBy(() -> service.cancel(booking.getId(), user(UUID.randomUUID(), "ATTENDEE")))
                .isInstanceOf(ForbiddenException.class);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void paymentSucceededConfirmsAPendingBookingAndRaisesBookingConfirmed() {
        Booking booking = stored(BookingStatus.PENDING);

        service.confirmAfterPayment(UUID.randomUUID(), booking.getId());

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        verify(store).update(booking);
        ArgumentCaptor<TicketFlowEvent> event = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(outbox).add(event.capture());
        assertThat(event.getValue()).isInstanceOfSatisfying(BookingConfirmed.class, confirmed -> {
            assertThat(confirmed.bookingId()).isEqualTo(booking.getId());
            assertThat(confirmed.seatIds()).containsExactly(seat1);
        });
    }

    @Test
    void paymentFailedCancelsAPendingBookingAndRaisesBookingCancelled() {
        Booking booking = stored(BookingStatus.PENDING);

        service.cancelAfterFailedPayment(UUID.randomUUID(), booking.getId());

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        ArgumentCaptor<TicketFlowEvent> event = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(outbox).add(event.capture());
        assertThat(event.getValue()).isInstanceOfSatisfying(BookingCancelled.class, cancelled -> {
            assertThat(cancelled.reason()).isEqualTo(BookingCancelled.Reason.PAYMENT_FAILED);
            assertThat(cancelled.refundEligible()).isFalse();
        });
    }

    @Test
    void seatsHoldRejectedRejectsAPendingBookingWithoutAnEvent() {
        Booking booking = stored(BookingStatus.PENDING);

        service.rejectAfterFailedHold(UUID.randomUUID(), booking.getId());

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.REJECTED);
        verify(store).update(booking);
        verify(outbox, never()).add(any());
    }

    @Test
    void sagaEventsForABookingInATerminalStatusAreIgnored() {
        Booking rejected = stored(BookingStatus.REJECTED);
        Booking cancelled = stored(BookingStatus.CANCELLED);

        service.confirmAfterPayment(UUID.randomUUID(), rejected.getId());
        service.cancelAfterFailedPayment(UUID.randomUUID(), cancelled.getId());
        service.rejectAfterFailedHold(UUID.randomUUID(), cancelled.getId());

        assertThat(rejected.getStatus()).isEqualTo(BookingStatus.REJECTED);
        assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        verify(store, never()).update(any());
        verify(outbox, never()).add(any());
    }

    @Test
    void aRepeatedPaymentSucceededForAConfirmedBookingIsIgnored() {
        Booking confirmed = stored(BookingStatus.CONFIRMED);

        service.confirmAfterPayment(UUID.randomUUID(), confirmed.getId());

        verify(store, never()).update(any());
        verify(outbox, never()).add(any());
    }

    @Test
    void aDuplicatedMessageIsSkippedBeforeTheBookingIsLoaded() {
        UUID messageId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        doReturn(false).when(idempotency).runOnce(eq(messageId), eq(BookingService.CONSUMER), any());

        service.confirmAfterPayment(messageId, bookingId);

        verify(store, never()).findById(any());
        verify(outbox, never()).add(any());
    }

    @Test
    void aSagaEventForAnUnknownBookingFailsSoItEndsInTheDlt() {
        when(store.findById(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirmAfterPayment(UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void anAttendeeSearchesOwnBookingsAndAnAdminSearchesAll() {
        var pageable = PageRequest.of(0, 20);
        when(store.search(any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());

        service.search(attendee, null, null, null, null, pageable);
        verify(store).search(eq(attendeeId), eq(null), eq(null), eq(BookingService.SEARCH_START),
                eq(BookingService.SEARCH_END), eq(pageable));

        service.search(user(UUID.randomUUID(), "ADMIN"), BookingStatus.CONFIRMED, showId, null, null, pageable);
        verify(store).search(eq(null), eq(BookingStatus.CONFIRMED), eq(showId), any(), any(), eq(pageable));
    }

    @Test
    void statsListEveryStatusWithZeroForMissingOnes() {
        when(store.countByStatus()).thenReturn(List.of(new StatusCount(BookingStatus.CONFIRMED, 4)));

        assertThat(service.stats()).containsExactly(
                new StatusCount(BookingStatus.PENDING, 0),
                new StatusCount(BookingStatus.CONFIRMED, 4),
                new StatusCount(BookingStatus.CANCELLED, 0),
                new StatusCount(BookingStatus.REJECTED, 0));
    }

    private CreateBookingCommand command() {
        return new CreateBookingCommand(showId, List.of(seat1, seat2), "tok_ok");
    }

    private ShowQuote quote(String showStatus, String seatStatus) {
        return new ShowQuote(showId, showStatus, SHOW_STARTS, "KZT", 9_000, List.of(
                new ShowQuote.SeatQuote(seat1, "A1", 4_000, seatStatus),
                new ShowQuote.SeatQuote(seat2, "A2", 5_000, seatStatus)));
    }

    /** A booking of the attendee in the given status, returned by the mocked store. */
    private Booking stored(BookingStatus status) {
        Booking booking = new Booking(UUID.randomUUID(), attendeeId, showId, SHOW_STARTS,
                List.of(new BookingItem(seat1, "A1", new Money(4_000, "KZT"))), new Money(4_000, "KZT"),
                status, null, false, NOW, NOW);
        when(store.findById(booking.getId())).thenReturn(Optional.of(booking));
        return booking;
    }

    private static CurrentUser user(UUID id, String role) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "HS256").subject(id.toString()).build();
        return new CurrentUser(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static IdempotentHandler firstDelivery() {
        IdempotentHandler handler = mock(IdempotentHandler.class);
        when(handler.runOnce(any(), any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(2).run();
            return true;
        });
        return handler;
    }
}
