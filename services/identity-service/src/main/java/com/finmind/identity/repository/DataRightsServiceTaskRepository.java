package com.finmind.identity.repository;

import com.finmind.identity.domain.DataRightsServiceTaskEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DataRightsServiceTaskRepository extends JpaRepository<DataRightsServiceTaskEntity, UUID> {

    List<DataRightsServiceTaskEntity> findByRequestIdOrderByTargetServiceAsc(UUID requestId);
}
