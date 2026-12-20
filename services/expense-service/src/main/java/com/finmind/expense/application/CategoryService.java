package com.finmind.expense.application;

import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.api.ExpenseDtos.CategoryDto;
import com.finmind.expense.api.ExpenseDtos.CreateCategoryRequest;
import com.finmind.expense.api.ExpenseDtos.UpdateCategoryRequest;
import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.CategoryType;
import com.finmind.expense.messaging.ExpenseOutboxEmitter;
import com.finmind.expense.repository.BudgetRepository;
import com.finmind.expense.repository.CategoryRepository;
import com.finmind.expense.repository.TransactionRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages system-seeded and user-defined transaction categories (EXP-03, OQ-27).
 * Never cascade-deletes transactions when deleting a custom category.
 */
@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;
    private final BudgetRepository budgetRepository;
    private final ExpenseOutboxEmitter outboxEmitter;
    private final Clock clock;

    public CategoryService(
            CategoryRepository categoryRepository,
            TransactionRepository transactionRepository,
            BudgetRepository budgetRepository,
            ExpenseOutboxEmitter outboxEmitter,
            Clock clock) {
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
        this.budgetRepository = budgetRepository;
        this.outboxEmitter = outboxEmitter;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> listCategories(UUID userId, CategoryType categoryType, boolean includeInactive) {
        return categoryRepository.findVisibleForUser(userId, categoryType, includeInactive).stream()
                .map(CategoryService::toDto)
                .toList();
    }

    @Transactional
    public CategoryDto createCategory(UUID userId, CreateCategoryRequest request) {
        String normalizedName = request.name().trim();
        if (normalizedName.isEmpty()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Category name must not be blank.");
        }
        if (categoryRepository.existsDuplicateUserCategory(userId, normalizedName, request.categoryType(), null)) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "DUPLICATE_RESOURCE",
                    "A custom category with that name and type already exists.");
        }
        Instant now = clock.instant();
        CategoryEntity entity = new CategoryEntity(
                UuidCreator.getTimeOrderedEpoch(), userId, normalizedName, request.categoryType(), false, now);
        CategoryEntity saved = categoryRepository.saveAndFlush(entity);

        outboxEmitter.enqueueAuditEvent(
                saved.getId(),
                userId,
                "USER",
                "CATEGORY_CREATED",
                "CATEGORY",
                saved.getId().toString(),
                "SUCCESS",
                Map.of("categoryType", saved.getCategoryType().name()));
        return toDto(saved);
    }

    @Transactional
    public CategoryDto updateCategory(
            UUID userId, UUID categoryId, UpdateCategoryRequest request, Long ifMatchVersion) {
        CategoryEntity category = categoryRepository
                .findVisibleByIdForUser(categoryId, userId)
                .orElseThrow(() -> ExpenseApiErrors.of(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Category was not found."));
        if (category.isSystem()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.FORBIDDEN, "SYSTEM_CATEGORY_IMMUTABLE", "System default categories cannot be modified.");
        }
        Long expectedVersion = request.expectedVersion() != null ? request.expectedVersion() : ifMatchVersion;
        if (expectedVersion != null && !expectedVersion.equals(category.getVersion())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Category was modified concurrently; refresh and retry.");
        }

        Instant now = clock.instant();
        if (request.name() != null) {
            String trimmed = request.name().trim();
            if (trimmed.isEmpty()) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Category name must not be blank.");
            }
            if (categoryRepository.existsDuplicateUserCategory(
                    userId, trimmed, category.getCategoryType(), category.getId())) {
                throw ExpenseApiErrors.of(
                        HttpStatus.CONFLICT,
                        "DUPLICATE_RESOURCE",
                        "A custom category with that name and type already exists.");
            }
            category.rename(trimmed, now);
        }
        if (request.isActive() != null) {
            category.setActive(request.isActive(), now);
        }
        CategoryEntity saved = categoryRepository.saveAndFlush(category);
        return toDto(saved);
    }

    @Transactional
    public void deleteCategory(UUID userId, UUID categoryId, UUID reassignToCategoryId) {
        CategoryEntity category = categoryRepository
                .findVisibleByIdForUser(categoryId, userId)
                .orElseThrow(() -> ExpenseApiErrors.of(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Category was not found."));
        if (category.isSystem()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.FORBIDDEN, "SYSTEM_CATEGORY_IMMUTABLE", "System default categories cannot be deleted.");
        }
        boolean hasTransactions = transactionRepository.existsByUserIdAndCategoryIdAndDeletedAtIsNull(userId, categoryId);
        boolean hasBudgets = budgetRepository.existsByUserIdAndCategoryIdAndDeletedAtIsNull(userId, categoryId);
        if (hasTransactions || hasBudgets) {
            if (reassignToCategoryId == null) {
                throw ExpenseApiErrors.of(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "CATEGORY_IN_USE",
                        "Category has existing transactions or active budgets. Specify reassignToCategoryId or deactivate the category instead.");
            }
            if (reassignToCategoryId.equals(categoryId)) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST,
                        "VALIDATION_ERROR",
                        "reassignToCategoryId must reference a different category.");
            }
            CategoryEntity target = categoryRepository
                    .findVisibleByIdForUser(reassignToCategoryId, userId)
                    .filter(CategoryEntity::isActive)
                    .orElseThrow(() -> ExpenseApiErrors.of(
                            HttpStatus.NOT_FOUND,
                            "RESOURCE_NOT_FOUND",
                            "Target reassignment category was not found or is inactive."));
            if (hasTransactions) {
                transactionRepository.reassignCategoryForUser(userId, categoryId, target.getId());
            }
            if (hasBudgets) {
                Instant now = clock.instant();
                for (var b : budgetRepository.findActiveForUser(userId, null)) {
                    if (categoryId.equals(b.getCategoryId())) {
                        if (budgetRepository.existsActiveCategoryBudget(userId, target.getId(), b.getPeriodYm())) {
                            throw ExpenseApiErrors.of(
                                    HttpStatus.CONFLICT,
                                    "DUPLICATE_RESOURCE",
                                    "Target reassignment category already has an active budget for period "
                                            + b.getPeriodYm() + ".");
                        }
                        b.reassignCategory(target.getId(), now);
                        budgetRepository.save(b);
                    }
                }
                budgetRepository.flush();
            }
        }

        category.softDelete(clock.instant());
        categoryRepository.saveAndFlush(category);
        outboxEmitter.enqueueAuditEvent(
                category.getId(),
                userId,
                "USER",
                "CATEGORY_DELETED",
                "CATEGORY",
                category.getId().toString(),
                "SUCCESS",
                Map.of("reassigned", reassignToCategoryId != null));
    }

    public static CategoryDto toDto(CategoryEntity entity) {
        return new CategoryDto(
                entity.getId(),
                entity.getName(),
                entity.getCategoryType(),
                entity.isSystem(),
                entity.isActive(),
                entity.getVersion());
    }
}
