package com.ticketflow.booking.persistence;

import com.ticketflow.common.event.TicketFlowEvent;
import java.util.UUID;

/** An outbox row as OutboxRelay needs it: where to send which event, and the request's correlation id (or null). */
public record OutboxMessage(UUID id, String topic, TicketFlowEvent event, String correlationId) {
}
