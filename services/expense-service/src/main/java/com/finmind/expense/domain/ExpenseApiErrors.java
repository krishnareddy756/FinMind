package com.finmind.expense.domain;

import com.finmind.common.web.FinMindApiException;
import org.springframework.http.HttpStatus;

public final class ExpenseApiErrors {

    private ExpenseApiErrors() {}

    public static FinMindApiException of(HttpStatus status, String errorCode, String detail) {
        return new FinMindApiException(status, errorCode, detail, false);
    }
}
