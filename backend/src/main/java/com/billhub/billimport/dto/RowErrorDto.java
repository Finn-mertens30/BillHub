package com.billhub.billimport.dto;

public record RowErrorDto(int lineNo, String message, String raw) {
}
