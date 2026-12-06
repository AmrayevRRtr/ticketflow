package com.ticketflow.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record LoginRecord(UUID id, Instant occurredAt, Outcome outcome) {
    public enum Outcome {
        SUCCESS, BAD_CREDENTIALS, ACCOUNT_LOCKED
    }
}
