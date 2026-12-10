package com.ticketflow.booking.application;

import java.util.List;
import java.util.UUID;

public record CreateBookingCommand(UUID showId, List<UUID> seatIds, String paymentToken) {
}
