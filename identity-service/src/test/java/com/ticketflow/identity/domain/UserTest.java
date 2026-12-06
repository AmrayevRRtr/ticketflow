package com.ticketflow.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserTest {

    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final User user = User.register(UUID.randomUUID(), "test@example.test", "unused", "Test");

    @Test
    void fiveFailuresLockTheAccountAndTheCounterResetsAfterTheLock() {
        User fourFailures = user.failedLogin(now).failedLogin(now).failedLogin(now).failedLogin(now);
        assertThat(fourFailures.isLockedAt(now)).isFalse();

        User locked = fourFailures.failedLogin(now);
        Instant unlock = now.plus(15, ChronoUnit.MINUTES);
        assertThat(locked.isLockedAt(unlock.minusSeconds(1))).isTrue();
        assertThat(locked.failedLogin(unlock.minusSeconds(1))).isSameAs(locked);
        assertThat(locked.isLockedAt(unlock)).isFalse();
        assertThat(locked.failedLogin(unlock).failedAttempts()).isEqualTo(1);
        assertThat(fourFailures.successfulLogin().failedAttempts()).isZero();
    }

    @Test
    void onlyTheLastAdministratorMustKeepTheAdminRole() {
        User admin = user.changeRoles(Set.of(Role.ADMIN), 1);
        assertThatThrownBy(() -> admin.changeRoles(Set.of(Role.ATTENDEE), 1))
                .isInstanceOf(User.LastAdminException.class);
        assertThat(admin.changeRoles(Set.of(Role.ATTENDEE), 2).roles()).containsExactly(Role.ATTENDEE);
    }

    @Test
    void refreshTokenCannotBeUsedAtExpiryOrAfterRevocation() {
        RefreshToken token = new RefreshToken("hash", user.id(), now.plusSeconds(20), null);
        assertThat(token.isUsableAt(now)).isTrue();
        assertThat(token.isUsableAt(now.plusSeconds(20))).isFalse();
        assertThatThrownBy(() -> token.revoke(now).revoke(now.plusSeconds(1)))
                .isInstanceOf(IllegalStateException.class);
    }
}
