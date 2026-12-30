package com.billhub.subscription.dto;

/**
 * 订阅汇总：各状态数量 + 已确认订阅折算到每月 / 每年的开销。
 */
public record SubscriptionSummary(
        int activeCount,
        int candidateCount,
        int ignoredCount,
        int endedCount,
        long monthlyCostCents,
        long yearlyCostCents) {
}
