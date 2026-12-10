package com.ticketflow.booking.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** refundWindowHours comes from REFUND_WINDOW_HOURS (contract v1.5). */
@ConfigurationProperties("booking")
public record BookingProperties(@DefaultValue("24") int refundWindowHours, @DefaultValue Outbox outbox) {

    public BookingProperties {
        if (refundWindowHours < 0) {
            throw new IllegalArgumentException("booking.refund-window-hours cannot be negative");
        }
    }

    public Duration refundWindow() {
        return Duration.ofHours(refundWindowHours);
    }

    /** relayInterval is also read by @Scheduled through the same key. */
    public record Outbox(@DefaultValue("500ms") Duration relayInterval, @DefaultValue("100") int batchSize) {

        public Outbox {
            if (batchSize < 1) {
                throw new IllegalArgumentException("booking.outbox.batch-size must be at least 1");
            }
        }
    }
}
