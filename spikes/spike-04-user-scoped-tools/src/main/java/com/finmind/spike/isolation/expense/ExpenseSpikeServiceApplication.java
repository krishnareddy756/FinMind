package com.finmind.spike.isolation.expense;

import com.finmind.spike.isolation.shared.ExpenseContracts.PeriodSpendingSummary;
import com.finmind.spike.isolation.shared.ExpenseContracts.TransactionType;
import com.finmind.spike.isolation.shared.ExpenseContracts.TransactionView;
import com.finmind.spike.isolation.shared.SpikeSignedTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

/**
 * Isolated microservice #1 (expense-spike-svc) owning its own JPA database
 * and enforcing signed bearer token verification on every REST endpoint.
 */
@SpringBootApplication(scanBasePackages = "com.finmind.spike.isolation.expense")
public class ExpenseSpikeServiceApplication {

    @Bean
    SpikeSignedTokenService expenseTokenService(
            @Value("${spike.auth.signing-secret:spike-m0-local-test-secret-only}") String secret) {
        return new SpikeSignedTokenService(secret);
    }

    @Bean
    SecurityFilterChain expenseSecurityFilterChain(HttpSecurity http,
                                                   SpikeSignedTokenService tokenService) throws Exception {
        OncePerRequestFilter bearerFilter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                                            HttpServletResponse response,
                                            FilterChain filterChain) throws ServletException, IOException {
                String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
                if (authHeader != null && authHeader.startsWith("Bearer ")) {
                    String rawToken = authHeader.substring("Bearer ".length()).trim();
                    try {
                        String userId = tokenService.verifyAndExtractUserId(rawToken);
                        var auth = new UsernamePasswordAuthenticationToken(
                                userId, rawToken, List.of(new SimpleGrantedAuthority("ROLE_USER")));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    } catch (IllegalArgumentException ex) {
                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                        response.setContentType("application/json");
                        response.getWriter().write("{\"error\":\"invalid_token\"}");
                        return;
                    }
                }
                filterChain.doFilter(request, response);
            }
        };

        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .exceptionHandling(eh -> eh.authenticationEntryPoint(
                        (req, res, ex) -> {
                            res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            res.setContentType("application/json");
                            res.getWriter().write("{\"error\":\"authentication_required\"}");
                        }))
                .addFilterBefore(bearerFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @RestController
    @RequestMapping("/api/v1/expenses")
    static class ExpenseSpikeController {

        private final ExpenseTransactionRepository repository;

        ExpenseSpikeController(ExpenseTransactionRepository repository) {
            this.repository = repository;
        }

        @GetMapping("/transactions/{id}")
        public ResponseEntity<TransactionView> getTransactionById(@PathVariable String id, Authentication authentication) {
            String authenticatedUserId = authentication.getName();
            return repository.findByIdAndUserId(id, authenticatedUserId)
                    .map(tx -> ResponseEntity.ok(new TransactionView(tx.getId(), tx.getPeriod(), tx.getType(),
                            tx.getCategory(), tx.getAmount(), tx.getCurrency(), tx.getMerchant())))
                    .orElseGet(() -> ResponseEntity.notFound().build());
        }

        @GetMapping("/summary")
        public PeriodSpendingSummary getSummary(@RequestParam String period, Authentication authentication) {
            if (!period.matches("^\\d{4}-(0[1-9]|1[0-2])$")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "period must match YYYY-MM");
            }
            String authenticatedUserId = authentication.getName();
            List<ExpenseTransactionEntity> rows = repository.findByUserIdAndPeriod(authenticatedUserId, period);

            BigDecimal income = BigDecimal.ZERO;
            BigDecimal expense = BigDecimal.ZERO;
            BigDecimal refund = BigDecimal.ZERO;
            BigDecimal transfer = BigDecimal.ZERO;
            BigDecimal investmentContribution = BigDecimal.ZERO;
            Map<String, BigDecimal> byCategory = new TreeMap<>();

            for (ExpenseTransactionEntity tx : rows) {
                switch (tx.getType()) {
                    case INCOME -> income = income.add(tx.getAmount());
                    case EXPENSE -> {
                        expense = expense.add(tx.getAmount());
                        byCategory.merge(tx.getCategory(), tx.getAmount(), BigDecimal::add);
                    }
                    case REFUND -> refund = refund.add(tx.getAmount());
                    case TRANSFER -> transfer = transfer.add(tx.getAmount());
                    case INVESTMENT_CONTRIBUTION -> investmentContribution = investmentContribution.add(tx.getAmount());
                }
            }

            BigDecimal netExpense = expense.subtract(refund).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netCashFlow = income.subtract(netExpense).setScale(2, RoundingMode.HALF_UP);

            return new PeriodSpendingSummary(
                    period,
                    "INR",
                    rows.size(),
                    income.setScale(2, RoundingMode.HALF_UP),
                    expense.setScale(2, RoundingMode.HALF_UP),
                    refund.setScale(2, RoundingMode.HALF_UP),
                    transfer.setScale(2, RoundingMode.HALF_UP),
                    investmentContribution.setScale(2, RoundingMode.HALF_UP),
                    netExpense,
                    netCashFlow,
                    byCategory,
                    "Deterministic BigDecimal totals (DEC-12 INR, DEC-13 5 separate types; transfers and investment contributions reported separately)"
            );
        }
    }
}
