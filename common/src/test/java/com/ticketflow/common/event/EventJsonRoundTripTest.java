package com.ticketflow.common.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidTypeIdException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

class EventJsonRoundTripTest {

    private static final ObjectMapper JSON = EventJson.mapper();
    private static final Instant AT = Instant.parse("2026-12-07T10:15:30Z");
    private static final UUID BOOKING = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID SHOW = UUID.randomUUID();
    private static final UUID PAYMENT = UUID.randomUUID();
    private static final List<UUID> SEATS = List.of(UUID.randomUUID(), UUID.randomUUID());

    static Stream<TicketFlowEvent> allEvents() {
        return Stream.of(
                new BookingCreated(UUID.randomUUID(), AT, BOOKING, USER, SHOW, SEATS, 12_000, "KZT", "tok_ok"),
                new BookingConfirmed(UUID.randomUUID(), AT, BOOKING, USER, SHOW, SEATS),
                new BookingCancelled(UUID.randomUUID(), AT, BOOKING, USER, SHOW, SEATS,
                        BookingCancelled.Reason.USER_REQUEST, true),
                new SeatsHeld(UUID.randomUUID(), AT, BOOKING, USER, SHOW, SEATS, 12_000, "KZT", "tok_ok"),
                new SeatsHoldRejected(UUID.randomUUID(), AT, BOOKING, SHOW, SEATS,
                        SeatsHoldRejected.Reason.SEAT_UNAVAILABLE),
                new PaymentSucceeded(UUID.randomUUID(), AT, BOOKING, PAYMENT, 12_000, "KZT"),
                new PaymentFailed(UUID.randomUUID(), AT, BOOKING, PAYMENT, PaymentFailed.Reason.CARD_DECLINED));
    }

    @ParameterizedTest
    @MethodSource("allEvents")
    void everyEventSurvivesAJsonRoundTrip(TicketFlowEvent event) throws Exception {
        String json = JSON.writeValueAsString(event);

        assertThat(JSON.readValue(json, TicketFlowEvent.class)).isEqualTo(event);
    }

    @ParameterizedTest
    @MethodSource("allEvents")
    void jsonCarriesTheEventTypeAndIsoTime(TicketFlowEvent event) throws Exception {
        JsonNode json = JSON.readTree(JSON.writeValueAsString(event));

        assertThat(json.get("eventType").asText()).isEqualTo(event.getClass().getSimpleName());
        assertThat(json.get("occurredAt").asText()).isEqualTo("2026-12-07T10:15:30Z");
        assertThat(json.get("bookingId").asText()).isEqualTo(BOOKING.toString());
    }

    @Test
    void aTopicInterfaceReadsItsOwnEvents() throws Exception {
        String json = JSON.writeValueAsString(
                new PaymentFailed(UUID.randomUUID(), AT, BOOKING, PAYMENT, PaymentFailed.Reason.UNKNOWN_TOKEN));

        assertThat(JSON.readValue(json, PaymentEvent.class)).isInstanceOf(PaymentFailed.class);
    }

    @Test
    void unknownFieldsAreIgnoredSoProducersCanAddFields() throws Exception {
        String json = """
                {"eventType":"BookingConfirmed","messageId":"%s","occurredAt":"2026-12-07T10:15:30Z",
                 "bookingId":"%s","userId":"%s","showId":"%s","seatIds":[],"newField":"x"}
                """.formatted(UUID.randomUUID(), BOOKING, USER, SHOW);

        assertThat(JSON.readValue(json, TicketFlowEvent.class)).isInstanceOf(BookingConfirmed.class);
    }

    @Test
    void anUnknownEventTypeIsRejected() {
        String json = """
                {"eventType":"Nonsense","messageId":"%s","occurredAt":"2026-12-07T10:15:30Z","bookingId":"%s"}
                """.formatted(UUID.randomUUID(), BOOKING);

        assertThatThrownBy(() -> JSON.readValue(json, TicketFlowEvent.class))
                .isInstanceOf(InvalidTypeIdException.class);
    }

    @Test
    void topicsAreChosenByEventFamily() {
        List<String> topics = allEvents().map(Topics::of).toList();

        assertThat(topics).containsExactly(
                Topics.BOOKING_EVENTS, Topics.BOOKING_EVENTS, Topics.BOOKING_EVENTS,
                Topics.INVENTORY_EVENTS, Topics.INVENTORY_EVENTS,
                Topics.PAYMENT_EVENTS, Topics.PAYMENT_EVENTS);
        assertThat(Topics.deadLetterOf(Topics.PAYMENT_EVENTS)).isEqualTo("payment.events.DLT");
    }
}
