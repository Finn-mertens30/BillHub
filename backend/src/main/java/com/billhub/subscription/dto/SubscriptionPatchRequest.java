package com.billhub.subscription.dto;

/**
 * 修改订阅状态：active（确认）/ ignored（忽略）/ ended（标记结束）/ candidate（退回候选）。
 */
public record SubscriptionPatchRequest(String status) {
}
