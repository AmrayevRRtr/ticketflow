package com.ticketflow.common.security;

import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("ticketflow.security.jwt")
public record JwtProperties(String secret, String issuer, long ttlMinutes) {

    public JwtProperties {
        if (secret == null || secret.length() < 32) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 characters");
        }
        if (issuer == null || issuer.isBlank() || ttlMinutes <= 0) {
            throw new IllegalArgumentException("JWT_ISSUER and a positive JWT_TTL_MINUTES are required");
        }
    }

    public SecretKey signingKey() {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Override
    public String toString() {
        return "JwtProperties[issuer=" + issuer + ", ttlMinutes=" + ttlMinutes + "]";
    }
}
