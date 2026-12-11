package com.finmind.identity.security;

import com.finmind.common.web.ApiProblemDetail;
import com.finmind.common.web.FinMindApiException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Approved M2 Gate 2 (OQ-17, 10 Dec 2026):
 * - Argon2id: memory 19 MiB (19456 KiB), iterations 2, parallelism 1, salt 16 bytes, hash 32 bytes.
 * - Password policy: 12-128 chars with at least one uppercase, lowercase, digit, and special character.
 */
@Service
public class PasswordPolicyService {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;
    public static final int ARGON2_SALT_LENGTH = 16;
    public static final int ARGON2_HASH_LENGTH = 32;
    public static final int ARGON2_PARALLELISM = 1;
    public static final int ARGON2_MEMORY_KIB = 19 * 1024; // 19 MiB = 19456 KiB
    public static final int ARGON2_ITERATIONS = 2;

    private final Argon2PasswordEncoder encoder;
    private final String dummyHash;

    public PasswordPolicyService() {
        this.encoder = new Argon2PasswordEncoder(
                ARGON2_SALT_LENGTH,
                ARGON2_HASH_LENGTH,
                ARGON2_PARALLELISM,
                ARGON2_MEMORY_KIB,
                ARGON2_ITERATIONS);
        // Constant-time mitigation against email enumeration timing side-channels
        this.dummyHash = this.encoder.encode("FinMind#DummyTimingGuard99!");
    }

    public void validateOrThrow(String rawPassword, String fieldName) {
        List<ApiProblemDetail.FieldErrorDetail> errors = new ArrayList<>();
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH || rawPassword.length() > MAX_LENGTH) {
            errors.add(new ApiProblemDetail.FieldErrorDetail(
                    fieldName,
                    "PASSWORD_LENGTH",
                    "Password must be between 12 and 128 characters long."));
        } else {
            boolean hasUpper = rawPassword.chars().anyMatch(Character::isUpperCase);
            boolean hasLower = rawPassword.chars().anyMatch(Character::isLowerCase);
            boolean hasDigit = rawPassword.chars().anyMatch(Character::isDigit);
            boolean hasSpecial = rawPassword.chars().anyMatch(ch -> !Character.isLetterOrDigit(ch));
            if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
                errors.add(new ApiProblemDetail.FieldErrorDetail(
                        fieldName,
                        "PASSWORD_COMPLEXITY",
                        "Password must include at least one uppercase letter, lowercase letter, digit, and special character."));
            }
        }
        if (!errors.isEmpty()) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Password does not meet security policy requirements.",
                    false,
                    null,
                    errors,
                    List.of());
        }
    }

    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    public boolean matches(String rawPassword, String encodedHash) {
        if (rawPassword == null || encodedHash == null) {
            return false;
        }
        return encoder.matches(rawPassword, encodedHash);
    }

    public void consumeConstantTimeForUnknownAccount(String rawPassword) {
        encoder.matches(rawPassword == null ? "" : rawPassword, dummyHash);
    }
}
