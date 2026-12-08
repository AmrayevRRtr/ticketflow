package com.ticketflow.booking.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of booking-service (prefix booking).
 *
 * @param refundWindowHours a user cancellation is refunded only if the show starts in at least this
 *                          many hours; environment override REFUND_WINDOW_HOURS, default 24
 */
@ConfigurationProperties("booking")
public record BookingProperties(@DefaultValue("24") int refundWindowHours) {

    public BookingProperties {
        if (refundWindowHours < 0) {
            throw new IllegalArgumentException("booking.refund-window-hours cannot be negative");
        }
    }

    public Duration refundWindow() {
        return Duration.ofHours(refundWindowHours);
    }
}
