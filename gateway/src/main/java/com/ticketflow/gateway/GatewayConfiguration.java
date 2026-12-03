package com.ticketflow.gateway;

import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GatewayProperties.class)
class GatewayConfiguration {

    @Bean
    RouteLocator ticketFlowRoutes(RouteLocatorBuilder builder, GatewayProperties properties) {
        return builder.routes()
                .route("identity-service", route -> route.path("/api/v1/auth/**", "/api/v1/users/**")
                        .uri(properties.identityServiceUrl()))
                .route("catalog-service", route -> route.path("/api/v1/shows/**")
                        .uri(properties.catalogServiceUrl()))
                .route("booking-service", route -> route.path("/api/v1/bookings/**")
                        .uri(properties.bookingServiceUrl()))
                .route("payment-service", route -> route.path("/api/v1/payments/**")
                        .uri(properties.paymentServiceUrl()))
                .route("identity-openapi", route -> route.path("/v3/api-docs/identity-service")
                        .filters(filters -> filters.setPath("/v3/api-docs"))
                        .uri(properties.identityServiceUrl()))
                .route("catalog-openapi", route -> route.path("/v3/api-docs/catalog-service")
                        .filters(filters -> filters.setPath("/v3/api-docs"))
                        .uri(properties.catalogServiceUrl()))
                .route("booking-openapi", route -> route.path("/v3/api-docs/booking-service")
                        .filters(filters -> filters.setPath("/v3/api-docs"))
                        .uri(properties.bookingServiceUrl()))
                .route("payment-openapi", route -> route.path("/v3/api-docs/payment-service")
                        .filters(filters -> filters.setPath("/v3/api-docs"))
                        .uri(properties.paymentServiceUrl()))
                .build();
    }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 1)
    CorsWebFilter corsWebFilter(GatewayProperties properties) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(properties.corsAllowedOrigin().toString()));
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", CorrelationIdWebFilter.HEADER_NAME));
        cors.setExposedHeaders(List.of(CorrelationIdWebFilter.HEADER_NAME, "Location", "Retry-After"));

        UrlBasedCorsConfigurationSource configurations = new UrlBasedCorsConfigurationSource();
        configurations.registerCorsConfiguration("/**", cors);
        return new CorsWebFilter(configurations);
    }
}
