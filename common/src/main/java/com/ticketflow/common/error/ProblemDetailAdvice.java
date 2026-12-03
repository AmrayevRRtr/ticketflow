package com.ticketflow.common.error;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ProblemDetailAdvice extends ResponseEntityExceptionHandler {

    private static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    @ExceptionHandler(TicketFlowException.class)
    public ResponseEntity<Object> handleTicketFlowException(TicketFlowException exception, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
        problem.setProperty("code", exception.getCode());

        HttpHeaders headers = new HttpHeaders();
        if (exception instanceof DependencyUnavailableException dependencyUnavailable) {
            headers.set(HttpHeaders.RETRY_AFTER, Integer.toString(dependencyUnavailable.getRetryAfterSeconds()));
        }
        return handleExceptionInternal(exception, problem, headers, exception.getStatus(), request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ValidationError> errors = exception.getBindingResult().getAllErrors().stream()
                .map(ProblemDetailAdvice::validationError)
                .toList();
        return validationProblem(exception, errors, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException exception, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (exception.isForReturnValue()) {
            return super.handleHandlerMethodValidationException(exception, headers, status, request);
        }

        List<ValidationError> errors = new ArrayList<>();
        for (var result : exception.getParameterValidationResults()) {
            if (result instanceof ParameterErrors parameterErrors) {
                parameterErrors.getAllErrors().stream().map(ProblemDetailAdvice::validationError).forEach(errors::add);
                continue;
            }

            var parameter = result.getMethodParameter();
            String name = Objects.requireNonNullElse(parameter.getParameterName(), "arg" + parameter.getParameterIndex());
            result.getResolvableErrors().forEach(error -> errors.add(new ValidationError(name, error.getDefaultMessage())));
        }
        exception.getCrossParameterValidationResults()
                .forEach(error -> errors.add(new ValidationError("request", error.getDefaultMessage())));
        return validationProblem(exception, errors, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(
            Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (!(body instanceof ProblemDetail problem)) {
            return super.createResponseEntity(body, headers, status, request);
        }

        if (problem.getProperties() == null || !problem.getProperties().containsKey("code")) {
            HttpStatus knownStatus = HttpStatus.resolve(status.value());
            problem.setProperty("code", knownStatus == null ? "HTTP_" + status.value() : knownStatus.name());
        }
        String correlationId = request.getHeader(CORRELATION_ID_HEADER);
        if (!StringUtils.hasText(correlationId)) {
            correlationId = UUID.randomUUID().toString();
        }
        problem.setProperty("correlationId", correlationId);

        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.addAll(headers);
        responseHeaders.set(CORRELATION_ID_HEADER, correlationId);
        return super.createResponseEntity(problem, responseHeaders, status, request);
    }

    private ResponseEntity<Object> validationProblem(
            Exception exception, List<ValidationError> errors, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Request validation failed");
        problem.setProperty("code", "VALIDATION_FAILED");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    private static ValidationError validationError(ObjectError error) {
        String name = error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName();
        return new ValidationError(name, error.getDefaultMessage());
    }

    private record ValidationError(String field, String message) {
    }
}
