package com.finmind.spike.isolation.expense;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Enforces A-SEC-03 / BR-01: every read query is explicitly scoped by userId.
 */
public interface ExpenseTransactionRepository extends JpaRepository<ExpenseTransactionEntity, String> {

    List<ExpenseTransactionEntity> findByUserIdAndPeriod(String userId, String period);

    Optional<ExpenseTransactionEntity> findByIdAndUserId(String id, String userId);
}
