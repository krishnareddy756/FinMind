package com.finmind.spike.isolation.ai;

import com.finmind.spike.isolation.shared.ExpenseContracts.PeriodSpendingSummary;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * User-scoped Spring AI tool running inside ai-spike-svc.
 * CRITICAL SECURITY DESIGN (BR-01, AI-01, AC-02):
 * - userId is NEVER exposed as an LLM tool parameter.
 * - Identity & signed bearer token are pulled strictly from server-side SecurityContextHolder.
 * - Calls expense-spike-svc over synchronous REST (DEC-01, DEC-03).
 */
@Component
public class UserScopedExpenseTool {

    private final RestClient expenseRestClient;

    public UserScopedExpenseTool(RestClient expenseRestClient) {
        this.expenseRestClient = expenseRestClient;
    }

    @Tool(description = "Returns the authenticated user's deterministic INR spending and cash-flow summary for a YYYY-MM month. Does not accept a user ID.")
    public PeriodSpendingSummary getSpendingSummary(
            @ToolParam(description = "Reporting month strictly in YYYY-MM format, e.g. 2026-11") String period
    ) {
        if (period == null || !period.matches("^\\d{4}-(0[1-9]|1[0-2])$")) {
            throw new IllegalArgumentException("Invalid period format; expected strict YYYY-MM");
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getCredentials() == null) {
            throw new SecurityException("Authenticated server-side user context is required");
        }
        String verifiedBearerToken = auth.getCredentials().toString();

        return expenseRestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/expenses/summary")
                        .queryParam("period", period)
                        .build())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedBearerToken)
                .retrieve()
                .body(PeriodSpendingSummary.class);
    }
}
