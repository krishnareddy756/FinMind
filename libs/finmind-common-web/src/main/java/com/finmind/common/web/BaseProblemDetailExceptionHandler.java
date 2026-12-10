package com.finmind.common.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Reusable RFC 9457 exception handler base preventing stack-trace leakage and Spring Security 7
 * /error-dispatch 401 masking (Spike 4 finding, error-contracts.md).
 */
public abstract class BaseProblemDetailExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(BaseProblemDetailExceptionHandler.class);
    private static final MediaType PROBLEM_JSON = MediaType.parseMediaType(ApiProblemDetail.PROBLEM_JSON_MEDIA_TYPE);

    @ExceptionHandler(FinMindApiException.class)
    public ResponseEntity<ApiProblemDetail> handleApiException(
            FinMindApiException ex, HttpServletRequest request) {
        UUID correlationId = CorrelationIdFilter.currentOrGenerate(request);
        ApiProblemDetail body = ApiProblemDetail.of(
                ex.getStatus().value(),
                ex.getErrorCode(),
                ex.getStatus().getReasonPhrase(),
                ex.getMessage(),
                request.getRequestURI(),
                correlationId,
                ex.isRetryable(),
                ex.getRetryAfterSeconds(),
                ex.getFieldErrors(),
                ex.getFailedSources());
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.getStatus())
                .contentType(PROBLEM_JSON)
                .header(CorrelationIdFilter.HEADER_NAME, correlationId.toString());
        if (ex.getRetryAfterSeconds() != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()));
        }
        return builder.body(body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiProblemDetail> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        UUID correlationId = CorrelationIdFilter.currentOrGenerate(request);
        List<ApiProblemDetail.FieldErrorDetail> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiProblemDetail.FieldErrorDetail(
                        fe.getField(),
                        fe.getCode() != null ? fe.getCode().toUpperCase() : "INVALID",
                        fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "Invalid value"))
                .toList();
        ApiProblemDetail body = ApiProblemDetail.of(
                HttpStatus.BAD_REQUEST.value(),
                "VALIDATION_ERROR",
                "Request validation failed",
                "One or more fields failed validation.",
                request.getRequestURI(),
                correlationId,
                false,
                null,
                fieldErrors,
                List.of());
        return ResponseEntity.badRequest()
                .contentType(PROBLEM_JSON)
                .header(CorrelationIdFilter.HEADER_NAME, correlationId.toString())
                .body(body);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiProblemDetail> handleNoResource(
            NoResourceFoundException ex, HttpServletRequest request) {
        UUID correlationId = CorrelationIdFilter.currentOrGenerate(request);
        ApiProblemDetail body = ApiProblemDetail.of(
                HttpStatus.NOT_FOUND.value(),
                "RESOURCE_NOT_FOUND",
                "Resource not found",
                "The requested resource was not found.",
                request.getRequestURI(),
                correlationId,
                false,
                null,
                List.of(),
                List.of());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(PROBLEM_JSON)
                .header(CorrelationIdFilter.HEADER_NAME, correlationId.toString())
                .body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiProblemDetail> handleUnexpected(
            Exception ex, HttpServletRequest request) {
        UUID correlationId = CorrelationIdFilter.currentOrGenerate(request);
        log.error("Unhandled exception [correlationId={}] at {}: {}", correlationId, request.getRequestURI(), ex.getClass().getSimpleName());
        ApiProblemDetail body = ApiProblemDetail.of(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "INTERNAL_SERVER_ERROR",
                "Internal Server Error",
                "An unexpected error occurred. Reference the correlationId when contacting support.",
                request.getRequestURI(),
                correlationId,
                true,
                null,
                List.of(),
                List.of());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(PROBLEM_JSON)
                .header(CorrelationIdFilter.HEADER_NAME, correlationId.toString())
                .body(body);
    }
}
