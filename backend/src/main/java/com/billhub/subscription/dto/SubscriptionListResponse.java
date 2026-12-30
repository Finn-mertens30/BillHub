package com.billhub.subscription.dto;

import java.util.List;

public record SubscriptionListResponse(
        List<SubscriptionDto> items,
        SubscriptionSummary summary) {
}
