package com.finmind.identity.repository;

import com.finmind.identity.domain.AuthIdentityEntity;
import com.finmind.identity.domain.AuthProviderType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthIdentityRepository extends JpaRepository<AuthIdentityEntity, UUID> {

    Optional<AuthIdentityEntity> findByUserIdAndProvider(UUID userId, AuthProviderType provider);

    Optional<AuthIdentityEntity> findByProviderAndProviderSubject(
            AuthProviderType provider, String providerSubject);

    List<AuthIdentityEntity> findAllByUserId(UUID userId);
}
