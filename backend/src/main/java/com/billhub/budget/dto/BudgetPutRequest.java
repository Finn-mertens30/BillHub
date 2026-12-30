package com.billhub.budget.dto;

import java.util.List;

/**
 * 整体替换某月预算：month 必填；totalAmountCents 为 null 表示不设总预算；categories 为 null 视为空列表。
 */
public record BudgetPutRequest(
        String month,
        Long totalAmountCents,
        List<BudgetItemRequest> categories) {
}
