package com.billhub.repository;

import com.billhub.domain.ImportBatch;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportBatchRepository extends JpaRepository<ImportBatch, Long> {

    Optional<ImportBatch> findFirstByUserIdAndFileHashOrderByIdAsc(long userId, String fileHash);

    List<ImportBatch> findAllByUserIdOrderByIdDesc(long userId, Pageable pageable);
}
