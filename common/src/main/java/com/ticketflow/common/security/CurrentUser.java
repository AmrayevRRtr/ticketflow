package com.ticketflow.common.security;

import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record CurrentUser(JwtAuthenticationToken authentication) {

    public static CurrentUser from(Authentication authentication) {
        return new CurrentUser((JwtAuthenticationToken) authentication);
    }

    public UUID userId() {
        return UUID.fromString(authentication.getName());
    }

    public String email() {
        return authentication.getToken().getClaimAsString("email");
    }

    public boolean hasRole(String role) {
        return authentication.getAuthorities().stream().anyMatch(item -> item.getAuthority().equals("ROLE_" + role));
    }

    public boolean ownsOrAdmin(UUID ownerId) {
        return hasRole("ADMIN") || userId().equals(ownerId);
    }
}
