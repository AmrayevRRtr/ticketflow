package com.ticketflow.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.common.logging.CorrelationId;
import java.util.List;
import java.util.UUID;
import org.aspectj.lang.JoinPoint;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class AuditAspectTest {

    @Test
    void logsTheActorActionTargetAndCorrelationId() throws Exception {
        UUID actor = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "HS256").subject(actor.toString()).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityProblem.CORRELATION_HEADER, "audit-test-correlation");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        Logger logger = (Logger) LoggerFactory.getLogger(AuditAspect.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            JoinPoint invocation = mock(JoinPoint.class);
            when(invocation.getArgs()).thenReturn(new Object[]{target});
            Audited annotation = AuditAspectTest.class.getDeclaredMethod("roleChange", UUID.class)
                    .getAnnotation(Audited.class);

            new AuditAspect().record(invocation, annotation);

            assertThat(appender.list).singleElement().satisfies(event ->
                    assertThat(event.getKeyValuePairs()).usingRecursiveFieldByFieldElementComparator()
                            .containsExactly(new KeyValuePair("actor", actor.toString()),
                                    new KeyValuePair("action", "USER_ROLES_CHANGED"),
                                    new KeyValuePair("target", target.toString()),
                                    new KeyValuePair("correlationId", "audit-test-correlation")));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
            RequestContextHolder.resetRequestAttributes();
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void embedsTheMdcCorrelationIdOnceInTheStructuredShowDeletionLog() throws Exception {
        UUID showId = UUID.randomUUID();
        JoinPoint invocation = mock(JoinPoint.class);
        when(invocation.getArgs()).thenReturn(new Object[]{showId});
        Audited annotation = AuditAspectTest.class.getDeclaredMethod("deleteShow", UUID.class)
                .getAnnotation(Audited.class);

        Logger logger = (Logger) LoggerFactory.getLogger(AuditAspect.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        StructuredLogEncoder encoder = new StructuredLogEncoder();
        LoggerContext encoderContext = new LoggerContext();
        encoderContext.putObject(Environment.class.getName(), new MockEnvironment());
        encoder.setContext(encoderContext);
        encoder.setFormat("ecs");
        encoder.start();
        try (var correlation = MDC.putCloseable(CorrelationId.MDC_KEY, "show-delete-correlation")) {
            new AuditAspect().record(invocation, annotation);

            assertThat(appender.list).hasSize(1);
            var json = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                    .readTree(encoder.encode(appender.list.getFirst()));
            assertThat(json.path("correlationId").asText()).isEqualTo("show-delete-correlation");
            assertThat(json.path("action").asText()).isEqualTo("SHOW_DELETED");
            assertThat(json.path("target").asText()).isEqualTo(showId.toString());
        } finally {
            encoder.stop();
            encoderContext.stop();
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Audited("SHOW_DELETED")
    private void deleteShow(UUID showId) {
    }

    @Audited("USER_ROLES_CHANGED")
    private void roleChange(UUID target) {
    }
}
