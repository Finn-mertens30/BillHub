package com.billhub.transaction.dto;

import java.util.List;

public record TransactionPageDto(List<TransactionDto> items, String nextCursor, int limit) {
}
