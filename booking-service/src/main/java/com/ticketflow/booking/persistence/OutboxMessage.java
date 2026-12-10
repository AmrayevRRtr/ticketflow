package com.ticketflow.booking.persistence;

import com.ticketflow.common.event.TicketFlowEvent;
import java.util.UUID;

/** correlationId is null when no request caused the event. */
public record OutboxMessage(UUID id, String topic, TicketFlowEvent event, String correlationId) {
}
