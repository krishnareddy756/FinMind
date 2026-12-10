package com.finmind.common.web;

import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * RFC 9457 Problem Details envelope with FinMind extensions (error-contracts.md, A-ERR-11, AC-15).
 */
public record ApiProblemDetail(
        String type,
        String title,
        int status,
        String detail,
        String instance,
        String errorCode,
        UUID correlationId,
        Instant timestamp,
        boolean retryable,
        Integer retryAfterSeconds,
        List<FieldErrorDetail> fieldErrors,
        List<String> failedSources) {

    public static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";
    private static final String ERROR_URI_PREFIX = "https://api.finmind.app/errors/";

    public record FieldErrorDetail(String field, String code, String message) {}

    public static ApiProblemDetail of(
            int status,
            String errorCode,
            String title,
            String detail,
            String instance,
            UUID correlationId,
            boolean retryable,
            Integer retryAfterSeconds,
            List<FieldErrorDetail> fieldErrors,
            List<String> failedSources) {
        String slug = errorCode.toLowerCase().replace('_', '-');
        return new ApiProblemDetail(
                ERROR_URI_PREFIX + slug,
                title,
                status,
                detail,
                instance,
                errorCode,
                correlationId != null ? correlationId : UUID.randomUUID(),
                Instant.now(),
                retryable,
                retryAfterSeconds,
                fieldErrors != null ? List.copyOf(fieldErrors) : List.of(),
                failedSources != null ? List.copyOf(failedSources) : List.of());
    }

    public static UUID newEntityUuidV7() {
        return UuidCreator.getTimeOrderedEpoch();
    }
}
