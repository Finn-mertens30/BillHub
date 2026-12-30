package com.billhub.transaction.dto;

import java.time.LocalDateTime;

public record TransactionDto(
        long id,
        long batchId,
        long accountId,
        String externalId,
        LocalDateTime occurredAt,
        String direction,
        long amountCents,
        String merchant,
        String product,
        String payMethod,
        String statusRaw,
        String note,
        Long categoryId,
        String kind,
        String transferGroupId,
        Long relatedTxId,
        boolean kindLocked,
        String categoryName,
        boolean categoryLocked) {
}
