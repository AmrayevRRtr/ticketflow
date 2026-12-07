package com.ticketflow.identity.persistence;

import com.ticketflow.identity.domain.LoginRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "identity_login_records")
class LoginRecordEntity {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LoginRecord.Outcome outcome;

    protected LoginRecordEntity() {
    }

    LoginRecordEntity(UserEntity user, LoginRecord record) {
        this.user = user;
        id = record.id();
        occurredAt = record.occurredAt();
        outcome = record.outcome();
    }

    LoginRecord toDomain() {
        return new LoginRecord(id, occurredAt, outcome);
    }
}
