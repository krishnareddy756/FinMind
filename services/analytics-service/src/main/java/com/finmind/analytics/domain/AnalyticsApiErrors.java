package com.finmind.analytics.domain;

import com.finmind.common.web.FinMindApiException;
import org.springframework.http.HttpStatus;

public final class AnalyticsApiErrors {

    private AnalyticsApiErrors() {}

    public static FinMindApiException of(HttpStatus status, String errorCode, String detail) {
        return new FinMindApiException(status, errorCode, detail, false);
    }

    public static FinMindApiException retryable(HttpStatus status, String errorCode, String detail) {
        return new FinMindApiException(status, errorCode, detail, true);
    }
}
