package com.finmind.analytics.repository;

import com.finmind.analytics.domain.NetWorthComponentEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NetWorthComponentRepository extends JpaRepository<NetWorthComponentEntity, UUID> {

    List<NetWorthComponentEntity> findBySnapshotId(UUID snapshotId);
}
