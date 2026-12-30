package com.billhub.billimport.dto;

import java.time.LocalDateTime;

public record PreviewRowDto(
        LocalDateTime occurredAt,
        String direction,
        long amountCents,
        String merchant,
        String product,
        String payMethod,
        String statusRaw,
        String externalId,
        Long categoryId,
        String kind) {
}
