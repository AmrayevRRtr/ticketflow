package com.ticketflow.common.error;

import org.springframework.http.HttpStatus;

public final class DependencyUnavailableException extends TicketFlowException {

    private final int retryAfterSeconds;

    public DependencyUnavailableException(String message, int retryAfterSeconds) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE", message);
        if (retryAfterSeconds < 0) {
            throw new IllegalArgumentException("retryAfterSeconds must be non-negative");
        }
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
