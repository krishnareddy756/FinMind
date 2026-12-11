package com.finmind.consent.repository;

import com.finmind.consent.domain.OAuthAuthStateEntity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Single-use OAuth 2.1 PKCE state repository (PF-04 / DMD-016).
 */
public interface OAuthAuthStateRepository extends JpaRepository<OAuthAuthStateEntity, String> {

    Optional<OAuthAuthStateEntity> findByStateHashAndUserId(String stateHash, UUID userId);

    long deleteByExpiresAtBefore(Instant cutoff);
}
