package com.ticketflow.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

public final class JwtSecurity {

    public static final String[] PUBLIC_AUTH_PATHS = {
            "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh"
    };
    public static final String[] PUBLIC_READ_PATHS = {
            "/actuator/health", "/actuator/health/**", "/actuator/prometheus",
            "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**"
    };

    private JwtSecurity() {
    }

    public static OAuth2TokenValidator<Jwt> validator(JwtProperties settings) {
        return new DelegatingOAuth2TokenValidator<>(
                new JwtIssuerValidator(settings.issuer()), new JwtTimestampValidator(Duration.ZERO),
                JwtSecurity::validateClaims);
    }

    public static JwtAuthenticationConverter authenticationConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }

    public static final class Issuer {
        private final JwtProperties settings;
        private final NimbusJwtEncoder encoder;

        public Issuer(JwtProperties settings) {
            this.settings = settings;
            encoder = new NimbusJwtEncoder(new ImmutableSecret<>(settings.signingKey()));
        }

        public String issue(UUID userId, String email, List<String> roles, Instant now) {
            JwtClaimsSet claims = JwtClaimsSet.builder()
                    .issuer(settings.issuer())
                    .subject(userId.toString())
                    .issuedAt(now)
                    .expiresAt(now.plusSeconds(expiresInSeconds()))
                    .claim("email", email)
                    .claim("roles", roles)
                    .build();
            return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                    .getTokenValue();
        }

        public long expiresInSeconds() {
            return Duration.ofMinutes(settings.ttlMinutes()).toSeconds();
        }
    }

    private static OAuth2TokenValidatorResult validateClaims(Jwt token) {
        if (token.getExpiresAt() != null
                && token.getClaims().get("sub") instanceof String subject && isUserId(subject)
                && token.getClaims().get("email") instanceof String email && !email.isBlank()
                && token.getClaims().get("roles") instanceof List<?> roles
                && !roles.isEmpty() && roles.stream().allMatch(String.class::isInstance)) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Required claims are invalid", null));
    }

    private static boolean isUserId(String subject) {
        try {
            return UUID.fromString(subject).toString().equals(subject);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
