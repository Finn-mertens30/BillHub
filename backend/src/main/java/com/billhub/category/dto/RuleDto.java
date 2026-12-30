package com.billhub.category.dto;

public record RuleDto(
        long id,
        String keyword,
        String field,
        long categoryId,
        String categoryName,
        String categoryKind,
        int priority,
        String origin) {
}
