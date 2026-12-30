package com.billhub.budget.dto;

public record BudgetItemRequest(
        Long categoryId,
        Long amountCents) {
}
