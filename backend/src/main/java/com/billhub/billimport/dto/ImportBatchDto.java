package com.billhub.billimport.dto;

import java.time.LocalDateTime;

public record ImportBatchDto(
        long id,
        long accountId,
        String source,
        String fileName,
        int totalRows,
        int insertedRows,
        int duplicateRows,
        int errorRows,
        LocalDateTime periodStart,
        LocalDateTime periodEnd,
        LocalDateTime createdAt) {
}
