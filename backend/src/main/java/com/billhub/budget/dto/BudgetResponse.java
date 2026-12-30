package com.billhub.budget.dto;

import java.util.List;

public record BudgetResponse(
        String month,
        BudgetItemDto total,
        List<BudgetItemDto> categories) {
}
