package com.billhub.category.dto;

public record RuleCreateRequest(String keyword, String field, Long categoryId, Integer priority) {
}
