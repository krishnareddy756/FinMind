package com.finmind.consent.repository;

import com.finmind.consent.domain.OutboxEventEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    List<OutboxEventEntity> findByAggregateIdOrderByCreatedAtAsc(UUID aggregateId);

    List<OutboxEventEntity> findTop50ByStatusOrderByCreatedAtAsc(String status);
}
