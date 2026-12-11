package com.finmind.expense.repository;

import com.finmind.expense.domain.ImportStagedRowEntity;
import com.finmind.expense.domain.StagedRowStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportStagedRowRepository extends JpaRepository<ImportStagedRowEntity, UUID> {

    void deleteByImportBatchId(UUID importBatchId);

    Page<ImportStagedRowEntity> findByImportBatchIdAndUserIdOrderByRowNumberAsc(
            UUID importBatchId, UUID userId, Pageable pageable);

    Page<ImportStagedRowEntity> findByImportBatchIdAndUserIdAndRowStatusOrderByRowNumberAsc(
            UUID importBatchId, UUID userId, StagedRowStatus rowStatus, Pageable pageable);

    List<ImportStagedRowEntity> findByImportBatchIdAndUserIdOrderByRowNumberAsc(UUID importBatchId, UUID userId);

    List<ImportStagedRowEntity> findByImportBatchIdAndUserIdAndRowStatusOrderByRowNumberAsc(
            UUID importBatchId, UUID userId, StagedRowStatus rowStatus);
}
