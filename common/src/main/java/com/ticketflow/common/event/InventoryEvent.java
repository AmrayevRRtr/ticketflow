package com.ticketflow.common.event;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** Events on topic inventory.events, published by catalog-service. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "eventType")
@JsonSubTypes({
        @JsonSubTypes.Type(value = SeatsHeld.class, name = "SeatsHeld"),
        @JsonSubTypes.Type(value = SeatsHoldRejected.class, name = "SeatsHoldRejected")
})
public sealed interface InventoryEvent extends TicketFlowEvent permits SeatsHeld, SeatsHoldRejected {
}
