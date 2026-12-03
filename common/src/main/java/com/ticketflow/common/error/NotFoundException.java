package com.ticketflow.common.error;

import org.springframework.http.HttpStatus;

public final class NotFoundException extends TicketFlowException {

    public NotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }
}
