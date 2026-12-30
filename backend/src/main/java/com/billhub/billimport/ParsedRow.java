package com.billhub.billimport;

import java.time.LocalDateTime;

/**
 * 归一化后的单条账单记录（金额为分、始终为正数；方向为 expense / income / neutral）。
 */
public record ParsedRow(
        LocalDateTime occurredAt,
        String direction,
        long amountCents,
        String merchant,
        String product,
        String payMethod,
        String statusRaw,
        String externalId,
        String merchantOrderId,
        String note,
        String transType) {
}
