package com.ticketflow.gateway;

import java.net.URI;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("ticketflow.gateway")
public record GatewayProperties(
        URI identityServiceUrl,
        URI catalogServiceUrl,
        URI bookingServiceUrl,
        URI paymentServiceUrl,
        URI corsAllowedOrigin) {

    public GatewayProperties {
        requireHttpOrigin(identityServiceUrl, "identity-service-url");
        requireHttpOrigin(catalogServiceUrl, "catalog-service-url");
        requireHttpOrigin(bookingServiceUrl, "booking-service-url");
        requireHttpOrigin(paymentServiceUrl, "payment-service-url");
        requireHttpOrigin(corsAllowedOrigin, "cors-allowed-origin");
    }

    private static void requireHttpOrigin(URI uri, String property) {
        if (uri == null || uri.getHost() == null
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                || !uri.getRawPath().isEmpty()
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("ticketflow.gateway." + property
                    + " must be an HTTP(S) origin with no path, such as http://localhost:8080");
        }
    }
}
