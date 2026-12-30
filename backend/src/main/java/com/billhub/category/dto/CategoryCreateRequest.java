package com.billhub.category.dto;

public record CategoryCreateRequest(String name, String kind, Long parentId, Integer sort) {
}
