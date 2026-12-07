package com.ticketflow.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record RefreshToken(String hash, UUID userId, Instant expiresAt, Instant revokedAt) {

    public boolean isUsableAt(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    public RefreshToken revoke(Instant now) {
        if (!isUsableAt(now)) {
            throw new IllegalStateException("Refresh token is expired or already revoked");
        }
        return new RefreshToken(hash, userId, expiresAt, now);
    }
}
