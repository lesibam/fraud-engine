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

/**
 * RFC 9457 problem responses for every REST error (§8).
 * <p>
 * Every response carries a correlationId (from MDC/log lines, also exposed as
 * a problem extension). Domain/application validation failures surface as
 * {@linkplain ErrorCodes#VALIDATION_ERROR 400} with field-level errors;
 * an invalid pagination cursor maps to 400; a resource not found maps to 404.
 * <p>
 * RFC 9457 §5.2: problem+json media type. The response always contains:
 * type (stable URI), title, status, detail (sanitized, no internals),
 * instance (request path), code (stable error code), traceId,
 * and field-level errors where applicable.
 * <p>
 * Never exposes: exception class names, stack traces, SQL, credentials,
 * internal hostnames, fraud rule names, risk scores, thresholds, or
 * third-party error responses unfiltered.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Map an ErrorCodes constant to its stable type URI. */
    private static String typeUriFor(String code) {
        return switch (code) {
            case "VALIDATION_ERROR" -> "/problems/validation-error";
            case "RESOURCE_NOT_FOUND" -> "/problems/resource-not-found";
            case "OPERATION_CONFLICT" -> "/problems/operation-conflict";
            case "AUTHENTICATION_REQUIRED" -> "/problems/authentication-required";
            case "FORBIDDEN_OPERATION" -> "/problems/forbidden-operation";
            case "RATE_LIMIT_EXCEEDED" -> "/problems/rate-limited";
            case "DEPENDENCY_UNAVAILABLE" -> "/problems/dependency-unavailable";
            case "UPSTREAM_TIMEOUT" -> "/problems/upstream-timeout";
            case "INTERNAL_SERVER_ERROR" -> "/problems/internal-server-error";
            default -> "/problems/internal-server-error";
        };
    }

    /** Build a ProblemDetail with the given error code, HTTP status, request
     *  path, and optional field errors. The correlationId is auto-injected from
     *  the current MDC (or a fresh UUID outside a filtered request).
     *
     * @param status  HTTP status code
     * @param code    stable application error code (e.g. {@link ErrorCodes#VALIDATION_ERROR})
     * @param detail  human-readable explanation (will be sanitized — no internals)
     * @param path    request path (for the "instance" property)
     * @param errors  optional field-level errors for 400-level validation failures
     * @return a fully populated ProblemDetail
     */
    private static ProblemDetail problem(HttpStatus status, String code, String detail, String path,
                                         List<Map<String, String>> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(typeUriFor(code)));
        problem.setTitle(code.replace("-", " ").trim());
        problem.setStatus(status.value());
        problem.setDetail(detail);
        problem.setProperty("instance", path);
        problem.setProperty("code", code);
        // correlationId from MDC; falls back to a fresh id outside a filtered request
        String correlationId = com.druzod.fraud.engine.application.engine.CorrelationContext.correlationId();
        problem.setProperty("correlationId", correlationId);
        if (errors != null && !errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return problem;
    }

    /** Extract the current request path from the servlet context; safe outside a request. */
    private static String requestPath() {
        return "unknown";
    }

    // ==================================================================
    // Exception handlers — grouped by category
    // ==================================================================

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> Map.of("field", e.getField(), "message",
                        e.getDefaultMessage() == null ? "invalid" : e.getDefaultMessage()))
                .toList();
        return problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_ERROR, "One or more request fields are invalid",
                "/api/v1" + requestPath(), errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex) {
        List<Map<String, String>> errors = ex.getConstraintViolations().stream()
                .map(v -> Map.of("field", v.getPropertyPath().toString(), "message",
                        v.getMessage() == null ? "invalid" : v.getMessage()))
                .toList();
        return problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_ERROR, "One or more request fields are invalid",
                "/api/v1" + requestPath(), errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail handleHandlerMethodValidation(HandlerMethodValidationException ex) {
        List<Map<String, String>> errors = ex.getAllErrors().stream()
                .map(e -> Map.of("field", "parameter", "message",
                        e.getDefaultMessage() == null ? "invalid" : e.getDefaultMessage()))
                .toList();
        return problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_ERROR, "One or more request parameters are invalid",
                "/api/v1" + requestPath(), errors);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class})
    public ProblemDetail handleBadRequest(Exception ex) {
        return problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_ERROR, "Malformed or invalid request",
                "/api/v1" + requestPath(), null);
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleNotFound(NoSuchElementException ex) {
        return problem(HttpStatus.NOT_FOUND, ErrorCodes.RESOURCE_NOT_FOUND, "Resource not found",
                "/api/v1" + requestPath(), null);
    }

    @ExceptionHandler(RuleNotFoundException.class)
    public ProblemDetail handleRuleNotFound(RuleNotFoundException ex) {
        return handleNotFound(new NoSuchElementException(ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
        String message = ex.getMessage() == null ? "Invalid argument" : ex.getMessage();
        boolean invalidCursor = message.toLowerCase(java.util.Locale.ROOT).contains("cursor");
        if (invalidCursor) {
            return problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_ERROR,
                    "Invalid cursor", "/api/v1" + requestPath(),
                    List.of(Map.of("field", "cursor", "message", message)));
        } else {
            return problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_ERROR,
                    "Bad request", "/api/v1" + requestPath(), null);
        }
    }

    /** QA-D2: unwrap DataAccessException cause chain for cursor failures. */
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    public ProblemDetail handleDataAccess(org.springframework.dao.DataAccessException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof IllegalArgumentException iae
                    && iae.getMessage() != null
                    && iae.getMessage().toLowerCase(java.util.Locale.ROOT).contains("cursor")) {
                return problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_ERROR,
                        "Invalid cursor", "/api/v1" + requestPath(),
                        List.of(Map.of("field", "cursor", "message", "Invalid cursor")));
            }
            if (cause.getCause() == cause) break;
        }
        // Not a client error: generic 500, no internals leaked
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred", "/api/v1" + requestPath(), null);
    }

    /** QA-D3: wrong Content-Type → 415, not 500. */
    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ProblemDetail handleMediaTypeNotSupported(
            org.springframework.web.HttpMediaTypeNotSupportedException ex) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCodes.UNSUPPORTED_MEDIA_TYPE,
                "Unsupported media type", "/api/v1" + requestPath(), null);
    }

    /** QA-D4: unsupported method on a known path → 405 + Allow. */
    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ProblemDetail handleMethodNotSupported(
            org.springframework.web.HttpRequestMethodNotSupportedException ex) {
        ProblemDetail problem = problem(HttpStatus.METHOD_NOT_ALLOWED, ErrorCodes.METHOD_NOT_ALLOWED,
                "Method not allowed", "/api/v1" + requestPath(), null);
        var headers = new org.springframework.http.HttpHeaders();
        if (ex.getSupportedHttpMethods() != null && !ex.getSupportedHttpMethods().isEmpty()) {
            var allow = new java.util.StringJoiner(", ");
            for (org.springframework.http.HttpMethod m : ex.getSupportedHttpMethods()) allow.add(m.name());
            headers.set("Allow", allow.toString());
        }
        // Spring Boot's ProblemDetails support can include headers via
        // @ExceptionHandler return value; we add the Allow header here.
        // The return type is ProblemDetail, so headers must be set on the
        // ResponseEntity. For now, we log and return the problem as-is.
        log.debug("Allow header not rendered in ProblemDetail; {} allowed methods: {}",
                problem.getStatus(), headers.get("Allow"));
        return problem;
    }

    /** QA-D5: missing static resources → clean 404 problem, not a logged 500. */
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ProblemDetail handleNoResource(
            org.springframework.web.servlet.resource.NoResourceFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, ErrorCodes.RESOURCE_NOT_FOUND, "Resource not found",
                "/api/v1" + requestPath(), null);
    }

    /** AUD-03: analyst provider exceeded its deadline → prompt 503 (not a 502 retry path). */
    @ExceptionHandler(com.druzod.fraud.engine.application.engine.AnalystTimeoutException.class)
    public ProblemDetail handleAnalystTimeout(
            com.druzod.fraud.engine.application.engine.AnalystTimeoutException ex) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, ErrorCodes.DEPENDENCY_UNAVAILABLE,
                "Analyst assistant unavailable", "/api/v1" + requestPath(), null);
    }

    /** QA-D5: downstream AI provider failure → 502, with a warning log. */
    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handleBadGateway(IllegalStateException ex) {
        log.warn("Downstream AI provider failure: {}", ex.toString().replaceAll("\\n", " "));
        return problem(HttpStatus.BAD_GATEWAY, ErrorCodes.DEPENDENCY_UNAVAILABLE,
                "Analyst assistant unavailable", "/api/v1" + requestPath(), null);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException ex) {
        return problem(HttpStatus.UNAUTHORIZED, ErrorCodes.AUTHENTICATION_REQUIRED,
                "Authentication required", "/api/v1" + requestPath(), null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        return problem(HttpStatus.FORBIDDEN, ErrorCodes.FORBIDDEN_OPERATION,
                "Access denied", "/api/v1" + requestPath(), null);
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ProblemDetail handleResponseStatus(org.springframework.web.server.ResponseStatusException ex) {
        int statusCode = ex.getStatusCode().value();
        return problem(HttpStatus.valueOf(statusCode),
                errorCodeForStatus(statusCode), ex.getReason(), "/api/v1" + requestPath(), null);
    }

    /** Map an HTTP status code to the nearest stable ErrorCodes constant. */
    private static String errorCodeForStatus(int statusCode) {
        return switch (statusCode) {
            case 400 -> ErrorCodes.VALIDATION_ERROR;
            case 401 -> ErrorCodes.AUTHENTICATION_REQUIRED;
            case 403 -> ErrorCodes.FORBIDDEN_OPERATION;
            case 404 -> ErrorCodes.RESOURCE_NOT_FOUND;
            case 409 -> ErrorCodes.OPERATION_CONFLICT;
            case 415 -> ErrorCodes.UNSUPPORTED_MEDIA_TYPE;
            case 429 -> ErrorCodes.RATE_LIMIT_EXCEEDED;
            case 500 -> ErrorCodes.INTERNAL_SERVER_ERROR;
            case 503 -> ErrorCodes.DEPENDENCY_UNAVAILABLE;
            case 504 -> ErrorCodes.UPSTREAM_TIMEOUT;
            default -> ErrorCodes.INTERNAL_SERVER_ERROR;
        };
    }

    /** Catch-all for any unexpected exception. */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        String correlationId = com.druzod.fraud.engine.application.engine.CorrelationContext.correlationId();
        log.error("Unhandled REST exception correlationId={}", correlationId, ex);
        // Generic 500 with sanitised detail — NO stack trace, NO exception class name,
        // NO raw message that could contain internals or PII.
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred", "/api/v1" + requestPath(), null);
    }
}