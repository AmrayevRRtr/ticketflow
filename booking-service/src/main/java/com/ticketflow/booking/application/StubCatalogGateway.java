package com.ticketflow.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Test double for integration tests that do not run catalog-service (profile stub-catalog, see
 * catalog.StubProfile): every quote is a PUBLISHED show in 30 days with every seat AVAILABLE at
 * 5 000 KZT. Without that profile the real HttpCatalogGateway is used.
 */
@Component
@Profile("stub-catalog")
class StubCatalogGateway implements CatalogGateway {

    static final long SEAT_PRICE_MINOR = 5_000;

    private final Clock clock;

    StubCatalogGateway(Clock clock) {
        this.clock = clock;
    }

    @Override
    public ShowQuote quote(UUID showId, List<UUID> seatIds) {
        var number = new AtomicInteger();
        List<ShowQuote.SeatQuote> seats = seatIds.stream()
                .map(seatId -> new ShowQuote.SeatQuote(seatId, "A" + number.incrementAndGet(), SEAT_PRICE_MINOR,
                        ShowQuote.AVAILABLE))
                .toList();
        return new ShowQuote(showId, ShowQuote.PUBLISHED, clock.instant().plus(Duration.ofDays(30)), "KZT",
                SEAT_PRICE_MINOR * seats.size(), seats);
    }
}
