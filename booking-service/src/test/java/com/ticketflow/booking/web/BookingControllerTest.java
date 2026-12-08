package com.ticketflow.booking.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.booking.application.BookingService;
import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingItem;
import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.Money;
import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.ProblemDetailAdvice;
import com.ticketflow.common.security.ServletSecurityAutoConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(value = BookingController.class, properties = {
        "ticketflow.security.jwt.secret=mock-mvc-booking-secret-placeholder-32",
        "ticketflow.security.jwt.issuer=booking-web-test",
        "ticketflow.security.jwt.ttl-minutes=15"
})
@Import({ServletSecurityAutoConfiguration.class, ProblemDetailAdvice.class, BookingWebMapperImpl.class})
class BookingControllerTest {

    private static final String BOOKINGS = "/api/v1/bookings";

    @MockitoBean
    private BookingService bookings;
    private final MockMvc mvc;
    private final UUID userId = UUID.randomUUID();

    @Autowired
    BookingControllerTest(MockMvc mvc) {
        this.mvc = mvc;
    }

    @Test
    void withoutATokenEveryEndpointIs401() throws Exception {
        mvc.perform(get(BOOKINGS)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(post(BOOKINGS).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAnAttendeeCanBookAndOnlyAnAdminSeesStats() throws Exception {
        mvc.perform(post(BOOKINGS).with(as("ORGANISER")).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get(BOOKINGS + "/stats").with(as("ATTENDEE"))).andExpect(status().isForbidden());
        mvc.perform(get(BOOKINGS).with(as("ORGANISER"))).andExpect(status().isForbidden());
    }

    @Test
    void someoneElsesBookingIs403() throws Exception {
        UUID id = UUID.randomUUID();
        when(bookings.get(eq(id), any())).thenThrow(new ForbiddenException("This booking belongs to another user"));

        mvc.perform(get(BOOKINGS + "/" + id).with(as("ATTENDEE")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void createReturns201WithLocation() throws Exception {
        Booking booking = booking();
        when(bookings.create(any(), any())).thenReturn(booking);

        mvc.perform(post(BOOKINGS).with(as("ATTENDEE")).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", BOOKINGS + "/" + booking.getId()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalMinor").value(5000))
                .andExpect(jsonPath("$.seatCount").value(1));
    }

    @Test
    void invalidRequestsAre400WithFieldErrors() throws Exception {
        UUID seat = UUID.randomUUID();
        String sevenSeats = seats(7);
        String duplicate = "[\"%s\",\"%s\"]".formatted(seat, seat);

        postBody(body(UUID.randomUUID(), "[]", "tok_ok"), "seatIds");
        postBody(body(UUID.randomUUID(), sevenSeats, "tok_ok"), "seatIds");
        postBody(body(UUID.randomUUID(), duplicate, "tok_ok"), "seatIdsUnique");
        postBody(body(UUID.randomUUID(), seats(1), " "), "paymentToken");
        postBody("{\"seatIds\":" + seats(1) + ",\"paymentToken\":\"tok_ok\"}", "showId");
        verify(bookings, never()).create(any(), any());
    }

    @Test
    void cancelReturnsRefundEligible() throws Exception {
        Booking booking = booking();
        booking.confirm(Instant.now());
        booking.cancelByUser(Instant.now(), java.time.Duration.ofMinutes(10));
        when(bookings.cancel(eq(booking.getId()), any())).thenReturn(booking);

        mvc.perform(post(BOOKINGS + "/" + booking.getId() + "/cancel").with(as("ATTENDEE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("USER_REQUEST"))
                .andExpect(jsonPath("$.refundEligible").value(true));
    }

    @Test
    void aBusinessConflictIs409() throws Exception {
        when(bookings.cancel(any(), any())).thenThrow(new ConflictException("Only a CONFIRMED booking can be cancelled"));

        mvc.perform(post(BOOKINGS + "/" + UUID.randomUUID() + "/cancel").with(as("ATTENDEE")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void searchRejectsAnEmptyTimeRange() throws Exception {
        mvc.perform(get(BOOKINGS).param("from", "2026-12-08T00:00:00Z").param("to", "2026-12-01T00:00:00Z")
                        .with(as("ATTENDEE")))
                .andExpect(status().isBadRequest());
    }

    private void postBody(String body, String field) throws Exception {
        mvc.perform(post(BOOKINGS).with(as("ATTENDEE")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    private RequestPostProcessor as(String role) {
        return jwt().jwt(token -> token.subject(userId.toString())).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private Booking booking() {
        return new Booking(UUID.randomUUID(), userId, UUID.randomUUID(), Instant.now().plusSeconds(3600),
                List.of(new BookingItem(UUID.randomUUID(), "A1", new Money(5_000, "KZT"))), new Money(5_000, "KZT"),
                BookingStatus.PENDING, null, false, Instant.now(), Instant.now());
    }

    private static String validBody() {
        return body(UUID.randomUUID(), seats(2), "tok_ok");
    }

    private static String body(UUID showId, String seatIds, String token) {
        return "{\"showId\":\"%s\",\"seatIds\":%s,\"paymentToken\":\"%s\"}".formatted(showId, seatIds, token);
    }

    private static String seats(int count) {
        var ids = java.util.stream.IntStream.range(0, count).mapToObj(i -> "\"" + UUID.randomUUID() + "\"").toList();
        return "[" + String.join(",", ids) + "]";
    }
}
