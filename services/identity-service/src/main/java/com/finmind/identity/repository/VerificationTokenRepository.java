package com.finmind.identity.repository;

import com.finmind.identity.domain.VerificationTokenEntity;
import com.finmind.identity.domain.VerificationTokenType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VerificationTokenRepository extends JpaRepository<VerificationTokenEntity, UUID> {

    Optional<VerificationTokenEntity> findByTokenHashAndTokenType(
            String tokenHash, VerificationTokenType tokenType);

    List<VerificationTokenEntity> findAllByUserIdAndTokenTypeAndConsumedAtIsNull(
            UUID userId, VerificationTokenType tokenType);
}
