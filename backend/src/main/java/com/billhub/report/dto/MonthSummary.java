package com.billhub.report.dto;

/**
 * 月度汇总（单位：分）。口径见 README「口径对账（W2.5）」：
 * expenseNetCents = expenseGrossCents - refundOffsetCents，balanceCents = incomeCents - expenseNetCents。
 */
public record MonthSummary(
        long expenseGrossCents,
        long refundOffsetCents,
        long expenseNetCents,
        long incomeCents,
        long balanceCents) {
}
