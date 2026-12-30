package com.billhub.category.dto;

public record CategoryUpdateRequest(String name, Integer sort, Long parentId) {
}
