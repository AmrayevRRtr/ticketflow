package com.ticketflow.common.security;

import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.util.StringUtils;

public final class SecurityProblem {

    public static final String CORRELATION_HEADER = "X-Correlation-Id";

    private SecurityProblem() {
    }

    public static ProblemDetail create(HttpStatus status, String path, String requestCorrelationId) {
        String message = status == HttpStatus.UNAUTHORIZED
                ? "A valid bearer token is required" : "Access is denied";
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message);
        problem.setInstance(URI.create(path));
        problem.setProperty("code", status.name());
        problem.setProperty("correlationId", StringUtils.hasText(requestCorrelationId)
                ? requestCorrelationId : UUID.randomUUID().toString());
        return problem;
    }
}
