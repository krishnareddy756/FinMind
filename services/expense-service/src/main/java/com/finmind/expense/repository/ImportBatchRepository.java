package com.finmind.expense.repository;

import com.finmind.expense.domain.ImportBatchEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportBatchRepository extends JpaRepository<ImportBatchEntity, UUID> {

    Optional<ImportBatchEntity> findByIdAndUserId(UUID id, UUID userId);

    List<ImportBatchEntity> findByUserIdOrderByCreatedAtDescIdDesc(UUID userId, Pageable pageable);
}
