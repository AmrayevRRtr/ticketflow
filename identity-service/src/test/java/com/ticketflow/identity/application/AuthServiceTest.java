package com.ticketflow.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import com.ticketflow.identity.domain.LoginRecord;
import com.ticketflow.identity.domain.User;
import com.ticketflow.identity.persistence.IdentityStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private IdentityStore store;
    @Mock
    private PasswordEncoder encoder;
    @Mock
    private UserProfileMapper profiles;

    @Test
    void knownAccountFailureStoresTheNewCountAndFailedOutcome() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        User user = User.register(UUID.randomUUID(), "test@example.test", "stored-hash", "Test");
        when(store.findUserByEmailForUpdate(user.email())).thenReturn(Optional.of(user));
        JwtSecurity.Issuer issuer = new JwtSecurity.Issuer(
                new JwtProperties("unit-test-jwt-key-placeholder-32-bytes", "identity-unit-test", 15));
        AuthService auth = new AuthService(store, encoder, issuer, Clock.fixed(now, ZoneOffset.UTC),
                new RefreshProperties(7), new SimpleMeterRegistry(), profiles);

        var result = auth.login("TEST@example.test", "wrong-password");

        assertThat(result.outcome()).isEqualTo(LoginRecord.Outcome.BAD_CREDENTIALS);
        assertThat(result.tokens()).isNull();
        verify(store).update(user.failedLogin(now));
        ArgumentCaptor<LoginRecord> record = ArgumentCaptor.forClass(LoginRecord.class);
        verify(store).recordLogin(eq(user.id()), record.capture());
        assertThat(record.getValue().occurredAt()).isEqualTo(now);
        assertThat(record.getValue().outcome()).isEqualTo(LoginRecord.Outcome.BAD_CREDENTIALS);
    }
}
