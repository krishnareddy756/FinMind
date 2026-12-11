package com.finmind.identity.repository;

import com.finmind.identity.domain.DataRightsRequestEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DataRightsRequestRepository extends JpaRepository<DataRightsRequestEntity, UUID> {

    Optional<DataRightsRequestEntity> findByIdAndUserIdAndRequestType(UUID id, UUID userId, String requestType);

    Optional<DataRightsRequestEntity> findByIdempotencyKey(UUID idempotencyKey);

    List<DataRightsRequestEntity> findByUserIdAndRequestTypeOrderByRequestedAtDesc(UUID userId, String requestType);
}
