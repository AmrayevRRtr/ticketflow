package com.ticketflow.identity.persistence;

import com.ticketflow.identity.domain.Role;
import com.ticketflow.identity.domain.User;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "identity_users")
class UserEntity {
    @Id
    UUID id;
    @Column(nullable = false, length = 254)
    String email;
    @Column(name = "password_hash", nullable = false, length = 60)
    String passwordHash;
    @Column(name = "display_name", nullable = false, length = 100)
    String displayName;
    @Column(name = "failed_attempts", nullable = false)
    int failedAttempts;
    @Column(name = "locked_until")
    Instant lockedUntil;

    @ElementCollection
    @CollectionTable(name = "identity_user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    Set<Role> roles = new HashSet<>();

    @OneToMany(mappedBy = "user")
    private List<LoginRecordEntity> loginRecords;

    protected UserEntity() {
    }

    UserEntity(User user) {
        id = user.id();
        email = user.email();
        passwordHash = user.passwordHash();
        apply(user);
    }

    void apply(User user) {
        displayName = user.displayName();
        failedAttempts = user.failedAttempts();
        lockedUntil = user.lockedUntil();
        if (!roles.equals(user.roles())) {
            roles.clear();
            roles.addAll(user.roles());
        }
    }

    UUID getId() {
        return id;
    }

    User toDomain() {
        return new User(id, email, passwordHash, displayName, roles, failedAttempts, lockedUntil);
    }
}
