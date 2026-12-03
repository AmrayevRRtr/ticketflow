package com.ticketflow.common.error;

import org.springframework.http.HttpStatus;

public final class ForbiddenException extends TicketFlowException {

    public ForbiddenException(String message) {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }
}
