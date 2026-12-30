package com.billhub.budget.dto;

import java.math.BigDecimal;

/**
 * 一条预算（总预算 categoryId 为 null；分类预算对应一个一级支出分类）。
 * budgetCents / remainingCents / percent 为 null 表示该预算未设置。
 */
public record BudgetItemDto(
        Long categoryId,
        String name,
        Long budgetCents,
        long spentCents,
        Long remainingCents,
        BigDecimal percent,
        boolean over) {
}
