package com.finmind.expense.api;

import com.finmind.common.web.ApiProblemDetail;
import com.finmind.common.web.BaseProblemDetailExceptionHandler;
import com.finmind.common.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class GlobalExceptionHandler extends BaseProblemDetailExceptionHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiProblemDetail> handleUploadTooLarge(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        UUID corrId = resolveCorrelationId(request);
        ApiProblemDetail problem = ApiProblemDetail.of(
                HttpStatus.PAYLOAD_TOO_LARGE.value(),
                "PAYLOAD_TOO_LARGE",
                HttpStatus.PAYLOAD_TOO_LARGE.getReasonPhrase(),
                "Uploaded CSV file exceeds the maximum allowed size limit.",
                request.getRequestURI(),
                corrId,
                false,
                null,
                List.of(),
                List.of());
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(CorrelationIdFilter.HEADER_NAME, corrId.toString())
                .body(problem);
    }

    private static UUID resolveCorrelationId(HttpServletRequest request) {
        String raw = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (raw == null) {
            raw = request.getHeader(CorrelationIdFilter.HEADER_NAME);
        }
        if (raw != null && !raw.isBlank()) {
            try {
                return UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        return UUID.randomUUID();
    }
}
