package com.ticketflow.common.error;

import org.springframework.http.HttpStatus;

public final class ConflictException extends TicketFlowException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, "CONFLICT", message);
    }
}
