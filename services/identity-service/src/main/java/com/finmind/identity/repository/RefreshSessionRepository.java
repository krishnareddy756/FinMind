package com.finmind.identity.repository;

import com.finmind.identity.domain.RefreshSessionEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefreshSessionRepository extends JpaRepository<RefreshSessionEntity, UUID> {

    Optional<RefreshSessionEntity> findByIdAndUserId(UUID id, UUID userId);

    Optional<RefreshSessionEntity> findByTokenHash(String tokenHash);

    List<RefreshSessionEntity> findAllByUserIdAndRevokedAtIsNullOrderByExpiresAtDesc(UUID userId);

    List<RefreshSessionEntity> findAllByTokenFamilyIdAndRevokedAtIsNull(UUID tokenFamilyId);
}
