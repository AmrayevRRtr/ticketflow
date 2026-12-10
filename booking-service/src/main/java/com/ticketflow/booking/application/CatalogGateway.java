package com.ticketflow.booking.application;

import java.util.List;
import java.util.UUID;

/** BookingService depends only on this interface, so the HTTP client and the test stub are interchangeable. */
public interface CatalogGateway {

    ShowQuote quote(UUID showId, List<UUID> seatIds);
}
