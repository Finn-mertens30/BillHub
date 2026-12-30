package com.billhub.report.dto;

public record TrendPoint(
        String month,
        long expenseGrossCents,
        long refundOffsetCents,
        long expenseNetCents,
        long incomeCents,
        long balanceCents) {
}
