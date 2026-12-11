package com.finmind.expense.api;

import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.api.ExpenseDtos.CategoryDto;
import com.finmind.expense.api.ExpenseDtos.CategoryListResponse;
import com.finmind.expense.api.ExpenseDtos.CreateCategoryRequest;
import com.finmind.expense.api.ExpenseDtos.UpdateCategoryRequest;
import com.finmind.expense.application.CategoryService;
import com.finmind.expense.domain.CategoryType;
import jakarta.validation.Valid;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {

    private static final Pattern WEAK_ETAG = Pattern.compile("^W/\"(\\d+)\"$");

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    public ResponseEntity<CategoryListResponse> listCategories(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) CategoryType categoryType,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        UUID userId = requireUserId(jwt);
        return ResponseEntity.ok(
                new CategoryListResponse(categoryService.listCategories(userId, categoryType, includeInactive)));
    }

    @PostMapping
    public ResponseEntity<CategoryDto> createCategory(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateCategoryRequest request) {
        UUID userId = requireUserId(jwt);
        CategoryDto created = categoryService.createCategory(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.ETAG, "W/\"" + created.version() + "\"")
                .body(created);
    }

    @PatchMapping("/{categoryId}")
    public ResponseEntity<CategoryDto> updateCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID categoryId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateCategoryRequest request) {
        UUID userId = requireUserId(jwt);
        CategoryDto updated = categoryService.updateCategory(userId, categoryId, request, parseIfMatch(ifMatch));
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, "W/\"" + updated.version() + "\"")
                .body(updated);
    }

    @DeleteMapping("/{categoryId}")
    public ResponseEntity<Void> deleteCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID categoryId,
            @RequestParam(required = false) UUID reassignToCategoryId) {
        UUID userId = requireUserId(jwt);
        categoryService.deleteCategory(userId, categoryId, reassignToCategoryId);
        return ResponseEntity.noContent().build();
    }

    static UUID requireUserId(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null) {
            throw ExpenseApiErrors.of(
                    HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Valid bearer access token is required.");
        }
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "JWT subject is not a valid user UUID.");
        }
    }

    static Long parseIfMatch(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        Matcher m = WEAK_ETAG.matcher(header.trim());
        if (!m.matches()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "If-Match header must match weak ETag W/\"<version>\".");
        }
        return Long.parseLong(m.group(1));
    }
}
