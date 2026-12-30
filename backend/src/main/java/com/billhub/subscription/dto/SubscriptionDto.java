package com.billhub.subscription.dto;

import java.time.LocalDate;

public record SubscriptionDto(
        long id,
        String merchantKey,
        int amountCents,
        String cycle,
        LocalDate firstChargedOn,
        LocalDate lastChargedOn,
        LocalDate nextExpectedOn,
        int chargeCount,
        double confidence,
        String status,
        Long categoryId,
        String categoryName) {
}
