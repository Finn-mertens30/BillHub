package com.billhub.category.dto;

public record RuleUpdateRequest(String keyword, String field, Long categoryId, Integer priority) {
}
