package com.ticketflow.identity.persistence;

import com.ticketflow.identity.domain.RefreshToken;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "identity_refresh_tokens")
class RefreshTokenEntity {
    @Id
    @Column(name = "token_hash", length = 64)
    private String hash;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected RefreshTokenEntity() {
    }

    RefreshTokenEntity(UserEntity user, RefreshToken token) {
        this.user = user;
        hash = token.hash();
        expiresAt = token.expiresAt();
    }

    void apply(RefreshToken token) {
        revokedAt = token.revokedAt();
    }

    RefreshToken toDomain() {
        return new RefreshToken(hash, user.getId(), expiresAt, revokedAt);
    }
}
