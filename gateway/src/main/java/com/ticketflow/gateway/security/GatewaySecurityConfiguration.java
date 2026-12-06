package com.ticketflow.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import com.ticketflow.common.security.SecurityProblem;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.PropertySource;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
@EnableConfigurationProperties(JwtProperties.class)
@PropertySource("classpath:ticketflow-jwt.properties")
class GatewaySecurityConfiguration {

    @Bean
    ReactiveJwtDecoder ticketflowReactiveJwtDecoder(JwtProperties settings) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withSecretKey(settings.signingKey())
                .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtSecurity.validator(settings));
        return decoder;
    }

    @Bean
    SecurityWebFilterChain ticketflowGatewaySecurity(ServerHttpSecurity http, ReactiveJwtDecoder decoder,
                                                     ObjectMapper mapper) {
        ServerAuthenticationEntryPoint unauthorized = (exchange, exception) -> {
            exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            return writeProblem(exchange, HttpStatus.UNAUTHORIZED, mapper);
        };
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                .authorizeExchange(auth -> auth
                        .pathMatchers(HttpMethod.POST, JwtSecurity.PUBLIC_AUTH_PATHS).permitAll()
                        .pathMatchers(HttpMethod.GET, JwtSecurity.PUBLIC_READ_PATHS).permitAll()
                        .pathMatchers(HttpMethod.HEAD, JwtSecurity.PUBLIC_READ_PATHS).permitAll()
                        .anyExchange().authenticated())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((exchange, exception) -> writeProblem(exchange, HttpStatus.FORBIDDEN, mapper)))
                .oauth2ResourceServer(oauth -> oauth.authenticationEntryPoint(unauthorized)
                        .jwt(jwt -> jwt.jwtDecoder(decoder).jwtAuthenticationConverter(
                                new ReactiveJwtAuthenticationConverterAdapter(JwtSecurity.authenticationConverter()))))
                .build();
    }

    private static Mono<Void> writeProblem(ServerWebExchange exchange, HttpStatus status,
                                           ObjectMapper mapper) {
        var problem = SecurityProblem.create(status, exchange.getRequest().getURI().getRawPath(),
                exchange.getRequest().getHeaders().getFirst(SecurityProblem.CORRELATION_HEADER));
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return Mono.fromCallable(() -> mapper.writeValueAsBytes(problem))
                .flatMap(bytes -> response.writeWith(Mono.just(response.bufferFactory().wrap(bytes))));
    }
}
