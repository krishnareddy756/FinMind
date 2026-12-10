package com.finmind.common.web;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * Typed domain/API exception mapped deterministically to RFC 9457 ProblemDetail without leaking internals.
 */
public class FinMindApiException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final boolean retryable;
    private final Integer retryAfterSeconds;
    private final List<ApiProblemDetail.FieldErrorDetail> fieldErrors;
    private final List<String> failedSources;

    public FinMindApiException(
            HttpStatus status,
            String errorCode,
            String safeMessage,
            boolean retryable) {
        this(status, errorCode, safeMessage, retryable, null, List.of(), List.of());
    }

    public FinMindApiException(
            HttpStatus status,
            String errorCode,
            String safeMessage,
            boolean retryable,
            Integer retryAfterSeconds,
            List<ApiProblemDetail.FieldErrorDetail> fieldErrors,
            List<String> failedSources) {
        super(safeMessage);
        this.status = status;
        this.errorCode = errorCode;
        this.retryable = retryable;
        this.retryAfterSeconds = retryAfterSeconds;
        this.fieldErrors = fieldErrors != null ? List.copyOf(fieldErrors) : List.of();
        this.failedSources = failedSources != null ? List.copyOf(failedSources) : List.of();
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public Integer getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public List<ApiProblemDetail.FieldErrorDetail> getFieldErrors() {
        return fieldErrors;
    }

    public List<String> getFailedSources() {
        return failedSources;
    }
}
