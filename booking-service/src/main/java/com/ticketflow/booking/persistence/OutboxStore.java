package com.ticketflow.booking.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.common.event.EventJson;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.logging.CorrelationId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/**
 * Public entry to outbox_events. add() joins the caller's transaction, so the event row is
 * committed or rolled back together with the booking change.
 */
@Repository
public class OutboxStore {

    private static final ObjectMapper JSON = EventJson.mapper();

    private final OutboxEventRepository outbox;

    OutboxStore(OutboxEventRepository outbox) {
        this.outbox = outbox;
    }

    /**
     * Stores the event as it will appear on Kafka; the row id is the event's messageId. The relay
     * runs on another thread, so the current correlation id is stored with it.
     */
    public void add(TicketFlowEvent event) {
        outbox.save(new OutboxEventEntity(event.messageId(), Topics.of(event), event.bookingId().toString(),
                toJson(event), CorrelationId.current(), event.occurredAt()));
    }

    /** Oldest unpublished events, locked until the caller's transaction ends. */
    public List<OutboxMessage> lockUnpublished(int limit) {
        return outbox.lockUnpublished(limit).stream()
                .map(row -> new OutboxMessage(row.getId(), row.getTopic(), fromJson(row.getPayload()),
                        row.getCorrelationId()))
                .toList();
    }

    public void markPublished(List<UUID> ids, Instant publishedAt) {
        outbox.markPublished(ids, publishedAt);
    }

    private static String toJson(TicketFlowEvent event) {
        try {
            return JSON.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot write " + event, exception);
        }
    }

    private static TicketFlowEvent fromJson(String payload) {
        try {
            return JSON.readValue(payload, TicketFlowEvent.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot read outbox payload " + payload, exception);
        }
    }
}
