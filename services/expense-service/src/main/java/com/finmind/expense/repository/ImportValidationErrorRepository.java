package com.finmind.expense.repository;

import com.finmind.expense.domain.ImportValidationErrorEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportValidationErrorRepository extends JpaRepository<ImportValidationErrorEntity, UUID> {

    void deleteByImportBatchId(UUID importBatchId);

    List<ImportValidationErrorEntity> findByImportBatchIdAndStagedRowIdInOrderByCreatedAtAsc(
            UUID importBatchId, Collection<UUID> stagedRowIds);

    List<ImportValidationErrorEntity> findByImportBatchIdOrderByCreatedAtAsc(UUID importBatchId);
}
