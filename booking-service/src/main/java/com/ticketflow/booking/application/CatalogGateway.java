package com.ticketflow.booking.application;

import java.util.List;
import java.util.UUID;

/**
 * What booking-service needs from catalog-service: a price quote for some seats of a show.
 * The application layer depends only on this interface, so the real HTTP client (phase 2)
 * replaces the stub without touching BookingService.
 */
public interface CatalogGateway {

    ShowQuote quote(UUID showId, List<UUID> seatIds);
}
