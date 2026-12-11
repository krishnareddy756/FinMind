package com.finmind.identity.repository;

import com.finmind.identity.domain.IdentityOutboxEventEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdentityOutboxEventRepository extends JpaRepository<IdentityOutboxEventEntity, UUID> {

    List<IdentityOutboxEventEntity> findByAggregateIdOrderByCreatedAtAsc(UUID aggregateId);

    List<IdentityOutboxEventEntity> findTop50ByStatusOrderByCreatedAtAsc(String status);
}
