package com.billhub.billimport.dto;

public record ImportResultResponse(
        long batchId,
        long accountId,
        String source,
        int totalRows,
        int insertedRows,
        int duplicateRows,
        int errorRows,
        int categorizedRows,
        int transferRows,
        int refundRows) {
}
