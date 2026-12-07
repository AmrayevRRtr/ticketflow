package com.ticketflow.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.PropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(JwtProperties.class)
@PropertySource("classpath:ticketflow-jwt.properties")
@EnableMethodSecurity
public class ServletSecurityAutoConfiguration {

    @Bean
    AuditAspect ticketflowAuditAspect() {
        return new AuditAspect();
    }

    @Bean
    JwtDecoder ticketflowJwtDecoder(JwtProperties settings) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(settings.signingKey())
                .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtSecurity.validator(settings));
        return decoder;
    }

    @Bean
    SecurityFilterChain ticketflowServletSecurity(HttpSecurity http, JwtDecoder decoder, ObjectMapper mapper)
            throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, exception) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            writeProblem(request, response, mapper, HttpStatus.UNAUTHORIZED);
        };
        AccessDeniedHandler forbidden = (request, response, exception) ->
                writeProblem(request, response, mapper, HttpStatus.FORBIDDEN);
        return http.csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, JwtSecurity.PUBLIC_AUTH_PATHS).permitAll()
                        .requestMatchers(HttpMethod.GET, JwtSecurity.PUBLIC_READ_PATHS).permitAll()
                        .requestMatchers(HttpMethod.HEAD, JwtSecurity.PUBLIC_READ_PATHS).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .oauth2ResourceServer(oauth -> oauth.authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden)
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(JwtSecurity.authenticationConverter())))
                .build();
    }

    private static void writeProblem(HttpServletRequest request, HttpServletResponse response, ObjectMapper mapper,
                                     HttpStatus status) throws IOException {
        var problem = SecurityProblem.create(status, request.getRequestURI(),
                request.getHeader(SecurityProblem.CORRELATION_HEADER));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader(SecurityProblem.CORRELATION_HEADER, (String) problem.getProperties().get("correlationId"));
        mapper.writeValue(response.getOutputStream(), problem);
    }
}
