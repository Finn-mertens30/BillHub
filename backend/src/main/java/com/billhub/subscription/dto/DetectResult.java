package com.billhub.subscription.dto;

/**
 * 一次重新检测的结果：识别到的周期扣款组数，以及新增 / 刷新 / 移除的候选 / 自动结束的数量。
 */
public record DetectResult(
        int detected,
        int created,
        int updated,
        int removed,
        int ended) {
}
