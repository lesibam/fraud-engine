package com.druzod.fraud.engine.adapter.in.rest;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * RFC 9457 problem responses for every REST error (§8). No internals leak: the catch-all
 * logs the exception with a correlation id (also exposed as a problem extension) and
 * returns a generic detail. Domain/application validation failures surface as
 * {@link IllegalArgumentException} from record constructors and map to 400; an
 * invalid pagination cursor is an IllegalArgumentException whose message mentions
 * "cursor" (persistence contract) and also maps to 400.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private static ProblemDetail problem(HttpStatus status, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        // Same correlationId as the MDC/log lines for this request (CorrelationFilter);
        // falls back to a fresh id outside a filtered request.
        problem.setProperty("correlationId",
                com.druzod.fraud.engine.application.engine.CorrelationContext.correlationId());
        return problem;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Validation failed");
        problem.setTitle("Validation failed");
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> Map.of("field", e.getField(), "message",
                        e.getDefaultMessage() == null ? "invalid" : e.getDefaultMessage()))
                .toList();
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Validation failed");
        problem.setTitle("Validation failed");
        List<Map<String, String>> errors = ex.getConstraintViolations().stream()
                .map(v -> Map.of("field", v.getPropertyPath().toString(), "message",
                        v.getMessage() == null ? "invalid" : v.getMessage()))
                .toList();
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail handleHandlerMethodValidation(HandlerMethodValidationException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Validation failed");
        problem.setTitle("Validation failed");
        List<Map<String, String>> errors = ex.getAllErrors().stream()
                .map(e -> Map.of("field", "parameter", "message",
                        e.getDefaultMessage() == null ? "invalid" : e.getDefaultMessage()))
                .toList();
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class})
    public ProblemDetail handleBadRequest(Exception ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Malformed or invalid request");
        problem.setTitle("Bad request");
        return problem;
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleNotFound(NoSuchElementException ex) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND,
                ex.getMessage() == null ? "Resource not found" : ex.getMessage());
        problem.setType(URI.create("about:blank"));
        return problem;
    }

    @ExceptionHandler(RuleNotFoundException.class)
    public ProblemDetail handleRuleNotFound(RuleNotFoundException ex) {
        return handleNotFound(new NoSuchElementException(ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
        String message = ex.getMessage() == null ? "Invalid argument" : ex.getMessage();
        boolean invalidCursor = message.toLowerCase(java.util.Locale.ROOT).contains("cursor");
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST,
                invalidCursor ? "Invalid cursor" : message);
        problem.setTitle(invalidCursor ? "Invalid cursor" : "Bad request");
        if (invalidCursor) {
            problem.setProperty("errors", List.of(Map.of("field", "cursor", "message", message)));
        }
        return problem;
    }

    /** Analyst-assistant provider failures (Stage 6): the fraud engine itself is unaffected. */
    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handleBadGateway(IllegalStateException ex) {
        log.warn("downstream AI provider failure: {}", ex.toString());
        ProblemDetail problem = problem(HttpStatus.BAD_GATEWAY,
                ex.getMessage() == null ? "Analyst assistant unavailable" : ex.getMessage());
        problem.setTitle("Analyst assistant unavailable");
        return problem;
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException ex) {
        ProblemDetail problem = problem(HttpStatus.UNAUTHORIZED, "Authentication required");
        problem.setTitle("Unauthorized");
        return problem;
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        ProblemDetail problem = problem(HttpStatus.FORBIDDEN, "Access denied");
        problem.setTitle("Forbidden");
        return problem;
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ProblemDetail handleResponseStatus(org.springframework.web.server.ResponseStatusException ex) {
        ProblemDetail problem = problem(
                org.springframework.http.HttpStatus.valueOf(ex.getStatusCode().value()),
                ex.getReason() == null ? ex.getMessage() : ex.getReason());
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        String correlationId = com.druzod.fraud.engine.application.engine.CorrelationContext.correlationId();
        log.error("Unhandled REST exception correlationId={}", correlationId, ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred");
        problem.setTitle("Internal server error");
        problem.setProperty("correlationId", correlationId);
        return problem;
    }
}
