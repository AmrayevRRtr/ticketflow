package com.ticketflow.catalog.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.catalog.application.CatalogQuote;
import com.ticketflow.catalog.application.CatalogService;
import com.ticketflow.catalog.domain.Money;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.Show;
import com.ticketflow.catalog.domain.ShowStatus;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.error.ProblemDetailAdvice;
import com.ticketflow.common.security.ServletSecurityAutoConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(value = CatalogController.class, properties = {
        "ticketflow.security.jwt.secret=mock-mvc-catalog-secret-placeholder",
        "ticketflow.security.jwt.issuer=catalog-web-test",
        "ticketflow.security.jwt.ttl-minutes=15"
})
@Import({ServletSecurityAutoConfiguration.class, ProblemDetailAdvice.class, CatalogWebMapperImpl.class})
class CatalogControllerTest {

    private static final String SHOWS = "/api/v1/shows";
    private static final UUID SHOW_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OWNER_ID = UUID.fromString("00000000-0000-0000-0000-00000000b001");
    private static final UUID FIRST_SEAT = UUID.fromString("22222222-2222-2222-2222-222222222201");
    private static final UUID SECOND_SEAT = UUID.fromString("22222222-2222-2222-2222-222222222202");
    private static final Instant STARTS_AT = Instant.parse("2027-02-13T14:00:00Z");
    private static final String TITLE = "Almaty Jazz Night";
    private static final String CITY = "Almaty";
    private static final String SHOW_REQUEST = """
            {"title":"Almaty Jazz Night","city":"Almaty","startsAt":"2027-02-13T14:00:00Z"}
            """;

    @MockitoBean
    private CatalogService catalog;

    private final MockMvc mvc;

    @Autowired
    CatalogControllerTest(MockMvc mvc) {
        this.mvc = mvc;
    }

    @Test
    void missingAndInvalidTokensReturn401() throws Exception {
        mvc.perform(get(SHOWS))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mvc.perform(get(SHOWS).header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verifyNoInteractions(catalog);
    }

    @Test
    void attendeeCannotCreateShows() throws Exception {
        mvc.perform(post(SHOWS).with(as("ATTENDEE"))
                        .contentType(MediaType.APPLICATION_JSON).content(SHOW_REQUEST))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(catalog);
    }

    @Test
    void ownershipDeniedInApplicationReturns403() throws Exception {
        when(catalog.update(any(), any(), any(), any(), any()))
                .thenThrow(new ForbiddenException("This show belongs to another organiser"));

        mvc.perform(put(SHOWS + "/{id}", SHOW_ID).with(as("ORGANISER"))
                        .contentType(MediaType.APPLICATION_JSON).content(SHOW_REQUEST))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void createReturns201AndLocationAndPassesAuthenticatedUser() throws Exception {
        when(catalog.create(any(), any(), any(), any())).thenReturn(show(ShowStatus.DRAFT));

        mvc.perform(post(SHOWS).with(as("ORGANISER"))
                        .contentType(MediaType.APPLICATION_JSON).content(SHOW_REQUEST))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, SHOWS + "/" + SHOW_ID))
                .andExpect(jsonPath("$.id").value(SHOW_ID.toString()))
                .andExpect(jsonPath("$.ownerId").value(OWNER_ID.toString()))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        verify(catalog).create(eq(TITLE), eq(CITY),
                eq(STARTS_AT),
                argThat(actor -> actor.userId().equals(OWNER_ID) && actor.hasRole("ORGANISER")));
    }

    @Test
    void searchAppliesFiltersAndReturnsPageMetadata() throws Exception {
        Instant from = Instant.parse("2027-01-01T00:00:00Z");
        Instant to = Instant.parse("2027-03-01T00:00:00Z");
        var pageable = PageRequest.of(0, 10, Sort.by("startsAt", "id"));
        when(catalog.search("Jazz", CITY, ShowStatus.PUBLISHED, from, to, pageable))
                .thenReturn(new PageImpl<>(List.of(show(ShowStatus.PUBLISHED)), pageable, 1));

        mvc.perform(get(SHOWS).with(as("ATTENDEE"))
                        .param("title", "Jazz").param("city", CITY).param("status", "PUBLISHED")
                        .param("from", from.toString()).param("to", to.toString()).param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(SHOW_ID.toString()))
                .andExpect(jsonPath("$.content[0].seats").doesNotExist())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "kzt")
    void generationNormalizesCurrencyAndReturns201AndLocation(String currency) throws Exception {
        Money price = new Money(40_000, "KZT");
        Seat seat = new Seat(FIRST_SEAT, SHOW_ID, 1, 1, price, SeatStatus.AVAILABLE, null);
        when(catalog.generateSeats(any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(List.of(seat));

        String currencyField = currency == null ? "" : ",\"currency\":\"" + currency + "\"";
        mvc.perform(post(SHOWS + "/{id}/seats", SHOW_ID).with(as("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rows":1,"seatsPerRow":1,"priceMinor":40000%s}
                                """.formatted(currencyField)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, SHOWS + "/" + SHOW_ID + "/seats"))
                .andExpect(jsonPath("$[0].id").value(FIRST_SEAT.toString()))
                .andExpect(jsonPath("$[0].label").value(seat.label()))
                .andExpect(jsonPath("$[0].priceMinor").value(40_000))
                .andExpect(jsonPath("$[0].currency").value("KZT"))
                .andExpect(jsonPath("$[0].bookingId").doesNotExist());

        verify(catalog).generateSeats(eq(SHOW_ID), eq(1),
                eq(1), eq(price),
                argThat(actor -> actor.hasRole("ADMIN")));
    }

    @Test
    void invalidBodyAndPagingReturn400WithFieldErrors() throws Exception {
        mvc.perform(post(SHOWS).with(as("ORGANISER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"","city":"Almaty","startsAt":"2027-02-13T14:00:00Z"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("title"));

        mvc.perform(get(SHOWS).with(as("ATTENDEE")).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));

        verifyNoInteractions(catalog);
    }

    @Test
    void invalidSeatDimensionsPriceAndCurrencyReturn400() throws Exception {
        mvc.perform(post(SHOWS + "/{id}/seats", SHOW_ID).with(as("ORGANISER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rows":51,"seatsPerRow":0,"priceMinor":0,"currency":"ZZZ"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[?(@.field == 'rows')]").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field == 'seatsPerRow')]").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field == 'priceMinor')]").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field == 'currencySupported')]").isNotEmpty());

        verifyNoInteractions(catalog);
    }

    @Test
    void quoteUsesContractFieldNamesAndParsesCommaSeparatedIds() throws Exception {
        var available = new Seat(FIRST_SEAT, SHOW_ID, 1, 1, new Money(40_000, "KZT"), SeatStatus.AVAILABLE, null);
        var held = new Seat(SECOND_SEAT, SHOW_ID, 1, 2, new Money(40_000, "KZT"), SeatStatus.HELD, UUID.randomUUID());
        when(catalog.quote(SHOW_ID, List.of(FIRST_SEAT, SECOND_SEAT)))
                .thenReturn(new CatalogQuote(SHOW_ID, ShowStatus.PUBLISHED, STARTS_AT, "KZT", 80_000,
                        List.of(available, held)));

        mvc.perform(get(SHOWS + "/{id}/quote", SHOW_ID).with(as("ATTENDEE"))
                        .param("seatIds", FIRST_SEAT + "," + SECOND_SEAT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showId").value(SHOW_ID.toString()))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.startsAt").value(STARTS_AT.toString()))
                .andExpect(jsonPath("$.currency").value("KZT"))
                .andExpect(jsonPath("$.totalMinor").value(80_000))
                .andExpect(jsonPath("$.seats.length()").value(2))
                .andExpect(jsonPath("$.seats[0].seatId").value(FIRST_SEAT.toString()))
                .andExpect(jsonPath("$.seats[0].label").value(available.label()))
                .andExpect(jsonPath("$.seats[0].priceMinor").value(40_000))
                .andExpect(jsonPath("$.seats[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.seats[1].status").value("HELD"))
                .andExpect(jsonPath("$.seats[1].bookingId").doesNotExist());
    }

    @Test
    void rejectsEmptyOrMalformedSeatIdsAndReturns404ForUnknownSeat() throws Exception {
        mvc.perform(get(SHOWS + "/{id}/quote", SHOW_ID).with(as("ATTENDEE")).param("seatIds", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get(SHOWS + "/{id}/quote", SHOW_ID).with(as("ATTENDEE"))
                        .param("seatIds", "invalid-uuid"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(catalog);

        when(catalog.quote(SHOW_ID, List.of(FIRST_SEAT))).thenThrow(new NotFoundException("Unknown seat"));
        mvc.perform(get(SHOWS + "/{id}/quote", SHOW_ID).with(as("ATTENDEE"))
                        .param("seatIds", FIRST_SEAT.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void adminCanDeleteAndReceives204() throws Exception {
        mvc.perform(delete(SHOWS + "/{id}", SHOW_ID).with(as("ADMIN"))).andExpect(status().isNoContent());

        verify(catalog).delete(eq(SHOW_ID), argThat(actor -> actor.hasRole("ADMIN")));
    }

    private static RequestPostProcessor as(String role) {
        return jwt().jwt(token -> token.subject(OWNER_ID.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static Show show(ShowStatus status) {
        return new Show(SHOW_ID, OWNER_ID, TITLE, CITY, STARTS_AT, status);
    }
}
