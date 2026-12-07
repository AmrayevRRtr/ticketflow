package com.ticketflow.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record User(UUID id, String email, String passwordHash, String displayName, Set<Role> roles,
                   int failedAttempts, Instant lockedUntil) {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LOCK_TIME = Duration.ofMinutes(15);

    public User {
        roles = Set.copyOf(roles);
    }

    public static User register(UUID id, String email, String passwordHash, String displayName) {
        return new User(id, email, passwordHash, displayName, Set.of(Role.ATTENDEE), 0, null);
    }

    public boolean isLockedAt(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    public User failedLogin(Instant now) {
        if (isLockedAt(now)) {
            return this;
        }
        int attempts = lockedUntil == null ? failedAttempts + 1 : 1;
        Instant until = attempts >= MAX_ATTEMPTS ? now.plus(LOCK_TIME) : null;
        return new User(id, email, passwordHash, displayName, roles, attempts, until);
    }

    public User successfulLogin() {
        return new User(id, email, passwordHash, displayName, roles, 0, null);
    }

    public User rename(String name) {
        return new User(id, email, passwordHash, name, roles, failedAttempts, lockedUntil);
    }

    public User changeRoles(Set<Role> newRoles, long adminCount) {
        if (roles.contains(Role.ADMIN) && !newRoles.contains(Role.ADMIN) && adminCount <= 1) {
            throw new LastAdminException();
        }
        return new User(id, email, passwordHash, displayName, newRoles, failedAttempts, lockedUntil);
    }

    public static final class LastAdminException extends RuntimeException {
        public LastAdminException() {
            super("The last administrator must retain the ADMIN role");
        }
    }
}
