package com.billhub.category.dto;

public record CategoryDto(long id, String name, String kind, Long parentId, int sort) {
}
