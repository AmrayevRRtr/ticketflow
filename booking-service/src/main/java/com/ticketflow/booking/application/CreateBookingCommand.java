package com.ticketflow.booking.application;

import java.util.List;
import java.util.UUID;

/** Input of BookingService.create, built by the web layer from the validated request. */
public record CreateBookingCommand(UUID showId, List<UUID> seatIds, String paymentToken) {
}
