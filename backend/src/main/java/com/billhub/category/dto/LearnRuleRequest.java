package com.billhub.category.dto;

public record LearnRuleRequest(String keyword, String field, Long categoryId, Integer priority) {
}
