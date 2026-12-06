package com.ticketflow.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("ticketflow.security.refresh")
public record RefreshProperties(long ttlDays) {
    public RefreshProperties {
        if (ttlDays <= 0) {
            throw new IllegalArgumentException("REFRESH_TTL_DAYS must be positive");
        }
    }
}
