package com.ticketflow.booking.domain;

/** Number of bookings in one status (GET /bookings/stats). */
public record StatusCount(BookingStatus status, long count) {
}
