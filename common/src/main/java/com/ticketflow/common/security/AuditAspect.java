package com.ticketflow.common.security;

import com.ticketflow.common.logging.CorrelationId;
import java.util.Arrays;
import java.util.UUID;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.StringUtils;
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

        var audit = LOGGER.atInfo()
                .addKeyValue("actor", actor)
                .addKeyValue("action", audited.value())
                .addKeyValue("target", target);

        // ECS already includes the MDC fields in the JSON output.
        if (CorrelationId.current() == null
                && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request) {
            String header = request.getRequest().getHeader(CorrelationId.HEADER);
            if (StringUtils.hasText(header)) {
                audit.addKeyValue(CorrelationId.MDC_KEY, header);
            }
        }
        audit.log("Security audit");
    }
}
