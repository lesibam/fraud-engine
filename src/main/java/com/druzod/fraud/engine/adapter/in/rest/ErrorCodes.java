package com.druzod.fraud.engine.adapter.in.rest;

/**
 * Stable external error codes for the REST API.
 * These codes are technology-independent and versioned with the API v1 release.
 * They represent meaningful business outcomes rather than internal
 * implementation failures.
 * <p>
 * Each code maps to a stable RFC 9457 type URI via
 * {@link ApiExceptionHandler#typeUriFor(String)}.
 */
public final class ErrorCodes {

    private ErrorCodes() {}

    /** Invalid request payload or parameter fails validation. */
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";

    /** Identified resource does not exist. */
    public static final String RESOURCE_NOT_FOUND = "RESOURCE_NOT_FOUND";

    /** Business rule conflict (duplicate, state transition). */
    public static final String OPERATION_CONFLICT = "OPERATION_CONFLICT";

    /** Missing or invalid authentication credentials. */
    public static final String AUTHENTICATION_REQUIRED = "AUTHENTICATION_REQUIRED";

    /** Authenticated principal lacks privilege for this operation. */
    public static final String FORBIDDEN_OPERATION = "FORBIDDEN_OPERATION";

    /** Too many requests from this client; retry after Retry-After. */
    public static final String RATE_LIMIT_EXCEEDED = "RATE_LIMIT_EXCEEDED";

    /** Required external dependency is down. */
    public static final String DEPENDENCY_UNAVAILABLE = "DEPENDENCY_UNAVAILABLE";

    /** Upstream call exceeded deadline. */
    public static final String UPSTREAM_TIMEOUT = "UPSTREAM_TIMEOUT";

    /** Unexpected defect; correlationId logged for diagnosis. */
    public static final String INTERNAL_SERVER_ERROR = "INTERNAL_SERVER_ERROR";

    /** Method not allowed on this path. */
    public static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";

    /** Unsupported media type. */
    public static final String UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";

    /** Map an error code to its stable RFC 9457 type URI. */
    public static String typeUriFor(String code) {
        return switch (code) {
            case VALIDATION_ERROR -> "/problems/validation-error";
            case RESOURCE_NOT_FOUND -> "/problems/resource-not-found";
            case OPERATION_CONFLICT -> "/problems/operation-conflict";
            case AUTHENTICATION_REQUIRED -> "/problems/authentication-required";
            case FORBIDDEN_OPERATION -> "/problems/forbidden-operation";
            case RATE_LIMIT_EXCEEDED -> "/problems/rate-limited";
            case DEPENDENCY_UNAVAILABLE -> "/problems/dependency-unavailable";
            case UPSTREAM_TIMEOUT -> "/problems/upstream-timeout";
            case INTERNAL_SERVER_ERROR -> "/problems/internal-server-error";
            case METHOD_NOT_ALLOWED -> "/problems/method-not-allowed";
            case UNSUPPORTED_MEDIA_TYPE -> "/problems/unsupported-media-type";
            default -> "/problems/internal-server-error";
        };
    }
}