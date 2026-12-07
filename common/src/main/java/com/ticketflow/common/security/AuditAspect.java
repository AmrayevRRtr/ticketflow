package com.ticketflow.common.security;

import java.util.Arrays;
import java.util.UUID;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Order(Ordered.LOWEST_PRECEDENCE - 1)
public class AuditAspect {
    private static final Logger LOGGER = LoggerFactory.getLogger(AuditAspect.class);

    @AfterReturning(value = "@annotation(audited)", argNames = "joinPoint,audited")
    public void record(JoinPoint joinPoint, Audited audited) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String actor = authentication instanceof JwtAuthenticationToken jwt ? jwt.getName() : "system";
        String target = Arrays.stream(joinPoint.getArgs()).filter(UUID.class::isInstance)
                .findFirst().map(Object::toString).orElse("unknown");

        LOGGER.atInfo()
                .addKeyValue("actor", actor)
                .addKeyValue("action", audited.value())
                .addKeyValue("target", target)
                .addKeyValue("correlationId", correlationId())
                .log("Security audit");
    }

    private static String correlationId() {
        String correlationId = MDC.get("correlationId");
        if (correlationId == null && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request) {
            correlationId = request.getRequest().getHeader(SecurityProblem.CORRELATION_HEADER);
        }
        return correlationId;
    }
}
