package com.billhub.billimport;

/**
 * 单行解析失败（不影响其他行入库）。
 */
public record RowError(int lineNo, String message, String raw) {
}
