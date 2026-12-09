package com.ticketflow.booking.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of booking-service (prefix booking).
 *
 * @param refundWindowHours a user cancellation is refunded only if the show starts in at least this
 *                          many hours; environment override REFUND_WINDOW_HOURS, default 24
 * @param outbox            how OutboxRelay sends the outbox to Kafka
 */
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

    /**
     * @param relayInterval pause between two relay runs (read by @Scheduled through the same key)
     * @param batchSize     at most this many events per run
     */
    public record Outbox(@DefaultValue("500ms") Duration relayInterval, @DefaultValue("100") int batchSize) {

        public Outbox {
            if (batchSize < 1) {
                throw new IllegalArgumentException("booking.outbox.batch-size must be at least 1");
            }
        }
    }
}
