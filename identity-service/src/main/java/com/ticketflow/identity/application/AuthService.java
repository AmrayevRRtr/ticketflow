package com.ticketflow.identity.application;

import com.ticketflow.common.security.JwtSecurity;
import com.ticketflow.identity.domain.LoginRecord;
import com.ticketflow.identity.domain.LoginRecord.Outcome;
import com.ticketflow.identity.domain.RefreshToken;
import com.ticketflow.identity.domain.User;
import com.ticketflow.identity.persistence.IdentityStore;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AuthService {

    private static final int BCRYPT_MAX_BYTES = 72;
    private final IdentityStore store;
    private final PasswordEncoder passwords;
    private final UserProfileMapper profiles;
    private final JwtSecurity.Issuer issuer;
    private final Clock clock;
    private final Duration refreshLifetime;
    private final Counter registrations;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public AuthService(IdentityStore store, PasswordEncoder passwords, JwtSecurity.Issuer issuer, Clock clock,
                       RefreshProperties refresh, MeterRegistry metrics, UserProfileMapper profiles) {
        this.store = store;
        this.passwords = passwords;
        this.profiles = profiles;
        this.issuer = issuer;
        this.clock = clock;
        refreshLifetime = Duration.ofDays(refresh.ttlDays());
        registrations = metrics.counter("users.registered");
        dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public UserProfile register(String email, String password, String displayName) {
        if (!fitsBcrypt(password)) {
            throw new IdentityFailure(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "Password must fit in 72 UTF-8 bytes");
        }
        User user = User.register(UUID.randomUUID(), normalizeEmail(email), passwords.encode(password), displayName.strip());
        try {
            store.insert(user);
        } catch (DataIntegrityViolationException exception) {
            if (exception.getCause() instanceof ConstraintViolationException constraint
                    && "uq_identity_users_email".equals(constraint.getConstraintName())) {
                throw new IdentityFailure(HttpStatus.CONFLICT, "EMAIL_EXISTS", "An account with this email already exists");
            }
            throw exception;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                registrations.increment();
            }
        });
        return profiles.toProfile(user);
    }

    @Transactional
    public LoginResult login(String email, String password) {
        User user = store.findUserByEmailForUpdate(normalizeEmail(email)).orElse(null);
        Instant now = clock.instant();
        boolean matches = fitsBcrypt(password) && passwords.matches(password, user == null ? dummyHash : user.passwordHash());
        if (user == null) {
            return new LoginResult(Outcome.BAD_CREDENTIALS, null);
        }
        if (user.isLockedAt(now)) {
            return record(user, now, Outcome.ACCOUNT_LOCKED, null);
        }
        if (!matches) {
            return record(user.failedLogin(now), now, Outcome.BAD_CREDENTIALS, null);
        }
        return record(user.successfulLogin(), now, Outcome.SUCCESS, newTokens(user, now));
    }

    @Transactional
    public Tokens refresh(String rawToken) {
        RefreshToken token = store.findRefreshForUpdate(hash(rawToken)).orElseThrow(AuthService::invalidRefresh);
        Instant now = clock.instant();
        User user = store.findUser(token.userId()).orElseThrow(AuthService::invalidRefresh);
        if (!token.isUsableAt(now) || user.isLockedAt(now)) {
            throw invalidRefresh();
        }
        store.revokeRefreshToken(token.revoke(now));
        return newTokens(user, now);
    }

    @Transactional
    public void logout(UUID userId, String rawToken) {
        Instant now = clock.instant();
        store.findRefreshForUpdate(hash(rawToken))
                .filter(token -> token.userId().equals(userId) && token.isUsableAt(now))
                .ifPresent(token -> store.revokeRefreshToken(token.revoke(now)));
    }

    private LoginResult record(User user, Instant now, Outcome outcome, Tokens tokens) {
        store.update(user);
        store.recordLogin(user.id(), new LoginRecord(UUID.randomUUID(), now, outcome));
        return new LoginResult(outcome, tokens);
    }

    private Tokens newTokens(User user, Instant now) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        store.addRefreshToken(new RefreshToken(hash(rawToken), user.id(), now.plus(refreshLifetime), null));
        String access = issuer.issue(user.id(), user.email(), user.roles().stream().map(Enum::name).sorted().toList(), now);
        return new Tokens(access, rawToken, "Bearer", issuer.expiresInSeconds());
    }

    private static boolean fitsBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static IdentityFailure invalidRefresh() {
        return new IdentityFailure(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh token is invalid");
    }

    public record LoginResult(Outcome outcome, Tokens tokens) {
    }

    public record Tokens(String accessToken, String refreshToken, String tokenType, long expiresInSeconds) {
    }
}
